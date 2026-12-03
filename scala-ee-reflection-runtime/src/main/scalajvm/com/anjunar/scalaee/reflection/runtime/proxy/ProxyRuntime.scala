package com.anjunar.scalaee.reflection.runtime.proxy

import java.lang.reflect.{InvocationHandler, Method as JvmMethod, Proxy}
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.{AtomicInteger, AtomicReferenceArray}

import scala.annotation.switch
import scala.collection.concurrent.TrieMap
import scala.collection.immutable.ArraySeq
import scala.collection.mutable

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.*
import com.anjunar.scalaee.reflection.internal.Discovery
import com.anjunar.scalaee.reflection.runtime.{ArgumentArrays, ClassDescriptorImpl, MethodImpl, ParameterImpl, PropertyImpl, Registry, Validation}
import com.anjunar.scalaee.reflection.spi.{Abi, ClassMetadata, ProxyModule}

// =====================================================================================================================
// The JVM's proxy runtime (architecture document 11.2 to 11.6; phase 5), moved from the AP0-P spike (spikes/ap0-proxy,
// docs/ap0/proxy-poc.md) onto ABI 3. The proxy boundary of ADR-007: the only runtime code that names java.lang.reflect.
// It never calls Method.invoke or InvocationHandler.invokeDefault, and creates no proxy itself: proxies come from the
// generated call sites of each module (spi.ProxyModule, 13.1 rule 7).
// =====================================================================================================================

/** The proxy factory of the JVM and the native image. */
private[runtime] object ProxyPlatform:
  def factory(registry: Registry, shapes: ProxyShapes): ProxyFactory = new JvmProxyFactory(registry, shapes, ModuleCallSites.of(registry))

/** Anchor entry of the runtime's own `META-INF/services/com.anjunar.scalaee.reflection.spi.ProxyModule` (13.2): never
  * instantiated (Discovery skips it by type). Without it a native image built with `--exact-reachability-metadata` and
  * no module with proxy shapes would fail in `ServiceLoader`, where the JVM finds none, as for
  * `NoMetadataModuleAnchor`.
  */
final class NoProxyModuleAnchor extends ProxyModule:
  def id: String                                    = "scala_ee_reflection_runtime_anchor"
  def abiVersion: Int                               = Abi.Version
  def newProxyInstance(shape: Int, h: InvocationHandler): AnyRef = noSuchShape(shape)

/** How a registered shape becomes a JDK proxy instance. */
private[runtime] abstract class ShapeCreation:
  def create(shape: ShapeRuntime, handler: InvocationHandler): AnyRef

/** The production path: each module's generated call sites (`spi.ProxyModule`), found through `ServiceLoader` when the
  * factory is created, checked for their ABI and joined to their metadata module by id.
  */
private[runtime] final class ModuleCallSites(byId: Map[String, ProxyModule]) extends ShapeCreation:
  def create(shape: ShapeRuntime, handler: InvocationHandler): AnyRef =
    val e = shape.entry
    byId.get(e.module.id) match
      case Some(m) => m.newProxyInstance(e.local, handler)
      case None =>
        throw new MetadataAbiException(
          "Metadata module '" + e.module.id + "' registers proxy shape " + e.label + ", but its proxy call sites (" +
            "com.anjunar.scalaee.reflection.generated." + e.module.id + ".Proxies, a spi.ProxyModule) are not on the class path"
        )

private[runtime] object ModuleCallSites:
  def of(registry: Registry): ModuleCallSites =
    val found = Discovery.proxyModules().sortBy(_.id)
    var i     = 0
    while i < found.size do
      val m = found(i)
      if m.abiVersion != Abi.Version then
        throw new MetadataAbiException(
          s"Proxy module '${m.id}' (${m.getClass.getName}) was generated for ABI ${m.abiVersion}; this runtime supports ABI ${Abi.Version} to ${Abi.Version}. " +
            "Rebuild the module with a generator that matches this runtime."
        )
      if i > 0 && found(i - 1).id == m.id then throw new RegistryConflictException(s"Two proxy modules with id '${m.id}' on the classpath")
      i += 1
    new ModuleCallSites(found.iterator.map(m => m.id -> m).toMap)

/** Test seam for the native-image check of the JSON registration alone (17.9 check 9, image B): the same factory with a
  * creation path that the test program supplies, which builds the interface array at run time. Production code never
  * uses it; a program that does never reaches the generated call sites, so only `reachability-metadata.json` registers
  * the shapes.
  */
object ProxyTesting:

  /** Creates a proxy for interfaces in canonical order; the test program calls `Proxy.newProxyInstance` itself. */
  abstract class Creation:
    def create(interfaces: Array[Class[?]], handler: InvocationHandler): AnyRef

  def factoryWith(registry: ClassRegistry, creation: Creation): ProxyFactory =
    val r = registry match
      case r: Registry => r
      case other       => throw new ReflectionException("Not the runtime registry of scala-ee-reflection-runtime: " + other.getClass.getName)
    new JvmProxyFactory(r, new ProxyShapes(r, r.proxyShapeSpecs), new ShapeCreation:
      def create(shape: ShapeRuntime, handler: InvocationHandler): AnyRef = creation.create(shape.interfaceClasses, handler)
    )

  /** Diagnostics of a factory of this runtime: per registered shape, the JVM methods seen so far and their members. */
  def mappings(factory: ProxyFactory): Seq[String] = factory match
    case f: JvmProxyFactory => f.mappings
    case _                  => Nil

  /** The merged key table of a shape (11.3): `key -> member`, sorted. */
  def keyTable(factory: ProxyFactory, shape: ProxyShape): Seq[String] = factory match
    case f: JvmProxyFactory => f.runtimeOf(shape).keyTable
    case _                  => Nil

  /** Cache misses of a shape: one per distinct `java.lang.reflect.Method` seen (11.3). */
  def misses(factory: ProxyFactory, shape: ProxyShape): Int = factory match
    case f: JvmProxyFactory => f.runtimeOf(shape).misses
    case _                  => 0

/** Closed-world proxy factory (11.4, 11.6) of the JVM and the native image. */
private[runtime] final class JvmProxyFactory(registry: Registry, data: ProxyShapes, creation: ShapeCreation) extends ProxyFactory:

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
    creation.create(r, new ProxyInvocationHandler(r, source, interceptors, null, objectMethods))

  def newTargetless(shape: ProxyShape, handler: ProxyHandler): AnyRef =
    if handler == null then throw new IllegalArgumentException("handler is null")
    val r = runtime(data.registered(shape))
    creation.create(r, new ProxyInvocationHandler(r, null, null, handler, ObjectMethods.Identity))

  def isProxy(value: Any): Boolean = value match
    case ref: AnyRef => Proxy.isProxyClass(ref.getClass) && Proxy.getInvocationHandler(ref).isInstanceOf[ProxyInvocationHandler]
    case _           => false

  private[proxy] def mappings: Seq[String] =
    val b = Vector.newBuilder[String]
    var i = 0
    while i < runtimes.length do
      val r = runtimes.get(i)
      if r ne null then r.resolved.foreach(l => b += r.entry.label + " " + l)
      i += 1
    b.result()

/** The JVM key of 11.3 of a method a proxy passes: its name and the JVM descriptors of its parameters, without the
  * return type. Uses only the accessors ADR-007 allows at the proxy boundary.
  */
private[proxy] object ProxyKeys:
  def of(m: JvmMethod): String =
    val b  = new java.lang.StringBuilder(m.getName).append('(')
    val ps = m.getParameterTypes
    var i  = 0
    while i < ps.length do
      b.append(ps(i).descriptorString)
      i += 1
    b.append(')').toString

  /** The key of a stored descriptor `name(params)return`: everything up to `)`. */
  def keyOf(descriptor: String): String = descriptor.substring(0, descriptor.indexOf(')') + 1)

  def returnOf(descriptor: String): String = descriptor.substring(descriptor.indexOf(')') + 1)

  /** The parameter descriptors of a stored descriptor, in order. */
  def parametersOf(descriptor: String): Vector[String] =
    val b = Vector.newBuilder[String]
    var i = descriptor.indexOf('(') + 1
    val end = descriptor.indexOf(')')
    while i < end do
      var j = i
      while descriptor.charAt(j) == '[' do j += 1
      j = if descriptor.charAt(j) == 'L' then descriptor.indexOf(';', j) + 1 else j + 1
      b += descriptor.substring(i, j)
      i = j
    b.result()

/** A registered shape on the JVM: its interfaces' classes, its merged key table (11.3) built on first use, and the
  * cache `java.lang.reflect.Method -> entry`. A JDK proxy class passes the same `Method` instances on every call, so each
  * method costs one miss and every later call is an identity hit (E-22).
  */
private[runtime] final class ShapeRuntime(val entry: ShapeEntry, registry: Registry):
  private val cache     = new ConcurrentHashMap[JvmMethod, KeyEntry]()
  private val missCount = new AtomicInteger()
  @volatile private var table: MemberTable = null

  /** The interfaces' classes in canonical order, for the test seam only (a constant array lives in generated code). */
  def interfaceClasses: Array[Class[?]] =
    val a = new Array[Class[?]](entry.interfaces.size)
    var i = 0
    while i < a.length do
      a(i) = entry.interfaces(i).runtimeClass
      i += 1
    a

  def misses: Int = missCount.get

  private[proxy] def tableOf(): MemberTable =
    val t = table
    if t ne null then t
    else
      this.synchronized {
        if table eq null then table = MemberTable.build(entry, registry)
        table
      }

  private[proxy] def memberCount: Int = tableOf().members

  private[proxy] def keyEntry(m: JvmMethod): KeyEntry =
    val hit = cache.get(m)
    if hit ne null then hit else miss(m)

  private def miss(m: JvmMethod): KeyEntry =
    missCount.incrementAndGet()
    val key   = ProxyKeys.of(m)
    val found = tableOf().byKey.get(key)
    if found eq null then
      throw new UnmappedProxyMethodException(
        "Proxy shape " + entry.label + " has no member for the JVM method " + key + " declared in " + m.getDeclaringClass.getName +
          " (a member the compiler adds after TASTy is written, such as the initialiser of a concrete trait val, is never proxied; 11.3)"
      )
    val previous = cache.putIfAbsent(m, found)
    if previous ne null then previous else found

  /** `key -> member` for every method seen so far, sorted. */
  def resolved: Seq[String] =
    val b  = Vector.newBuilder[String]
    val it = cache.entrySet().iterator()
    while it.hasNext do
      val e = it.next()
      b += ProxyKeys.of(e.getKey) + " -> " + e.getValue.describe
    b.result().sorted

  def keyTable: Seq[String] =
    val b  = Vector.newBuilder[String]
    val it = tableOf().byKey.entrySet().iterator()
    while it.hasNext do
      val e = it.next()
      b += e.getKey + " -> " + e.getValue.describe
    b.result().sorted

/** The merged key table of a shape (11.3): the tables of its interfaces and of their described base traits. For a key
  * declared by several traits the most specific declaration wins, that is the trait that extends the others; between
  * unrelated traits the first in canonical order (each interface followed by its base traits). `members` counts the
  * distinct members, the size of a handler's interceptor cache.
  */
private[proxy] final class MemberTable(val byKey: java.util.HashMap[String, KeyEntry], val members: Int)

private[proxy] object MemberTable:

  private final class Candidate(val owner: ClassDescriptorImpl[?], val property: Boolean, val position: Int, val descriptor: String)

  def build(shape: ShapeEntry, registry: Registry): MemberTable =
    val traits = mutable.ArrayBuffer.empty[ClassDescriptorImpl[?]]
    def add(d: ClassDescriptorImpl[?]): Unit = if !traits.exists(_ eq d) then traits += d
    shape.interfaces.foreach { iface =>
      add(iface)
      iface.slot.entry.baseClasses.foreach { b =>
        registry.bySymbol(SymbolId(b)) match
          case Some(bd: ClassDescriptorImpl[?]) if bd.kind == ClassKind.Trait || bd.kind == ClassKind.JavaInterface => add(bd)
          case _                                                                                                => ()
      }
    }
    val candidates = new java.util.LinkedHashMap[String, mutable.ArrayBuffer[Candidate]]()
    def candidate(c: Candidate): Unit =
      val key  = ProxyKeys.keyOf(c.descriptor)
      var list = candidates.get(key)
      if list == null then
        list = mutable.ArrayBuffer.empty[Candidate]
        candidates.put(key, list)
      list += c
    traits.foreach { t =>
      if t.slot.entry.proxyable then
        val spec = t.state.spec
        var i    = 0
        while i < spec.properties.size do
          spec.properties(i).proxyKeys.foreach(d => candidate(new Candidate(t, true, i, d)))
          i += 1
        i = 0
        while i < spec.methods.size do
          spec.methods(i).proxyKeys.foreach(d => candidate(new Candidate(t, false, i, d)))
          i += 1
    }

    val byKey   = new java.util.HashMap[String, KeyEntry]()
    val members = new java.util.HashMap[String, ProxyMember]()
    var slots   = 0
    val it      = candidates.entrySet().iterator()
    while it.hasNext do
      val e    = it.next()
      val key  = e.getKey
      val list = e.getValue
      val best = list.find(c => list.forall(o => (o.owner eq c.owner) || c.owner.slot.entry.baseClasses.contains(o.owner.id.value))).getOrElse(list.head)
      val arity = ProxyKeys.parametersOf(best.descriptor).size
      val kind =
        if !best.property then ProxyMember.Invoke
        else if arity == 0 then ProxyMember.Get
        else if arity == 1 then ProxyMember.Set
        else throw new MetadataAbiException(best.owner.fullName + ": the property key " + best.descriptor + " has more than one parameter")
      val id = best.owner.id.value + "/" + kind + "/" + best.position
      var pm = members.get(id)
      if pm == null then
        pm = ProxyMember.of(slots, kind, best.owner, best.position, registry)
        slots += 1
        members.put(id, pm)
      byKey.put(key, KeyEntry.of(pm, best.descriptor, registry))

    // equals, hashCode and toString reach the handler like any other method (11.2); the ObjectMethods policy decides.
    byKey.put("equals(Ljava/lang/Object;)", KeyEntry.objectMethod(KeyEntry.Equals, "equals"))
    byKey.put("hashCode()", KeyEntry.objectMethod(KeyEntry.HashCode, "hashCode"))
    byKey.put("toString()", KeyEntry.objectMethod(KeyEntry.ToString, "toString"))
    new MemberTable(byKey, slots)

/** Converts between a described value class and its underlying value through the value class's own generated metadata
  * (11.2): `construct` of its primary constructor and `get` of the property of its parameter.
  */
private[proxy] final class ValueClassCodec(metadata: ClassMetadata, constructIndex: Int, getIndex: Int, val cls: Class[?]):

  /** The descriptor representation (the boxed value class) of the underlying value the proxy passes. */
  def box(underlying: AnyRef): AnyRef =
    // new Array[Any](1), not Array[Any](x): the latter passes ClassTag.Any (13.1 rule 3)
    val single = new Array[Any](1)
    single(0) = underlying
    metadata.construct(constructIndex, single).asInstanceOf[AnyRef]

  /** The underlying value the proxy expects for a boxed value-class result. */
  def unbox(value: Any): AnyRef = if value == null then null else metadata.get(getIndex, value.asInstanceOf[AnyRef]).asInstanceOf[AnyRef]

private[proxy] object ValueClassCodec:

  /** The codec of `cls` if it is a described value class, else `null`. */
  def of(cls: Class[?], registry: Registry): ValueClassCodec =
    if cls == null || cls.isPrimitive || cls.isArray then null
    else
      registry.forClass(cls) match
        case Some(d: ClassDescriptorImpl[?]) if d.modifiers.isValueClass =>
          val spec        = d.state.spec
          val constructor = spec.constructors.find(c => c.primary && c.index >= 0)
          val underlying  = spec.properties.find(p => p.constructorParameter == 0 && p.notReadable.isEmpty)
          if constructor.isEmpty || underlying.isEmpty then
            throw new MetadataAbiException(
              "value class " + d.fullName + " is in the signature of a proxied member, but its metadata has no invocable primary constructor or readable underlying property (11.2)"
            )
          new ValueClassCodec(d.state.metadata, constructor.get.index, underlying.get.getter, cls)
        case _ => null

/** One JVM key of a shape as the handler sees it: the member it reaches and the conversions between the proxy's
  * representation and the descriptor representation (11.2). A value-class parameter arrives as the underlying value where
  * the called JVM method declares the underlying type, and as the boxed value class where the method is the bridge of an
  * overridden generic member (another key, `load(Ljava/lang/Object;)` beside `load(J)`): it is boxed unless it is an
  * instance of the value class already. A value-class result is unboxed when the stored descriptor of the key returns
  * the underlying type. The generator makes a trait whose value-class result shares its key with a generic declaration
  * not proxyable: the JDK passes two `Method`s that the allowed accessors cannot tell apart (docs/phase5/report.md).
  * Only keys with value classes copy the argument array.
  */
private[proxy] final class KeyEntry(
    val objectKind: Int,
    val member: ProxyMember,
    wrap: Array[ValueClassCodec],
    unwrap: ValueClassCodec,
    val descriptor: String
):
  def describe: String = if member == null then descriptor else member.where

  def fromProxy(args: Array[AnyRef]): Array[AnyRef] =
    if wrap == null then args
    else
      val out = new Array[AnyRef](args.length)
      var i   = 0
      while i < args.length do
        val w = wrap(i)
        val a = args(i)
        out(i) = if (w == null) || w.cls.isInstance(a) then a else w.box(a)
        i += 1
      out

  def toProxy(result: Any): AnyRef = if unwrap == null then result.asInstanceOf[AnyRef] else unwrap.unbox(result)

private[proxy] object KeyEntry:
  final val Equals   = 1
  final val HashCode = 2
  final val ToString = 3

  def objectMethod(kind: Int, name: String): KeyEntry = new KeyEntry(kind, null, null, null, name)

  def of(pm: ProxyMember, descriptor: String, registry: Registry): KeyEntry =
    val classes = pm.parameterClasses
    var wrap: Array[ValueClassCodec] = null
    var i = 0
    while i < classes.length do
      val codec = ValueClassCodec.of(classes(i), registry)
      if codec != null then
        if wrap == null then wrap = new Array[ValueClassCodec](classes.length)
        wrap(i) = codec
      i += 1
    val resultCodec = ValueClassCodec.of(pm.resultClass, registry)
    val unwrap      = if resultCodec == null || ProxyKeys.returnOf(descriptor) == resultCodec.cls.descriptorString then null else resultCodec
    new KeyEntry(0, pm, wrap, unwrap, descriptor)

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
    ownerClass: Class[?],
    parameters: Vector[ParameterImpl],
    valueClass: Class[?],
    val parameterClasses: Array[Class[?]],
    val resultClass: Class[?],
    val where: String
):
  def checkTarget(target: AnyRef): Unit =
    if (target == null) || !ownerClass.isInstance(target) then
      if target == null then throw new ArgumentTypeException(where + ": the target source returned null")
      throw new ArgumentTypeException(where + ": the target source returned a " + target.getClass.getName + ", which is not a " + owner.fullName)

  /** Calls the application member through the generated dispatcher (never `Method.invoke`). */
  def call(target: AnyRef, args: Array[AnyRef]): Any = (kind: @switch) match
    case ProxyMember.Invoke => metadata.invoke(index, target, args.asInstanceOf[Array[Any]])
    case ProxyMember.Get    => metadata.get(index, target)
    case _                  => metadata.set(index, target, args(0))

  /** Replaced arguments (`proceedWith`), validated like any invocation (10.3); in descriptor representation. */
  def validate(arguments: Seq[Any]): Array[AnyRef] =
    val values = ArgumentArrays.array(arguments)
    (kind: @switch) match
      case ProxyMember.Invoke => Validation.arguments(where, parameters, values)
      case ProxyMember.Get =>
        if values.length != 0 then throw new ArgumentCountException(s"$where: expected 0 argument(s), got ${values.length}")
      case _ =>
        if values.length != 1 then throw new ArgumentCountException(s"$where: expected 1 argument(s), got ${values.length}")
        Validation.value(where, "value", valueClass, values(0))
    values.asInstanceOf[Array[AnyRef]]

private[proxy] object ProxyMember:
  final val Invoke = 0
  final val Get    = 1
  final val Set    = 2

  private val NoClasses = new Array[Class[?]](0)

  def of(slot: Int, kind: Int, owner: ClassDescriptorImpl[?], position: Int, registry: Registry): ProxyMember =
    val state    = owner.state
    val metadata = state.metadata
    if kind == Invoke then
      val spec = state.spec.methods(position)
      val m    = state.methods(position).asInstanceOf[MethodImpl[?]]
      if spec.index < 0 then
        throw new MetadataAbiException(m.toString + " has proxy keys but is not invocable: " + spec.notInvocable.getOrElse("no reason recorded"))
      val params = m.parameters.asInstanceOf[Vector[ParameterImpl]]
      val classes = new Array[Class[?]](params.size)
      var i = 0
      while i < classes.length do
        classes(i) = params(i).runtimeClass
        i += 1
      val result = spec.returnType.classSymbol.flatMap(registry.bySymbol).map(_.runtimeClass).orNull
      new ProxyMember(slot, kind, owner, m, metadata, spec.index, owner.runtimeClass, params, null, classes, result, m.toString)
    else
      val spec = state.spec.properties(position)
      val p    = state.properties(position).asInstanceOf[PropertyImpl[?]]
      val name = owner.fullName + "." + spec.name
      if kind == Get then
        if spec.notReadable.isDefined then throw new MetadataAbiException(name + " has proxy keys but is not readable: " + spec.notReadable.get)
        new ProxyMember(slot, kind, owner, p, metadata, spec.getter, owner.runtimeClass, Vector.empty, null, NoClasses, p.runtimeClass, name)
      else
        if spec.setter < 0 then throw new MetadataAbiException(name + " has a setter key but is read-only")
        val classes = new Array[Class[?]](1)
        classes(0) = p.runtimeClass
        new ProxyMember(slot, kind, owner, p, metadata, spec.setter, owner.runtimeClass, Vector.empty, p.runtimeClass, classes, null, name + "_=")

/** The domain-neutral handler of 11.2. Per call: map the `java.lang.reflect.Method` to a [[KeyEntry]] (identity cache
  * per shape), convert value-class arguments, resolve the target once, run the interceptor chain, call the generated
  * dispatcher, convert a value-class result. Exactly one of `source` (contextual proxy) and `targetless` is non-null.
  */
private[runtime] final class ProxyInvocationHandler(
    val shape: ShapeRuntime,
    source: TargetSource[AnyRef],
    interceptorsOf: Member => Seq[Interceptor],
    targetless: ProxyHandler,
    objectMethods: ObjectMethods
) extends InvocationHandler:

  /** Interceptors per member, evaluated once per member and proxy (11.6). */
  private val chains = new AtomicReferenceArray[Array[Interceptor]](shape.memberCount)

  def invoke(proxy: AnyRef, method: JvmMethod, args: Array[AnyRef]): AnyRef =
    val k = shape.keyEntry(method)
    if k.objectKind != 0 then objectMethod(proxy, k.objectKind, args)
    else
      val pm        = k.member
      val arguments = k.fromProxy(args)
      val result =
        if targetless ne null then targetless.invoke(proxy, pm.member, ProxyArguments.seq(arguments))
        else
          val target = source.target()
          pm.checkTarget(target)
          val chain = chainOf(pm)
          if chain.length == 0 then pm.call(target, arguments)
          else chain(0).aroundInvoke(new Invocation(pm, target, arguments, chain, 0, null))
      k.toProxy(result)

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

  private def objectMethod(proxy: AnyRef, kind: Int, args: Array[AnyRef]): AnyRef =
    val delegate = (source ne null) && (objectMethods == ObjectMethods.Target || (objectMethods == ObjectMethods.TargetToString && kind == KeyEntry.ToString))
    if delegate then
      val target = source.target()
      if target == null then throw new ArgumentTypeException(shape.entry.label + ": the target source returned null")
      (kind: @switch) match
        case KeyEntry.Equals   => java.lang.Boolean.valueOf(target.equals(args(0)))
        case KeyEntry.HashCode => java.lang.Integer.valueOf(target.hashCode)
        case _                 => target.toString
    else
      (kind: @switch) match
        case KeyEntry.Equals   => java.lang.Boolean.valueOf(proxy eq args(0))
        case KeyEntry.HashCode => java.lang.Integer.valueOf(System.identityHashCode(proxy))
        case _                 => shape.entry.label + "@" + Integer.toHexString(System.identityHashCode(proxy))

/** An [[InvocationContext]]: an immutable value. `proceed` creates the context of the next interceptor; nothing is bound
  * to a thread, so `proceed` works from any thread, any number of times (A-15). The attributes are created on first use
  * and shared by every context of the invocation (held by the first).
  */
private[proxy] final class Invocation(
    pm: ProxyMember,
    val target: AnyRef,
    args: Array[AnyRef],
    chain: Array[Interceptor],
    position: Int,
    first: Invocation
) extends InvocationContext:

  @volatile private var attrs: TrieMap[String, Any] = null

  def member: Member = pm.member

  def parameters: Seq[Any] = ProxyArguments.seq(args)

  def proceed(): Any = next(args)

  def proceedWith(parameters: Seq[Any]): Any = next(pm.validate(parameters))

  private def next(arguments: Array[AnyRef]): Any =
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

  /** An immutable view of the argument array; the JDK passes `null` for methods without parameters. */
  def seq(args: Array[AnyRef]): Seq[Any] = if args == null || args.length == 0 then Empty else ArraySeq.unsafeWrapArray(args)
