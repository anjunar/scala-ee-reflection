package com.anjunar.scalaee.reflection.intercept

import com.anjunar.scalaee.reflection.{ClassDescriptor, Member}

/** The run-time API of proxies and interception (architecture document 11.6; phase 5). Platform-neutral: a proxy is an
  * instance of a class the generator writes in Scala source (docs/proxies/generated-proxies.md), so proxies are created
  * the same way on the JVM, in a native image, on Scala.js and on Scala Native. Reflection contains no scope,
  * transaction or security semantics (G9): it provides the mechanism, downstream frameworks decide bindings, ordering
  * and lifetimes (11.7).
  */

/** Supplies the target of a contextual proxy (11.2). Called once per invocation, before the interceptor chain, also when
  * an interceptor proceeds more than once; the target stays bound to that invocation. A source that returns `null` or an
  * object that does not implement the called member's trait raises `ArgumentTypeException` before the chain runs.
  *
  * Implemented by frameworks; it gains no abstract member before the next major release (docs/guide/compatibility.md).
  */
trait TargetSource[+T]:

  /** The target of the current invocation; a CDI client proxy looks it up in its context here. */
  def target(): T

/** Target sources Reflection provides. */
object TargetSource:

  /** A source that always returns `value`: a proxy with a fixed target, for interception without contextual
    * resolution.
    */
  def fixed[T](value: T): TargetSource[T] = new Fixed(value)

  private final class Fixed[T](value: T) extends TargetSource[T]:
    def target(): T                = value
    override def toString: String = "TargetSource.fixed(" + String.valueOf(value) + ")"

/** One invocation as an interceptor sees it (11.6). A plain value, not bound to a thread: [[proceed]] may be called from
  * any thread, not at all, once or several times (A-15).
  */
trait InvocationContext:

  /** The target resolved for this invocation. */
  def target: Any

  /** The called member, as a descriptor of the trait that declares it: a `Method`, or a `Property` for a trait's `val`,
    * `var` and parameterless `def`. For a method that several traits of one shape declare, the declaration the merge
    * rule of 11.3 chose: a framework that binds interceptors by annotation considers every declaration.
    */
  def member: Member

  /** The arguments in descriptor representation (10.3): a value-class argument is its boxed instance, a by-name argument
    * its `Function0`, a repeated argument one `Seq`. Empty for a property read, the new value for a property write.
    */
  def parameters: Seq[Any]

  /** Continues with the next interceptor, or calls the member on the target through the generated dispatcher, and
    * returns its result in descriptor representation.
    */
  def proceed(): Any

  /** Like [[proceed]], with replaced arguments, validated like any invocation (10.3): their number and run-time classes
    * against the member's parameters (`ArgumentCountException`, `ArgumentTypeException`). The rest of the chain and the
    * member see the replacement.
    */
  def proceedWith(parameters: Seq[Any]): Any

  /** Calls the member on the target with this context's arguments, without the interceptors after this one, and returns
    * its result (generated proxies, decision D1; CDI requirement RR-27). On an intercepted instance
    * ([[ProxyFactory.newIntercepted]]) the class's own implementation runs; on a delegating proxy the target's member, as
    * the last [[proceed]] would. A framework that does not intercept self-invocation keeps its own state of which
    * instances are inside an intercepted call and calls this for the nested ones; Reflection keeps no such state.
    */
  def proceedToTarget(): Any

  /** Attributes shared by every interceptor of this invocation. Thread-safe; created on first use. */
  def attributes: scala.collection.concurrent.Map[String, Any]

/** Code that runs around the invocation of a proxied member (11.6). Interceptors run in the order of the sequence the
  * caller of [[ProxyFactory.newProxy]] supplies; exceptions propagate unchanged through the chain and the proxy, checked
  * exceptions a trait member does not declare included (a generated proxy wraps nothing; 11.5 described the JDK's
  * `UndeclaredThrowableException`, which is gone with the JDK proxies).
  *
  * Implemented by frameworks; it gains no abstract member before the next major release (docs/guide/compatibility.md).
  */
trait Interceptor:

  /** Runs around one invocation: usually does its work, calls `context.proceed()` and returns its result, which is
    * what the caller of the proxied member receives (in descriptor representation).
    */
  def aroundInvoke(context: InvocationContext): Any

/** Answers every call of a target-less proxy (11.1, 11.6): abstract and concrete trait members alike, since a generated
  * proxy overrides every member of its shape and never runs a trait's own body (11.5, Q-16). `arguments` are in
  * descriptor representation, as for [[InvocationContext.parameters]]; the result is returned in descriptor
  * representation too.
  *
  * Implemented by frameworks; it gains no abstract member before the next major release (docs/guide/compatibility.md).
  */
trait ProxyHandler:

  /** Answers the call of `member` on `proxy` with `arguments`; what it returns is the call's result. */
  def invoke(proxy: AnyRef, member: Member, arguments: Seq[Any]): Any

/** What `equals`, `hashCode` and `toString` do on a proxy (11.2). `getClass`, `wait` and `notify` are final and never
  * proxied.
  */
enum ObjectMethods:

  /** `equals` and `hashCode` by proxy identity, `toString` descriptive (`Proxy[a.B, c.D]@<identity hash>`); neither the
    * target source nor the interceptors run. The default.
    */
  case Identity

  /** All three delegated to the target, resolved through the target source; interceptors do not run. */
  case Target

  /** `equals` and `hashCode` by proxy identity, `toString` delegated to the target: what CDI defines for a client proxy
    * (CDI requirement RR-18; an addition to 11.6, docs/phase5/report.md).
    */
  case TargetToString

/** Options of the proxies a [[ProxyFactory]] creates (1.0, review finding F6 of docs/phase6/freeze.md): one value in
  * place of default parameters, so that an option a later release adds is one more `with…` method, not a change of the
  * factory's signatures.
  *
  * {{{
  *   factory.newProxy(shape, source, interceptors, ProxyOptions.Default.withObjectMethods(ObjectMethods.TargetToString))
  * }}}
  */
final class ProxyOptions private (val objectMethods: ObjectMethods):

  /** These options with `equals`, `hashCode` and `toString` as `objectMethods` says. */
  def withObjectMethods(objectMethods: ObjectMethods): ProxyOptions =
    if objectMethods == null then throw new IllegalArgumentException("objectMethods is null")
    new ProxyOptions(objectMethods)

  override def equals(other: Any): Boolean = other match
    case o: ProxyOptions => o.objectMethods == objectMethods
    case _               => false

  override def hashCode: Int = objectMethods.hashCode

  override def toString: String = "ProxyOptions(objectMethods = " + objectMethods + ")"

/** The default [[ProxyOptions]]. */
object ProxyOptions:

  /** `ObjectMethods.Identity`. */
  val Default: ProxyOptions = new ProxyOptions(ObjectMethods.Identity)

/** A registered proxy shape (11.4): the ordered interfaces of one generated proxy class, in canonical order (by JVM
  * binary name). `id` is the shape's position in [[ProxyFactory.shapes]]; a shape built by a caller (to ask for a combination)
  * may carry any id, the factory canonicalises its interfaces and looks the combination up.
  */
final class ProxyShape(val id: Int, val interfaces: Seq[ClassDescriptor[?]]):

  /** `ProxyShape(<id>, [<binary names of the interfaces>])`. */
  override def toString: String =
    val b = new java.lang.StringBuilder("ProxyShape(").append(id).append(", [")
    var i = 0
    while i < interfaces.size do
      if i > 0 then b.append(", ")
      b.append(interfaces(i).binaryName)
      i += 1
    b.append("])").toString

/** Creates proxies of registered shapes (11.4, 11.6): `registry.proxies`. Closed world, the same on every platform: a
  * shape is a generated class, and a shape that no module registered raises `UnregisteredProxyShapeException`.
  *
  * Each creating method takes [[ProxyOptions]] in its last overload; the shorter overloads pass `ProxyOptions.Default`
  * (review finding F6: no default parameters). The runtime implements this trait; it gains members in minor releases,
  * always with an implementation (docs/guide/compatibility.md).
  */
trait ProxyFactory:

  /** Every registered shape of the registry's modules, in module id order, each module's in its order; a combination
    * that two modules register is listed once.
    */
  def shapes: Seq[ProxyShape]

  /** The registered shape of a class: the minimal set of proxyable traits and Java interfaces it implements, in
    * canonical order (11.4); of a trait or Java interface: itself. `None` if that set is empty or not registered.
    */
  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape]

  /** As [[shapeOf]], with the reason when there is no shape (CDI requirement RR-4): a trait that is not proxyable
    * (11.4), a class without proxyable trait, or a combination no module registered.
    */
  def proxyability(cls: ClassDescriptor[?]): Either[String, ProxyShape]

  /** The registered shape of an interface set, in any order (CDI requirements RR-1, RR-4): the interfaces are
    * canonicalised (11.4) and looked up. `None` if the combination is not registered; nothing is created.
    */
  def shapeFor(interfaces: Seq[ClassDescriptor[?]]): Option[ProxyShape]

  /** A contextual proxy (11.2) with the default options: `newProxy(shape, source, interceptors, ProxyOptions.Default)`. */
  def newProxy(shape: ProxyShape, source: TargetSource[AnyRef], interceptors: Member => Seq[Interceptor]): AnyRef =
    newProxy(shape, source, interceptors, ProxyOptions.Default)

  /** `newProxy(shape, source, interceptors, ProxyOptions.Default.withObjectMethods(objectMethods))`. */
  def newProxy(shape: ProxyShape, source: TargetSource[AnyRef], interceptors: Member => Seq[Interceptor], objectMethods: ObjectMethods): AnyRef =
    newProxy(shape, source, interceptors, ProxyOptions.Default.withObjectMethods(objectMethods))

  /** A contextual proxy (11.2): every call resolves its target through `source`, once, and runs the interceptors that
    * `interceptors` gives for the called member. `interceptors` is evaluated once per member and proxy, not on every call.
    * `options.objectMethods` says what `equals`, `hashCode` and `toString` do.
    *
    * @throws UnregisteredProxyShapeException if `shape`'s interfaces are not a registered combination
    */
  def newProxy(shape: ProxyShape, source: TargetSource[AnyRef], interceptors: Member => Seq[Interceptor], options: ProxyOptions): AnyRef

  /** A target-less proxy (11.1) with the default options: `newTargetless(shape, handler, ProxyOptions.Default)`. */
  def newTargetless(shape: ProxyShape, handler: ProxyHandler): AnyRef = newTargetless(shape, handler, ProxyOptions.Default)

  /** A target-less proxy (11.1): `handler` answers every call but those of `equals`, `hashCode` and `toString`, which
    * use proxy identity.
    *
    * @throws UnregisteredProxyShapeException if `shape`'s interfaces are not a registered combination
    * @throws IllegalArgumentException if `options.objectMethods` is not `Identity`: there is no target to delegate to
    */
  def newTargetless(shape: ProxyShape, handler: ProxyHandler, options: ProxyOptions): AnyRef

  /** Exact: `true` only for a proxy whose handler is this framework's, delegating or intercepted ([[newIntercepted]]).
    * An intercepted instance counts only once its constructor has returned.
    */
  def isProxy(value: Any): Boolean

  /** The shape of a delegating proxy this framework created, a trait proxy or a delegating class proxy (S5), contextual
    * or target-less (phase 6a). `None` for anything else: an intercepted instance ([[newIntercepted]]) has no shape, it
    * is an instance of its class (`Reflection.ofInstance` gives the class's descriptor); a value that is no proxy; an
    * intercepted instance while its constructor runs.
    */
  def proxyShapeOf(value: Any): Option[ProxyShape]

  // ---- Class proxies (generated proxies, milestone 3; decisions D1 and D2) ----------------------------------------

  /** The delegating proxy shape of a class (S5, decision D2): a registered shape whose single interface is the class
    * itself, for [[newProxy]] and [[newTargetless]]. A module registers one for a class of its own that requests a
    * proxy, when the class can be extended, its construction is proven inert, and every member a caller can reach is
    * one the proxy delegates (no public `val`, no `final` or package-private member, no concrete `var`). Its proxy is
    * a subclass constructed with placeholder arguments, which the inertness check proves are only stored. Otherwise
    * the reason.
    */
  def classShape(cls: ClassDescriptor[?]): Either[String, ProxyShape]

  /** Whether instances of `cls` can be created by [[newIntercepted]] (S4, decision D1), or why not: a module registers
    * an intercepted subclass for a class of its own that requests a proxy, is neither `final`, `sealed` nor abstract,
    * and has a public primary constructor that its descriptor lists, or since phase 6a (CDI requirement RR-28) a public
    * constructor chosen by `@proxiedConstructor`.
    */
  def interceptable(cls: ClassDescriptor[?]): Either[String, Unit]

  /** A new instance of `cls` that is its own interception proxy (S4, decision D1): an instance of the class's generated
    * subclass, constructed once with `arguments` for the primary constructor (since phase 6a, RR-28: for the constructor a
    * `@proxiedConstructor` annotation chose, if one did), in descriptor representation and validated like
    * [[Constructor.newInstance]] (`ArgumentCountException`, `ArgumentTypeException`).
    *
    * After the constructor has returned, every call of an intercepted member runs the interceptors `interceptors` gives
    * for it (evaluated once per member and instance), then the class's own implementation. Intercepted are the public
    * methods and parameterless `def`s that are not `final` and that the descriptors of the class and its ancestors list;
    * `val`s are not (decision D3). Calls the constructor makes are not intercepted. Self-invocation is: a call through
    * `this` reaches the generated override; an interceptor that must not intercept it calls
    * [[InvocationContext.proceedToTarget]]. The instance keeps the class's own `equals`, `hashCode` and `toString`.
    *
    * @throws UnregisteredProxyShapeException if no module registers an intercepted subclass of `cls` (the message says
    *                                         why, as [[interceptable]])
    * @throws IllegalArgumentException if `options.objectMethods` is not `Identity`: the instance keeps its own methods
    */
  def newIntercepted[T](cls: ClassDescriptor[T], arguments: Seq[Any], interceptors: Member => Seq[Interceptor], options: ProxyOptions): T

  /** An intercepted instance with the default options: `newIntercepted(cls, arguments, interceptors, ProxyOptions.Default)`. */
  def newIntercepted[T](cls: ClassDescriptor[T], arguments: Seq[Any], interceptors: Member => Seq[Interceptor]): T =
    newIntercepted(cls, arguments, interceptors, ProxyOptions.Default)
