package com.anjunar.scalaee.reflection.runtime.proxy

import java.util.concurrent.atomic.AtomicReferenceArray

import scala.annotation.switch
import scala.collection.concurrent.TrieMap
import scala.collection.immutable.ArraySeq

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.runtime.{ArgumentArrays, ClassDescriptorImpl, MethodImpl, ParameterImpl, PropertyImpl, Registry, Validation}
import com.anjunar.scalaee.reflection.spi.{Abi, ClassMetadata, GeneratedProxy, ProxyHandle, ProxyMemberSpec, ProxyModule}

// =====================================================================================================================
// The proxy runtime (architecture document 11.2 to 11.6) for generated proxies (docs/proxies/generated-proxies.md):
// one implementation for the JVM, the native image, Scala.js and Scala Native. A proxy is an instance of a class the
// generator wrote in Scala source; it passes every call to a ProxyHandle with the member's position in its shape. No
// java.lang.reflect, no key tables, no value-class conversion: the generated override receives and returns the
// member's own types.
// =====================================================================================================================

/** Closed-world proxy factory (11.4, 11.6). */
private[runtime] final class GeneratedProxyFactory(registry: Registry, data: ProxyShapes) extends ProxyFactory:

  private val runtimes = new AtomicReferenceArray[ShapeRuntime](data.entries.size)

  private[proxy] def runtimeOf(shape: ProxyShape): ShapeRuntime = runtime(data.registered(shape))

  private def runtime(e: ShapeEntry): ShapeRuntime =
    val existing = runtimes.get(e.shape.id)
    if existing ne null then existing
    else
      val created = new ShapeRuntime(e, registry)
      if runtimes.compareAndSet(e.shape.id, null, created) then created else runtimes.get(e.shape.id)

  def shapes: Seq[ProxyShape]                                           = data.shapes
  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape]              = data.shapeOf(cls)
  def proxyability(cls: ClassDescriptor[?]): Either[String, ProxyShape] = data.proxyability(cls)
  def shapeFor(interfaces: Seq[ClassDescriptor[?]]): Option[ProxyShape]  = data.shapeFor(interfaces)

  def newProxy(shape: ProxyShape, source: TargetSource[AnyRef], interceptors: Member => Seq[Interceptor], objectMethods: ObjectMethods): AnyRef =
    if source == null then throw new IllegalArgumentException("source is null")
    if objectMethods == null then throw new IllegalArgumentException("objectMethods is null")
    val r = runtime(data.registered(shape))
    r.create(new RuntimeHandle(r, source, interceptors, null, objectMethods))

  def newTargetless(shape: ProxyShape, handler: ProxyHandler): AnyRef =
    if handler == null then throw new IllegalArgumentException("handler is null")
    val r = runtime(data.registered(shape))
    r.create(new RuntimeHandle(r, null, null, handler, ObjectMethods.Identity))

  def isProxy(value: Any): Boolean = value match
    case p: GeneratedProxy => p.`$reflectionProxyHandle`.isInstanceOf[RuntimeHandle]
    case _                 => false

/** A registered shape at run time: the module's proxy classes ([[ProxyModule]]), found and checked on the first proxy
  * of the shape, and its members, each resolved on its first call: the descriptor, the generated dispatcher and index
  * of the trait that declares it.
  */
private[runtime] final class ShapeRuntime(val entry: ShapeEntry, registry: Registry):

  private val specs   = entry.spec.members
  private val members = new AtomicReferenceArray[ProxyMember](specs.size)

  /** The module's proxy classes, checked like a metadata module (ADR-028). */
  private val module: ProxyModule =
    val m = entry.module.proxies
    if m == null then
      throw new MetadataAbiException(
        "Metadata module '" + entry.module.id + "' registers proxy shape " + entry.label + ", but returns no proxy classes (MetadataModule.proxies)"
      )
    if m.abiVersion != Abi.Version then
      throw new MetadataAbiException(
        s"Proxy module '${m.id}' (${m.getClass.getName}) was generated for ABI ${m.abiVersion}; this runtime supports ABI ${Abi.Version} to ${Abi.Version}. " +
          "Rebuild the module with a generator that matches this runtime."
      )
    if m.id != entry.module.id then
      throw new MetadataAbiException("Metadata module '" + entry.module.id + "' returns the proxy classes of module '" + m.id + "'")
    m

  def memberCount: Int = specs.size

  def create(handle: RuntimeHandle): AnyRef = module.newProxy(entry.local, handle)

  /** Member `index` of the shape, resolved on its first call. */
  def member(index: Int): ProxyMember =
    val existing = members.get(index)
    if existing ne null then existing
    else
      if index < 0 || index >= specs.size then
        throw new MetadataAbiException("Proxy shape " + entry.label + " has no member " + index + " (" + specs.size + " members)")
      val s = specs(index)
      val owner = registry.bySymbol(SymbolId(s.owner)) match
        case Some(d: ClassDescriptorImpl[?]) => d
        case _ =>
          throw new MetadataAbiException("Proxy shape " + entry.label + ": member " + index + " belongs to " + SymbolId(s.owner).fullName + ", which no module describes")
      val created = ProxyMember.of(index, s.kind, owner, s.member)
      if members.compareAndSet(index, null, created) then created else members.get(index)

/** One member of a shape: the descriptor of the trait that declares it, the generated dispatcher and index to call, the
  * target check, and the validation of replaced arguments (`proceedWith`).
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
    if (target == null) || !owner.isInstance(target) then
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

/** The domain-neutral handler of 11.2 behind every proxy of this runtime. Per call: the member of the shape (resolved
  * once), the target resolved once, the interceptor chain, the generated dispatcher. Exactly one of `source`
  * (contextual proxy) and `targetless` is non-null.
  */
private[runtime] final class RuntimeHandle(
    val shape: ShapeRuntime,
    source: TargetSource[AnyRef],
    interceptorsOf: Member => Seq[Interceptor],
    targetless: ProxyHandler,
    objectMethods: ObjectMethods
) extends ProxyHandle:

  /** Interceptors per member, evaluated once per member and proxy (11.6). */
  private val chains = new AtomicReferenceArray[Array[Interceptor]](shape.memberCount)

  def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any =
    val pm = shape.member(member)
    if targetless ne null then targetless.invoke(proxy, pm.member, ProxyArguments.seq(args))
    else
      val target = source.target()
      pm.checkTarget(target)
      val chain = chainOf(pm)
      if chain.length == 0 then pm.call(target, args)
      else chain(0).aroundInvoke(new Invocation(pm, target, args, chain, 0, null))

  private def chainOf(pm: ProxyMember): Array[Interceptor] =
    val existing = chains.get(pm.slot)
    if existing ne null then existing
    else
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

/** An [[InvocationContext]]: an immutable value. `proceed` creates the context of the next interceptor; nothing is bound
  * to a thread, so `proceed` works from any thread, any number of times (A-15). The attributes are created on first use
  * and shared by every context of the invocation (held by the first).
  */
private[proxy] final class Invocation(
    pm: ProxyMember,
    val target: AnyRef,
    args: Array[Any],
    chain: Array[Interceptor],
    position: Int,
    first: Invocation
) extends InvocationContext:

  @volatile private var attrs: TrieMap[String, Any] = null

  def member: Member = pm.member

  def parameters: Seq[Any] = ProxyArguments.seq(args)

  def proceed(): Any = next(args)

  def proceedWith(parameters: Seq[Any]): Any = next(pm.validate(parameters))

  private def next(arguments: Array[Any]): Any =
    val n = position + 1
    if n < chain.length then chain(n).aroundInvoke(new Invocation(pm, target, arguments, chain, n, if first eq null then this else first))
    else pm.call(target, arguments)

  def attributes: scala.collection.concurrent.Map[String, Any] =
    if first ne null then first.attributes
    else
      val m = attrs
      if m ne null then m
      else
        this.synchronized {
          if attrs eq null then attrs = TrieMap.empty[String, Any]
          attrs
        }

  override def toString: String = "InvocationContext(" + pm.where + ")"

private[proxy] object ProxyArguments:
  private val Empty: Seq[Any] = Vector.empty

  /** An immutable view of the argument array. */
  def seq(args: Array[Any]): Seq[Any] = if args == null || args.length == 0 then Empty else ArraySeq.unsafeWrapArray(args)
