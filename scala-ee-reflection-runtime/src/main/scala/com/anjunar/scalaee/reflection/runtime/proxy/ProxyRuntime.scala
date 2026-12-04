package com.anjunar.scalaee.reflection.runtime.proxy

import java.util.concurrent.atomic.AtomicReferenceArray

import scala.annotation.switch

import scala.collection.immutable.ArraySeq

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.runtime.{ArgumentArrays, ClassDescriptorImpl, ConstructorImpl, MethodImpl, ParameterImpl, PropertyImpl, Registry, Validation}
import com.anjunar.scalaee.reflection.spi.{Abi, ClassMetadata, GeneratedProxy, InterceptedProxy, MetadataModule, ProxyHandle, ProxyModule}
import com.anjunar.scalaee.reflection.internal.ProxyMemberSpec

// =====================================================================================================================
// The proxy runtime (architecture document 11.2 to 11.6) for generated proxies (docs/proxies/generated-proxies.md):
// one implementation for the JVM, the native image, Scala.js and Scala Native. A proxy is an instance of a class the
// generator wrote in Scala source; it passes every call to a ProxyHandle with the member's position in its member
// list. No java.lang.reflect, no key tables, no value-class conversion: the generated override receives and returns
// the member's own types.
//
// Two forms (milestone 3): a delegating proxy of a shape (traits, or a class: S5) passes the call on to a target
// through the generated dispatcher; an intercepted instance (S4) is a generated subclass of a class whose terminal call
// is the class's own implementation, through the subclass's `$reflectionSuper` switch.
// =====================================================================================================================

/** Closed-world proxy factory (11.4, 11.6). */
private[runtime] final class GeneratedProxyFactory(registry: Registry, data: ProxyShapes) extends ProxyFactory:

  private val runtimes    = new AtomicReferenceArray[ShapeRuntime](data.entries.size)
  private val interceptedRuntimes = new AtomicReferenceArray[InterceptedRuntime](data.intercepted.size)

  private[proxy] def runtimeOf(shape: ProxyShape): ShapeRuntime = runtime(data.registered(shape))

  private def runtime(e: ShapeEntry): ShapeRuntime =
    val existing = runtimes.get(e.shape.id)
    if existing ne null then existing
    else
      val created = new ShapeRuntime(e, registry)
      if runtimes.compareAndSet(e.shape.id, null, created) then created else runtimes.get(e.shape.id)

  private def runtime(e: InterceptedEntry): InterceptedRuntime =
    val existing = interceptedRuntimes.get(e.id)
    if existing ne null then existing
    else
      val created = new InterceptedRuntime(e, registry)
      if interceptedRuntimes.compareAndSet(e.id, null, created) then created else interceptedRuntimes.get(e.id)

  def shapes: Seq[ProxyShape]                                           = data.shapes
  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape]              = data.shapeOf(cls)
  def proxyability(cls: ClassDescriptor[?]): Either[String, ProxyShape] = data.proxyability(cls)
  def shapeFor(interfaces: Seq[ClassDescriptor[?]]): Option[ProxyShape]  = data.shapeFor(interfaces)

  def newProxy(shape: ProxyShape, source: TargetSource[AnyRef], interceptors: Member => Seq[Interceptor], options: ProxyOptions): AnyRef =
    if source == null then throw new IllegalArgumentException("source is null")
    if options == null then throw new IllegalArgumentException("options is null")
    val r = runtime(data.registered(shape))
    r.create(new RuntimeHandle(r, source, interceptors, null, options.objectMethods))

  def newTargetless(shape: ProxyShape, handler: ProxyHandler, options: ProxyOptions): AnyRef =
    if handler == null then throw new IllegalArgumentException("handler is null")
    identityOnly(options, "a target-less proxy")
    val r = runtime(data.registered(shape))
    r.create(new RuntimeHandle(r, null, null, handler, ObjectMethods.Identity))

  /** Review finding F6: the options of a proxy without target source, whose `equals`, `hashCode` and `toString` cannot
    * be delegated.
    */
  private def identityOnly(options: ProxyOptions, what: String): Unit =
    if options == null then throw new IllegalArgumentException("options is null")
    if options.objectMethods != ObjectMethods.Identity then
      throw new IllegalArgumentException(what + " has no target to delegate equals, hashCode or toString to: " + options)

  def isProxy(value: Any): Boolean = value match
    case p: GeneratedProxy => p.`$reflectionProxyHandle`.isInstanceOf[FrameworkHandle]
    case _                 => false

  def proxyShapeOf(value: Any): Option[ProxyShape] = value match
    case p: GeneratedProxy =>
      p.`$reflectionProxyHandle` match
        case h: RuntimeHandle => Some(h.shape.entry.shape)
        case _                => None
    case _ => None

  def classShape(cls: ClassDescriptor[?]): Either[String, ProxyShape] = data.classShape(cls)

  def interceptable(cls: ClassDescriptor[?]): Either[String, Unit] = data.interceptedEntry(cls).map(_ => ())

  def newIntercepted[T](cls: ClassDescriptor[T], arguments: Seq[Any], interceptors: Member => Seq[Interceptor], options: ProxyOptions): T =
    if arguments == null then throw new IllegalArgumentException("arguments is null")
    identityOnly(options, "an intercepted instance (it keeps its class's own equals, hashCode and toString)")
    val e = data.interceptedEntry(cls) match
      case Right(entry) => entry
      case Left(why)    => throw new UnregisteredProxyShapeException(why)
    val r      = runtime(e)
    val values = r.arguments(arguments)
    r.create(new InterceptedHandle(r, interceptors), values).asInstanceOf[T]

/** The members of one generated proxy class, shape or intercepted subclass, and the module's proxy classes
  * ([[ProxyModule]]), found and checked on first use; each member resolved on its first call: the descriptor, the
  * generated dispatcher and index of the class or trait that declares it.
  */
private[runtime] abstract class MemberTable(val label: String, metadataModule: MetadataModule, specs: Seq[ProxyMemberSpec], registry: Registry):

  private val members = new AtomicReferenceArray[ProxyMember](specs.size)

  /** The module's proxy classes, checked like a metadata module (ADR-028). */
  protected val module: ProxyModule =
    val m = metadataModule.proxies
    if m == null then
      throw new MetadataAbiException(
        "Metadata module '" + metadataModule.id + "' registers " + label + ", but returns no proxy classes (MetadataModule.proxies)"
      )
    if m.abiVersion != Abi.Version then
      throw new MetadataAbiException(
        s"Proxy module '${m.id}' (${m.getClass.getName}) was generated for ABI ${m.abiVersion}; this runtime supports ABI ${Abi.Version} to ${Abi.Version}. " +
          "Rebuild the module with a generator that matches this runtime."
      )
    if m.id != metadataModule.id then
      throw new MetadataAbiException("Metadata module '" + metadataModule.id + "' returns the proxy classes of module '" + m.id + "'")
    m

  final def memberCount: Int = specs.size

  /** Member `index` of the list, resolved on its first call. */
  final def member(index: Int): ProxyMember =
    val existing = members.get(index)
    if existing ne null then existing else resolve(index)

  /** The first call of member `index`, out of line: a native image inlines the handle's `invoke` into the generated
    * overrides, and each of them should carry only the read above (phase 6b, docs/phase6/performance.md section 3.5).
    */
  private def resolve(index: Int): ProxyMember =
    if index < 0 || index >= specs.size then
      throw new MetadataAbiException(label + " has no member " + index + " (" + specs.size + " members)")
    val s = specs(index)
    val owner = registry.bySymbol(SymbolId(s.owner)) match
      case Some(d: ClassDescriptorImpl[?]) => d
      case _ =>
        throw new MetadataAbiException(label + ": member " + index + " belongs to " + SymbolId(s.owner).fullName + ", which no module describes")
    val created = ProxyMember.of(index, s.kind, owner, s.member)
    if members.compareAndSet(index, null, created) then created else members.get(index)

/** A registered shape at run time. */
private[runtime] final class ShapeRuntime(val entry: ShapeEntry, registry: Registry)
    extends MemberTable("proxy shape " + entry.label, entry.module, entry.spec.members, registry):

  def create(handle: RuntimeHandle): AnyRef = module.newProxy(entry.local, handle)

/** A registered intercepted class at run time (S4, milestone 3): its members and its primary constructor, by which the
  * arguments are validated.
  */
private[runtime] final class InterceptedRuntime(val entry: InterceptedEntry, registry: Registry)
    extends MemberTable("intercepted subclass of " + entry.cls.fullName, entry.module, entry.spec.members, registry):

  // The primary constructor, or since phase 6a (RR-28) the one a `@proxiedConstructor` annotation chose (index record `x I`).
  private val constructor: ConstructorImpl[?] =
    val chosen = entry.spec.constructor match
      case None    => entry.cls.primaryConstructor
      case Some(k) => entry.cls.constructors.find(_.id == SymbolId(k))
    chosen match
      case Some(c: ConstructorImpl[?]) => c
      case _ =>
        throw new MetadataAbiException(label + ": the descriptor of " + entry.cls.fullName + " lists no " +
          entry.spec.constructor.fold("primary constructor")(k => "constructor " + k))

  /** The constructor arguments, validated against the parameters of the constructor the subclass calls (10.3). */
  def arguments(args: Seq[Any]): Array[Any] = constructor.validatedArguments(args)

  def create(handle: InterceptedHandle, args: Array[Any]): AnyRef = module.newIntercepted(entry.local, handle, args)

/** One member of a proxy class: the descriptor of the class or trait that declares it, the generated dispatcher and
  * index to call, the target check, and the validation of replaced arguments (`proceedWith`).
  */
private[proxy] final class ProxyMember(
    val slot: Int,
    kind: Int,
    val owner: ClassDescriptorImpl[?],
    val member: Member,
    metadata: ClassMetadata,
    index: Int,
    parameters: Vector[ParameterImpl],
    valueClass: Class[?],
    val where: String
):
  def checkTarget(target: AnyRef): Unit =
    if (target == null) || !owner.isInstance(target) then wrongTarget(target)

  private def wrongTarget(target: AnyRef): Nothing =
    if target == null then throw new ArgumentTypeException(where + ": the target source returned null")
    throw new ArgumentTypeException(where + ": the target source returned a " + target.getClass.getName + ", which is not a " + owner.fullName)

  /** Calls the application member through the generated dispatcher. */
  def call(target: AnyRef, args: Array[Any]): Any = (kind: @switch) match
    case ProxyMemberSpec.Invoke => metadata.invoke(index, target, args)
    case ProxyMemberSpec.Get    => metadata.get(index, target)
    case _                      => metadata.set(index, target, args(0))

  /** Replaced arguments (`proceedWith`), validated like any invocation (10.3); in descriptor representation. */
  def validate(arguments: Seq[Any]): Array[Any] =
    val values = ArgumentArrays.array(arguments)
    (kind: @switch) match
      case ProxyMemberSpec.Invoke => Validation.arguments(where, parameters, values)
      case ProxyMemberSpec.Get =>
        if values.length != 0 then throw new ArgumentCountException(s"$where: expected 0 argument(s), got ${values.length}")
      case _ =>
        if values.length != 1 then throw new ArgumentCountException(s"$where: expected 1 argument(s), got ${values.length}")
        Validation.value(where, "value", valueClass, values(0))
    values

private[proxy] object ProxyMember:

  def of(slot: Int, kind: Int, owner: ClassDescriptorImpl[?], id: String): ProxyMember =
    val state    = owner.state
    val metadata = state.metadata
    if kind == ProxyMemberSpec.Invoke then
      val position = state.spec.methods.indexWhere(_.id == id)
      if position < 0 then throw new MetadataAbiException(owner.fullName + " has no method " + id + " for a proxy member")
      val spec = state.spec.methods(position)
      val m    = state.methods(position).asInstanceOf[MethodImpl[?]]
      if spec.index < 0 then
        throw new MetadataAbiException(m.toString + " is a proxy member but is not invocable: " + spec.notInvocable.getOrElse("no reason recorded"))
      new ProxyMember(slot, kind, owner, m, metadata, spec.index, m.parameters.asInstanceOf[Vector[ParameterImpl]], null, m.toString)
    else
      val position = state.spec.properties.indexWhere(_.id == id)
      if position < 0 then throw new MetadataAbiException(owner.fullName + " has no property " + id + " for a proxy member")
      val spec = state.spec.properties(position)
      val p    = state.properties(position).asInstanceOf[PropertyImpl[?]]
      val name = owner.fullName + "." + spec.name
      if kind == ProxyMemberSpec.Get then
        if spec.notReadable.isDefined then throw new MetadataAbiException(name + " is a proxy member but is not readable: " + spec.notReadable.get)
        new ProxyMember(slot, kind, owner, p, metadata, spec.getter, Vector.empty, null, name)
      else
        if spec.setter < 0 then throw new MetadataAbiException(name + " is a proxy member that writes, but it is read-only")
        new ProxyMember(slot, kind, owner, p, metadata, spec.setter, Vector.empty, p.runtimeClass, name + "_=")

/** The handles of this runtime: what [[GeneratedProxyFactory.isProxy]] recognises. The interceptor chains per member,
  * evaluated once per member and proxy (11.6), and the terminal call of an invocation.
  */
private[runtime] abstract class FrameworkHandle(memberCount: Int, interceptorsOf: Member => Seq[Interceptor]) extends ProxyHandle:

  private val chains = new AtomicReferenceArray[Array[Interceptor]](memberCount)

  /** The call after the last interceptor: the target's member, or the class's own implementation. */
  def terminal(pm: ProxyMember, target: AnyRef, args: Array[Any]): Any

  protected final def chainOf(pm: ProxyMember): Array[Interceptor] =
    val existing = chains.get(pm.slot)
    if existing ne null then existing else evaluate(pm)

  /** The member's chain on its first call, out of line (see [[MemberTable.member]]). */
  private def evaluate(pm: ProxyMember): Array[Interceptor] =
    this.synchronized {
      val again = chains.get(pm.slot)
      if again ne null then again
      else
        val seq   = if interceptorsOf == null then Nil else interceptorsOf(pm.member)
        val chain = new Array[Interceptor](if seq == null then 0 else seq.size)
        var i     = 0
        if seq != null then
          val it = seq.iterator
          while it.hasNext do
            val next = it.next()
            if next == null then throw new IllegalArgumentException("interceptor " + i + " for " + pm.where + " is null")
            chain(i) = next
            i += 1
        chains.set(pm.slot, chain)
        chain
    }

  /** The member's interceptors around `terminal`, on `target`. */
  protected final def run(pm: ProxyMember, target: AnyRef, args: Array[Any]): Any =
    val chain = chainOf(pm)
    if chain.length == 0 then terminal(pm, target, args) else around(pm, target, chain, args)

  /** A call with interceptors, out of line (see [[MemberTable.member]]). */
  private def around(pm: ProxyMember, target: AnyRef, chain: Array[Interceptor], args: Array[Any]): Any =
    chain(0).aroundInvoke(new Invocation0(new InvocationState(pm, target, chain, this), args))

/** The domain-neutral handler of 11.2 behind every delegating proxy of this runtime. Per call: the member of the shape
  * (resolved once), the target resolved once, the interceptor chain, the generated dispatcher. Exactly one of `source`
  * (contextual proxy) and `targetless` is non-null.
  */
private[runtime] final class RuntimeHandle(
    val shape: ShapeRuntime,
    source: TargetSource[AnyRef],
    interceptorsOf: Member => Seq[Interceptor],
    targetless: ProxyHandler,
    objectMethods: ObjectMethods
) extends FrameworkHandle(shape.memberCount, interceptorsOf):

  def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any =
    val pm = shape.member(member)
    if targetless ne null then withoutTarget(proxy, pm, args)
    else
      val target = source.target()
      pm.checkTarget(target)
      run(pm, target, args)

  /** A target-less proxy's call, out of line (see [[MemberTable.member]]). */
  private def withoutTarget(proxy: AnyRef, pm: ProxyMember, args: Array[Any]): Any =
    targetless.invoke(proxy, pm.member, ProxyArguments.seq(args))

  def terminal(pm: ProxyMember, target: AnyRef, args: Array[Any]): Any = pm.call(target, args)

  private def delegates(toString: Boolean): Boolean =
    (source ne null) && (objectMethods == ObjectMethods.Target || (toString && objectMethods == ObjectMethods.TargetToString))

  private def target(): AnyRef =
    val t = source.target()
    if t == null then throw new ArgumentTypeException(shape.entry.label + ": the target source returned null")
    t

  def proxyEquals(proxy: AnyRef, other: Any): Boolean =
    if delegates(false) then target().equals(other) else proxy eq other.asInstanceOf[AnyRef]

  def proxyHashCode(proxy: AnyRef): Int =
    if delegates(false) then target().hashCode else System.identityHashCode(proxy)

  def proxyToString(proxy: AnyRef): String =
    if delegates(true) then target().toString
    else shape.entry.label + "@" + Integer.toHexString(System.identityHashCode(proxy))

/** The handle of an intercepted instance (S4, milestone 3): the target is the instance itself, the terminal call its
  * class's own implementation through the generated subclass's `$reflectionSuper`. The subclass does not override
  * `equals`, `hashCode` and `toString`; the three methods below answer by identity should generated code ever call them.
  */
private[runtime] final class InterceptedHandle(val intercepted: InterceptedRuntime, interceptorsOf: Member => Seq[Interceptor])
    extends FrameworkHandle(intercepted.memberCount, interceptorsOf):

  def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any = run(intercepted.member(member), proxy, args)

  def terminal(pm: ProxyMember, target: AnyRef, args: Array[Any]): Any =
    target.asInstanceOf[InterceptedProxy].`$reflectionSuper`(pm.slot, args)

  def proxyEquals(proxy: AnyRef, other: Any): Boolean = proxy eq other.asInstanceOf[AnyRef]
  def proxyHashCode(proxy: AnyRef): Int               = System.identityHashCode(proxy)
  def proxyToString(proxy: AnyRef): String            = intercepted.entry.label + "@" + Integer.toHexString(System.identityHashCode(proxy))

/** What the contexts of one invocation share: the member, the target, the chain, the handle, and the attributes, created
  * on first use (phase 6b: one object per call instead of the invocation's state repeated in every context, so that the
  * contexts are small and none refers to another; decision 8(b) of phase 5).
  */
private[proxy] final class InvocationState(val pm: ProxyMember, val target: AnyRef, val chain: Array[Interceptor], val handle: FrameworkHandle):

  // `uninitialized`: no store in the constructor, so that a state C2 does not scalar-replace costs no volatile write.
  @volatile private var attrs: Attributes = scala.compiletime.uninitialized

  def attributes: Attributes =
    val m = attrs
    if m ne null then m
    else
      this.synchronized {
        if attrs eq null then attrs = new Attributes
        attrs
      }

/** An [[InvocationContext]]: an immutable value, the invocation's shared state and the arguments at one position of the
  * chain. `proceed` creates the context of the next interceptor; nothing is bound to a thread, so `proceed` works from
  * any thread, any number of times (A-15). The attributes are those of the state, shared by every context of the
  * invocation.
  *
  * Positions 0, 1 and 2 have classes of their own whose `proceed` calls the next interceptor itself (phase 6b, decision
  * 8(b) of phase 5): C2 inlines a call chain at most 15 calls deep and a method at most twice into itself, and a context
  * handed to a call it does not inline escapes. With one generic context every interceptor added three levels
  * (`aroundInvoke`, `proceed`, a shared `next`) and `proceed` recurred, so a chain of three was never inlined whole;
  * with these classes an interceptor adds two levels and no method of the runtime occurs twice. From position 3 on,
  * [[InvocationN]].
  */
private[proxy] sealed abstract class Invocation(state: InvocationState, args: Array[Any]) extends InvocationContext:

  final def target: AnyRef = state.target

  final def member: Member = state.pm.member

  final def parameters: Seq[Any] = ProxyArguments.seq(args)

  final def proceedToTarget(): Any = state.handle.terminal(state.pm, state.target, args)

  final def attributes: scala.collection.concurrent.Map[String, Any] = state.attributes

  override def toString: String = "InvocationContext(" + state.pm.where + ")"

private[proxy] final class Invocation0(state: InvocationState, args: Array[Any]) extends Invocation(state, args):

  def proceed(): Any =
    val chain = state.chain
    if chain.length > 1 then chain(1).aroundInvoke(new Invocation1(state, args)) else state.handle.terminal(state.pm, state.target, args)

  def proceedWith(parameters: Seq[Any]): Any =
    val a     = state.pm.validate(parameters)
    val chain = state.chain
    if chain.length > 1 then chain(1).aroundInvoke(new Invocation1(state, a)) else state.handle.terminal(state.pm, state.target, a)

private[proxy] final class Invocation1(state: InvocationState, args: Array[Any]) extends Invocation(state, args):

  def proceed(): Any =
    val chain = state.chain
    if chain.length > 2 then chain(2).aroundInvoke(new Invocation2(state, args)) else state.handle.terminal(state.pm, state.target, args)

  def proceedWith(parameters: Seq[Any]): Any =
    val a     = state.pm.validate(parameters)
    val chain = state.chain
    if chain.length > 2 then chain(2).aroundInvoke(new Invocation2(state, a)) else state.handle.terminal(state.pm, state.target, a)

private[proxy] final class Invocation2(state: InvocationState, args: Array[Any]) extends Invocation(state, args):

  def proceed(): Any =
    val chain = state.chain
    if chain.length > 3 then chain(3).aroundInvoke(new InvocationN(state, 3, args)) else state.handle.terminal(state.pm, state.target, args)

  def proceedWith(parameters: Seq[Any]): Any =
    val a     = state.pm.validate(parameters)
    val chain = state.chain
    if chain.length > 3 then chain(3).aroundInvoke(new InvocationN(state, 3, a)) else state.handle.terminal(state.pm, state.target, a)

/** The context at position 3 and later. */
private[proxy] final class InvocationN(state: InvocationState, position: Int, args: Array[Any]) extends Invocation(state, args):

  def proceed(): Any = next(args)

  def proceedWith(parameters: Seq[Any]): Any = next(state.pm.validate(parameters))

  private def next(arguments: Array[Any]): Any =
    val n     = position + 1
    val chain = state.chain
    if n < chain.length then chain(n).aroundInvoke(new InvocationN(state, n, arguments))
    else state.handle.terminal(state.pm, state.target, arguments)

private[proxy] object ProxyArguments:
  private val Empty: Seq[Any] = Vector.empty

  /** An immutable view of the argument array. */
  def seq(args: Array[Any]): Seq[Any] = if args == null || args.length == 0 then Empty else ArraySeq.unsafeWrapArray(args)

/** The attributes of one invocation ([[InvocationContext.attributes]]): a `concurrent.Map` whose operations hold the
  * map's lock. Not `TrieMap`, whose nodes are Java classes of the standard library that Scala.js does not link
  * (generated proxies, milestone 5); a lock, not a lock-free structure, because an invocation's attributes are few and
  * rarely contended. Based on `mutable.AbstractMap`, whose class already holds the forwarders of the collection traits,
  * so this class carries none that name `ClassTag` (`toArray`; forbidden-API scan, 13.1 rule 3).
  */
private[proxy] final class Attributes extends scala.collection.mutable.AbstractMap[String, Any], scala.collection.concurrent.Map[String, Any]:
  private val m = scala.collection.mutable.HashMap.empty[String, Any]

  def get(key: String): Option[Any]                         = synchronized(m.get(key))
  def iterator: Iterator[(String, Any)]                     = synchronized(m.toVector).iterator
  def addOne(kv: (String, Any)): this.type                  = { synchronized(m.addOne(kv)); this }
  def subtractOne(key: String): this.type                   = { synchronized(m.subtractOne(key)); this }
  def putIfAbsent(key: String, value: Any): Option[Any]     = synchronized { val old = m.get(key); if old.isEmpty then m.update(key, value); old }
  def remove(key: String, value: Any): Boolean              = synchronized { if m.get(key).contains(value) then { m.remove(key); true } else false }
  def replace(key: String, oldValue: Any, newValue: Any): Boolean = synchronized { if m.get(key).contains(oldValue) then { m.update(key, newValue); true } else false }
  def replace(key: String, value: Any): Option[Any]         = synchronized { val old = m.get(key); if old.isDefined then m.update(key, value); old }
  override def knownSize: Int                               = synchronized(m.size)
