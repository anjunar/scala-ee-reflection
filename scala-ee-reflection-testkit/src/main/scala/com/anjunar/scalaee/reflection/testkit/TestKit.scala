package com.anjunar.scalaee.reflection.testkit

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*

/** The test kit of Scala EE Reflection (`scala-ee-reflection-testkit`, architecture document 11.6, 18 row 6c): test
  * doubles for the interception API and a chain runner, for the tests of frameworks that build on proxies. It replaces
  * the test seam `ProxyTesting` of phase 5, which created JDK proxies without generated code and went with them
  * (generated proxies, milestone 2).
  *
  * Real proxies are generated classes, so a test that needs one enables the plugin for its test configuration (the
  * plugin does by default: `ReflectTest`) and requests the shape in test sources (`@proxied`) or with
  * `reflectionProxyShapes`. The doubles here plug into that factory:
  *
  * {{{
  *   val log    = new RecordingInterceptor
  *   val source = SwitchableTargetSource(new Friendly("Hello"))
  *   val proxy  = Reflection.registry.proxies.newProxy(shape, source, _ => Seq(log)).asInstanceOf[Greeter]
  *   proxy.greet("Ann")
  *   assert(log.calls.map(_.name) == Seq("greet"))
  * }}}
  *
  * An interceptor alone is tested without any proxy through [[InterceptorChain.run]], which follows the semantics of
  * 11.6 that the generated proxies follow, over a member of a descriptor or a hand-built one ([[Stubs]]). Every class
  * here is thread-safe; none uses anything beyond the API, so the kit links on the JVM, Scala.js and Scala Native. Its
  * own tests run on the JVM and on Scala.js (docs/guide/compatibility.md).
  */
object TestKit:

  /** The member named `name` of `descriptor`: its method of that name if it has exactly one, else its property of
    * that name. For tests that need a [[Member]] to pass to [[InterceptorChain.run]] or to compare with
    * [[RecordedCall.member]].
    *
    * @throws MemberNotFoundException if no method or property has that name
    * @throws AmbiguousOverloadException if several methods have it (select one with `descriptor.method(name, types*)`)
    */
  def member(descriptor: ClassDescriptor[?], name: String): Member =
    descriptor.methodsNamed(name) match
      case Seq(m) => m
      case Seq() =>
        descriptor.property(name).getOrElse(
          throw new MemberNotFoundException(descriptor.fullName + " has no method or property named '" + name + "'")
        )
      case several =>
        throw new AmbiguousOverloadException(
          descriptor.fullName + " has " + several.size + " methods named '" + name + "'; select one with method(name, parameterTypes*)"
        )

  /** The member's name and the arguments, for messages: `greet(Ann)`. */
  def describe(member: Member, parameters: Seq[Any]): String =
    member.name + parameters.map(String.valueOf).mkString("(", ", ", ")")

/** One call that a [[RecordingInterceptor]] or a [[StubHandler]] saw: the member and its arguments in descriptor
  * representation (10.3; [[InvocationContext.parameters]]). A result the kit creates, not a case class (review finding
  * F5 of docs/phase6/freeze.md): match it by its accessors, `case c if c.name == "count" => ...`.
  */
final class RecordedCall private[testkit] (val member: Member, val parameters: Seq[Any]):

  /** The member's name. */
  def name: String = member.name

  /** Equal when member and arguments are. */
  override def equals(other: Any): Boolean = other match
    case c: RecordedCall => c.member == member && c.parameters == parameters
    case _               => false

  override def hashCode: Int = 31 * member.hashCode + parameters.hashCode

  /** `greet(Ann)`. */
  override def toString: String = TestKit.describe(member, parameters)

/** Calls kept in the order they arrived, thread-safe. */
sealed abstract class CallLog:

  private val lock                     = new Object
  private var recorded: Vector[RecordedCall] = Vector.empty

  protected final def record(call: RecordedCall): Unit = lock.synchronized { recorded = recorded :+ call }

  /** Every call so far, oldest first. */
  final def calls: Seq[RecordedCall] = lock.synchronized(recorded)

  /** The calls of members named `name`, oldest first. */
  final def callsTo(name: String): Seq[RecordedCall] = calls.filter(_.member.name == name)

  /** Forgets every call. */
  final def clear(): Unit = lock.synchronized { recorded = Vector.empty }

/** An interceptor that records every invocation it sees, then proceeds. Put it first in a chain to see what the proxy's
  * caller passed, last to see what the target receives (after `proceedWith` of interceptors before it).
  */
final class RecordingInterceptor extends CallLog, Interceptor:

  /** Records the invocation, then `context.proceed()`. */
  def aroundInvoke(context: InvocationContext): Any =
    record(new RecordedCall(context.member, context.parameters))
    context.proceed()

/** The handler of a target-less proxy ([[ProxyFactory.newTargetless]]) that answers from `answers` and records every
  * call. A call `answers` is not defined for raises `UnsupportedOperationException` naming the member, so a test sees
  * which call it did not expect. An answer is in descriptor representation (10.3): a value-class result is its boxed
  * instance, a `Unit` result `()`.
  */
final class StubHandler(answers: PartialFunction[RecordedCall, Any]) extends CallLog, ProxyHandler:

  /** Records the call and returns the answer. */
  def invoke(proxy: AnyRef, member: Member, arguments: Seq[Any]): Any =
    val call = new RecordedCall(member, arguments)
    record(call)
    if answers.isDefinedAt(call) then answers(call)
    else throw new UnsupportedOperationException("StubHandler has no answer for " + call)

/** Constructors of [[StubHandler]]. */
object StubHandler:

  /** A handler that answers what `answers` is defined for. */
  def apply(answers: PartialFunction[RecordedCall, Any]): StubHandler = new StubHandler(answers)

  /** A handler that answers by member name: `StubHandler.byName("greet" -> (args => "Hi " + args.head))`. */
  def byName(answers: (String, Seq[Any] => Any)*): StubHandler =
    val table = answers.toMap
    new StubHandler({ case call if table.contains(call.member.name) => table(call.member.name)(call.parameters) })

/** A target source whose target the test sets and changes, as a context of a framework switches it (11.2): the next
  * invocation of a proxy over it reaches the new target. Counts how often it was asked.
  */
final class SwitchableTargetSource[T <: AnyRef] private (initial: T) extends TargetSource[T]:

  @volatile private var current: T = initial
  private val lock                 = new Object
  private var asked                = 0

  /** The current target.
    * @throws IllegalStateException if none is set
    */
  def target(): T =
    lock.synchronized { asked += 1 }
    val t = current
    if t == null then throw new IllegalStateException("SwitchableTargetSource: no target is set")
    t

  /** Makes `target` the target of every later invocation. */
  def set(target: T): Unit = current = target

  /** Removes the target: a later invocation fails, as a proxy of an inactive context does. */
  def unset(): Unit = current = null.asInstanceOf[T]

  /** How often [[target]] was called: once per invocation of a proxy over this source. */
  def resolutions: Int = lock.synchronized(asked)

/** Constructors of [[SwitchableTargetSource]]. */
object SwitchableTargetSource:

  /** A source whose target is `initial`. */
  def apply[T <: AnyRef](initial: T): SwitchableTargetSource[T] = new SwitchableTargetSource(initial)

  /** A source without a target yet. */
  def empty[T <: AnyRef]: SwitchableTargetSource[T] = new SwitchableTargetSource(null.asInstanceOf[T])

/** Runs an interceptor chain without a proxy, with the semantics of 11.6 that a generated proxy gives it. */
object InterceptorChain:

  /** Runs `interceptors` around a call of `member` with `parameters` (in descriptor representation, 10.3), ending in
    * `terminal`, which stands for the target's member and receives the arguments the chain passes on:
    *
    *  - `proceed()` runs the next interceptor, or `terminal` after the last, and returns its result;
    *  - `proceedWith(ps)` does the same with `ps`, validated as a proxy validates them: for a [[Executable]] their
    *    number and run-time classes against its parameters, for a [[Property]] none for a read (`parameters` empty)
    *    and one value of its class for a write ([[ArgumentCountException]], [[ArgumentTypeException]]). Unlike the
    *    runtime, a `null` for a value-class parameter is not rejected here: the API does not say which value classes
    *    reject it;
    *  - `proceedToTarget()` calls `terminal` with the context's arguments, without the interceptors after this one;
    *  - `attributes` are shared by every interceptor of the run;
    *  - `target` is `target`; nothing is resolved.
    *
    * `proceed` may be called any number of times and from any thread, as on a proxy (A-15). Exceptions propagate
    * unchanged.
    */
  def run(member: Member, parameters: Seq[Any], interceptors: Seq[Interceptor], target: Any)(terminal: Seq[Any] => Any): Any =
    new Run(member, parameters.isEmpty, interceptors.toVector, target, terminal).at(0, parameters)

  /** As the other `run`, with `target` `null`. An overload, not a default parameter (review finding F6 of
    * docs/phase6/freeze.md), so that a later variant is another overload.
    */
  def run(member: Member, parameters: Seq[Any], interceptors: Seq[Interceptor])(terminal: Seq[Any] => Any): Any =
    run(member, parameters, interceptors, null)(terminal)

  private final class Run(val member: Member, isRead: Boolean, chain: Vector[Interceptor], val target: Any, terminal: Seq[Any] => Any):

    val attributes: scala.collection.concurrent.Map[String, Any] = new SharedAttributes

    def at(position: Int, arguments: Seq[Any]): Any =
      if position < chain.length then chain(position).aroundInvoke(new Context(this, position, arguments))
      else terminal(arguments)

    def end(arguments: Seq[Any]): Any = terminal(arguments)

    def validate(arguments: Seq[Any]): Seq[Any] =
      member match
        case e: Executable =>
          val ps = e.parameters
          if arguments.size != ps.size then
            throw new ArgumentCountException(where + ": expected " + ps.size + " argument(s), got " + arguments.size)
          var i = 0
          while i < ps.size do
            check("parameter '" + ps(i).name + "'", ps(i).runtimeClass, arguments(i))
            i += 1
        case p: Property[?, ?] =>
          val expected = if isRead then 0 else 1
          if arguments.size != expected then
            throw new ArgumentCountException(where + ": expected " + expected + " argument(s), got " + arguments.size)
          if !isRead then check("value", p.runtimeClass, arguments.head)
        case _ => ()
      arguments

    // The runtime's members render as their signature, as the runtime's own messages begin.
    private def where: String = String.valueOf(member)

    private def check(what: String, cls: Class[?], value: Any): Unit =
      val box = Boxes.of(cls)
      if value == null then
        if box ne cls then throw new ArgumentTypeException(where + ": " + what + " of type " + cls.getName + " does not accept null")
      else if !box.isInstance(value) then
        throw new ArgumentTypeException(where + ": " + what + " expects " + cls.getName + ", got " + value.asInstanceOf[AnyRef].getClass.getName)

  private final class Context(run: Run, position: Int, arguments: Seq[Any]) extends InvocationContext:
    def target: Any                                              = run.target
    def member: Member                                           = run.member
    def parameters: Seq[Any]                                     = arguments
    def proceed(): Any                                           = run.at(position + 1, arguments)
    def proceedWith(parameters: Seq[Any]): Any                   = run.at(position + 1, run.validate(parameters))
    def proceedToTarget(): Any                                   = run.end(arguments)
    def attributes: scala.collection.concurrent.Map[String, Any] = run.attributes
    override def toString: String                                = "InvocationContext(" + TestKit.describe(run.member, arguments) + ")"

/** Primitive classes and their boxes, compared by class literal (no `Class.isPrimitive`, for every platform). */
private object Boxes:

  def of(c: Class[?]): Class[?] =
    if c eq classOf[Int] then classOf[java.lang.Integer]
    else if c eq classOf[Long] then classOf[java.lang.Long]
    else if c eq classOf[Boolean] then classOf[java.lang.Boolean]
    else if c eq classOf[Double] then classOf[java.lang.Double]
    else if c eq classOf[Float] then classOf[java.lang.Float]
    else if c eq classOf[Short] then classOf[java.lang.Short]
    else if c eq classOf[Byte] then classOf[java.lang.Byte]
    else if c eq classOf[Char] then classOf[java.lang.Character]
    else if c eq classOf[Unit] then classOf[scala.runtime.BoxedUnit]
    else c

/** The attributes of one chain run: a `concurrent.Map` whose operations hold the map's lock (as the runtime's, which
  * avoids `TrieMap` because Scala.js does not link it).
  */
private final class SharedAttributes extends scala.collection.mutable.AbstractMap[String, Any], scala.collection.concurrent.Map[String, Any]:
  private val m = scala.collection.mutable.HashMap.empty[String, Any]

  def get(key: String): Option[Any]                               = synchronized(m.get(key))
  def iterator: Iterator[(String, Any)]                           = synchronized(m.toVector).iterator
  def addOne(kv: (String, Any)): this.type                        = { synchronized(m.addOne(kv)); this }
  def subtractOne(key: String): this.type                         = { synchronized(m.subtractOne(key)); this }
  def putIfAbsent(key: String, value: Any): Option[Any]           = synchronized { val old = m.get(key); if old.isEmpty then m.update(key, value); old }
  def remove(key: String, value: Any): Boolean                    = synchronized { if m.get(key).contains(value) then { m.remove(key); true } else false }
  def replace(key: String, oldValue: Any, newValue: Any): Boolean = synchronized { if m.get(key).contains(oldValue) then { m.update(key, newValue); true } else false }
  def replace(key: String, value: Any): Option[Any]               = synchronized { val old = m.get(key); if old.isDefined then m.update(key, value); old }
  override def knownSize: Int                                     = synchronized(m.size)
