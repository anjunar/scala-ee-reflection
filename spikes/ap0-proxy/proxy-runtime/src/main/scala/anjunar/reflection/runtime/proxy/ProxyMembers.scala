package anjunar.reflection.runtime.proxy

import java.lang.reflect.Method as JvmMethod
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

import scala.annotation.switch
import scala.collection.mutable

import anjunar.reflection.*
import anjunar.reflection.intercept.*
import anjunar.reflection.runtime.{ClassDescriptorImpl, Registry, Validation}
import anjunar.reflection.spi.{ClassMetadata, ParameterSpec, ProxyClassMetadata, ProxyMetadataModule}

/** The JVM key of 11.3: method name and the JVM descriptors of the parameters, without the return type. Uses only the
  * accessors ADR-007 allows at the proxy boundary.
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

/** A registered shape with its method table (11.3): one `ConcurrentHashMap[java.lang.reflect.Method, ProxyMember]`
  * per shape. A JDK proxy class passes the same `Method` instances on every call, so each method costs one miss.
  */
final class RegisteredShape private[proxy] (
    val shape: ProxyShape,
    val module: ProxyMetadataModule,
    val local: Int,
    val key: String,
    registry: Registry
):
  private val cache     = new ConcurrentHashMap[JvmMethod, ProxyMember]()
  private val missCount = new AtomicInteger()
  @volatile private var table: MemberTable = null

  def interfaces: Seq[ClassDescriptor[?]] = shape.interfaces

  /** `Proxy[a.B, c.D]`, used by the default `toString`. */
  val label: String = "Proxy[" + key.replace(",", ", ") + "]"

  /** Number of cache misses so far: one per distinct `java.lang.reflect.Method` seen. */
  def misses: Int = missCount.get

  /** `key -> member` for every method seen so far, sorted; for diagnostics and check 1. */
  def resolved: Seq[String] =
    val b  = Vector.newBuilder[String]
    val it = cache.entrySet().iterator()
    while it.hasNext do
      val e = it.next()
      b += ProxyKeys.of(e.getKey) + " -> " + e.getValue.describe
    b.result().sorted

  /** All keys of the merged table with the member each reaches, sorted. */
  def keyTable(): Seq[String] =
    val t  = tableOf()
    val b  = Vector.newBuilder[String]
    val it = t.byKey.entrySet().iterator()
    while it.hasNext do
      val e = it.next()
      b += e.getKey + " -> " + e.getValue.describe
    b.result().sorted

  private[proxy] def memberCount: Int = tableOf().size

  private[proxy] def tableOf(): MemberTable =
    val t = table
    if t ne null then t else build()

  private def build(): MemberTable = this.synchronized {
    if table eq null then table = MemberTable.build(this, registry)
    table
  }

  private[proxy] def member(m: JvmMethod): ProxyMember =
    val hit = cache.get(m)
    if hit ne null then hit else miss(m)

  private def miss(m: JvmMethod): ProxyMember =
    missCount.incrementAndGet()
    val key   = ProxyKeys.of(m)
    val found = tableOf().byKey.get(key)
    if found eq null then
      throw new UnmappedProxyMethodException(
        "Proxy shape " + label + " has no member for the JVM method " + key + " declared in " + m.getDeclaringClass.getName
      )
    val previous = cache.putIfAbsent(m, found)
    if previous ne null then previous else found

/** The merged key table of a shape: the tables of its interfaces and their base traits; for a key declared by several
  * traits the most specific declaration wins, otherwise the first in canonical order (the JDK passes the `Method` of
  * the foremost interface as well).
  */
private[proxy] final class MemberTable(val byKey: java.util.HashMap[String, ProxyMember], val size: Int)

private[proxy] object MemberTable:

  private final class Candidate(val owner: ClassDescriptorImpl[?], val ref: Int)

  def build(shape: RegisteredShape, registry: Registry): MemberTable =
    val traits = mutable.ArrayBuffer.empty[ClassDescriptorImpl[?]]
    def add(d: ClassDescriptorImpl[?]): Unit = if !traits.exists(_ eq d) then traits += d
    for iface <- shape.interfaces do
      val d = iface.asInstanceOf[ClassDescriptorImpl[?]]
      add(d)
      for b <- d.slot.entry.baseClasses do
        registry.bySymbol(SymbolId(b)) match
          case Some(bd: ClassDescriptorImpl[?]) if bd.kind == ClassKind.Trait => add(bd)
          case _                                                             => ()

    val candidates = new java.util.LinkedHashMap[String, mutable.ArrayBuffer[Candidate]]()
    for t <- traits do
      t.state.metadata match
        case pm: ProxyClassMetadata[?] =>
          val keys = pm.proxyKeys
          val refs = pm.proxyIndices
          if keys.length != refs.length then
            throw new MetadataAbiException(t.fullName + ": proxyKeys and proxyIndices differ in length")
          var i = 0
          while i < keys.length do
            var list = candidates.get(keys(i))
            if list == null then
              list = mutable.ArrayBuffer.empty[Candidate]
              candidates.put(keys(i), list)
            list += new Candidate(t, refs(i))
            i += 1
        case _ => ()

    val byKey   = new java.util.HashMap[String, ProxyMember]()
    val members = new java.util.HashMap[String, ProxyMember]()
    var slots   = 0
    val it      = candidates.entrySet().iterator()
    while it.hasNext do
      val e     = it.next()
      val list  = e.getValue
      val best  = list.find(c => list.forall(o => (o.owner eq c.owner) || c.owner.slot.entry.baseClasses.contains(o.owner.id.value))).getOrElse(list.head)
      val key   = e.getKey
      val write = !key.endsWith("()")
      val kind =
        if best.ref >= 0 then ProxyMember.Invoke
        else if write then ProxyMember.Set
        else ProxyMember.Get
      val id = best.owner.id.value + "/" + kind + "/" + best.ref
      var pm = members.get(id)
      if pm == null then
        pm = ProxyMember.of(slots, kind, best.owner, best.ref, registry)
        slots += 1
        members.put(id, pm)
      byKey.put(key, pm)

    // equals, hashCode and toString reach the handler like any other method (11.2); the policy decides.
    byKey.put("equals(Ljava/lang/Object;)", new ProxyMember(slots, ProxyMember.Equals, null, null, null, -1, ProxyMember.NoParameters, null, null, "equals"))
    byKey.put("hashCode()", new ProxyMember(slots + 1, ProxyMember.HashCode, null, null, null, -1, ProxyMember.NoParameters, null, null, "hashCode"))
    byKey.put("toString()", new ProxyMember(slots + 2, ProxyMember.ToString, null, null, null, -1, ProxyMember.NoParameters, null, null, "toString"))
    new MemberTable(byKey, slots + 3)

/** One member of a shape as the handler sees it: the descriptor, the generated dispatcher and index to call, the
  * parameters for `proceedWith`, and the conversions between the proxy's and the dispatcher's representation.
  */
private[proxy] final class ProxyMember(
    val slot: Int,
    val kind: Int,
    val owner: ClassDescriptorImpl[?],
    val member: Member,
    metadata: ClassMetadata[Any],
    index: Int,
    val parameters: Array[ParameterSpec],
    wrap: Array[ClassMetadata[Any]],
    unwrap: ClassMetadata[Any],
    val where: String
):
  def describe: String = where

  def checkTarget(target: AnyRef): Unit =
    if target == null then throw new ArgumentTypeException(where + ": the target source returned null")
    if !owner.runtimeClass.isInstance(target) then
      throw new ArgumentTypeException(
        where + ": the target source returned a " + target.getClass.getName + ", which is not a " + owner.fullName
      )

  /** Proxy representation to descriptor representation. Returns `args` itself unless a value-class parameter must be
    * boxed into its class (the JDK passes the erased underlying value).
    */
  def fromProxy(args: Array[AnyRef]): Array[AnyRef] =
    if wrap == null then args
    else
      val out = new Array[AnyRef](args.length)
      var i   = 0
      while i < args.length do
        val w = wrap(i)
        if w == null then out(i) = args(i)
        else
          // new Array[Any](1), not Array[Any](x): the latter passes ClassTag.Any (13.1 rule 3, found by proxyScan)
          val single = new Array[Any](1)
          single(0) = args(i)
          out(i) = w.construct(0, single).asInstanceOf[AnyRef]
        i += 1
      out

  /** Descriptor representation of the result to the proxy's: a value-class result is unboxed to its underlying value. */
  def toProxy(result: Any): Any = if unwrap == null then result else unwrap.get(0, result)

  /** Calls the application member through the generated dispatcher. */
  def call(target: AnyRef, args: Array[AnyRef]): Any = (kind: @switch) match
    case ProxyMember.Invoke => metadata.invoke(index, target, args.asInstanceOf[Array[Any]])
    case ProxyMember.Get    => metadata.get(index, target)
    case ProxyMember.Set    => metadata.set(index, target, args(0))
    case _                  => throw new IllegalStateException(where)

  /** Validates replaced arguments like any invocation (10.3). */
  def validate(arguments: Seq[Any]): Array[AnyRef] =
    Validation.arguments(where, parameters, arguments).asInstanceOf[Array[AnyRef]]

private[proxy] object ProxyMember:
  final val Invoke   = 0
  final val Get      = 1
  final val Set      = 2
  final val Equals   = 3
  final val HashCode = 4
  final val ToString = 5

  val NoParameters: Array[ParameterSpec] = new Array[ParameterSpec](0)

  private val AnyValSymbol = SymbolId("scala/AnyVal#")

  def of(slot: Int, kind: Int, owner: ClassDescriptorImpl[?], ref: Int, registry: Registry): ProxyMember =
    val state    = owner.state
    val metadata = state.metadata
    if kind == Invoke then
      val spec   = state.spec.methods(ref)
      val member = state.methods(ref)
      val wrap   = wrappers(spec.parameters, registry)
      val unwrap = spec.returnType.classSymbol.flatMap(registry.bySymbol).map(_.asInstanceOf[ClassDescriptorImpl[?]]).filter(isValueClass).map(_.state.metadata).orNull
      new ProxyMember(slot, kind, owner, member, metadata, spec.index, spec.parameters, wrap, unwrap, owner.fullName + "." + spec.name + signature(spec.parameters))
    else
      val p      = ~ref
      val spec   = state.spec.properties(p)
      val member = state.properties(p)
      val vc     = valueClass(spec.runtimeClass, registry)
      if kind == Get then
        new ProxyMember(slot, kind, owner, member, metadata, spec.getter, NoParameters, null, vc, owner.fullName + "." + spec.name)
      else
        if spec.setter < 0 then throw new MetadataAbiException(owner.fullName + "." + spec.name + " has a setter key but is read-only")
        val parameters = Array[ParameterSpec](new ParameterSpec("value", spec.tpe, spec.runtimeClass, new Array(0)))
        val wrap       = if vc == null then null else Array[ClassMetadata[Any]](vc)
        new ProxyMember(slot, kind, owner, member, metadata, spec.setter, parameters, wrap, null, owner.fullName + "." + spec.name + "_=")

  private def signature(ps: Array[ParameterSpec]): String =
    val b = new java.lang.StringBuilder("(")
    var i = 0
    while i < ps.length do
      if i > 0 then b.append(", ")
      b.append(ps(i).tpe.show)
      i += 1
    b.append(')').toString

  private def wrappers(ps: Array[ParameterSpec], registry: Registry): Array[ClassMetadata[Any]] =
    var out: Array[ClassMetadata[Any]] = null
    var i = 0
    while i < ps.length do
      val vc = valueClass(ps(i).runtimeClass, registry)
      if vc != null then
        if out == null then out = new Array[ClassMetadata[Any]](ps.length)
        out(i) = vc
      i += 1
    out

  /** The metadata of `cls` if it is a described value class, else `null`. */
  private def valueClass(cls: Class[?], registry: Registry): ClassMetadata[Any] =
    registry.forClass(cls) match
      case Some(d: ClassDescriptorImpl[?]) if isValueClass(d) => d.state.metadata
      case _                                                => null

  private def isValueClass(d: ClassDescriptorImpl[?]): Boolean =
    d.kind == ClassKind.Class && d.state.spec.parents.exists(_.classSymbol.contains(AnyValSymbol))
