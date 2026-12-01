package anjunar.reflection.runtime.proxy

import java.lang.reflect.{InvocationHandler, Proxy}

import scala.collection.mutable

import anjunar.reflection.*
import anjunar.reflection.intercept.*
import anjunar.reflection.runtime.{ClassDescriptorImpl, Registry}
import anjunar.reflection.spi.{ProxyClassMetadata, ProxyMetadataModule}

/** Entry point of the AP0-P proxy runtime. In the architecture this is `registry.proxies` (11.6); the published
  * `ClassRegistry` has no such member yet, so the spike exposes the factory here.
  */
object ProxyRuntime:

  /** The factory for `registry`: proxies are created only through the generated module call sites (10.1, 13.1 rule 7). */
  def factory(registry: ClassRegistry): ProxyFactoryImpl = new ProxyFactoryImpl(asRegistry(registry), ModuleCallSites)

  /** Test seam for check 9: the same factory with another creation path. Production code never calls it. */
  def factoryWith(registry: ClassRegistry, creation: ProxyCreation): ProxyFactoryImpl =
    new ProxyFactoryImpl(asRegistry(registry), creation)

  private def asRegistry(registry: ClassRegistry): Registry = registry match
    case r: Registry => r
    case other       => throw new ReflectionException("Not the Anjunar runtime registry: " + other.getClass.getName)

/** How the factory turns a registered shape and a handler into a proxy instance. */
abstract class ProxyCreation:
  def create(shape: RegisteredShape, handler: InvocationHandler): AnyRef

/** The production path: the module's generated `newProxyInstance` switch with constant interface arrays. */
object ModuleCallSites extends ProxyCreation:
  def create(shape: RegisteredShape, handler: InvocationHandler): AnyRef = shape.module.newProxyInstance(shape.local, handler)

/** Closed-world proxy factory (11.4, 11.6). Shapes are the ones the metadata modules register; any other shape is
  * rejected with [[UnregisteredProxyShapeException]] before the JDK is asked, on the JVM as in a native image.
  */
final class ProxyFactoryImpl private[proxy] (registry: Registry, creation: ProxyCreation) extends ProxyFactory:

  private val registeredShapes: Vector[RegisteredShape] =
    val modules = registry.classes.iterator
      .map(_.asInstanceOf[ClassDescriptorImpl[?]].slot.module)
      .toVector
      .distinct
      .sortBy(_.id)
    val out = Vector.newBuilder[RegisteredShape]
    var id  = 0
    for m <- modules do
      m match
        case pm: ProxyMetadataModule =>
          val specs = pm.proxyShapes
          var local = 0
          while local < specs.length do
            val ids        = specs(local).interfaces
            val interfaces = Vector.newBuilder[ClassDescriptor[?]]
            var i          = 0
            while i < ids.length do
              interfaces += registry
                .bySymbol(SymbolId(ids(i)))
                .getOrElse(throw new MetadataAbiException("Module '" + m.id + "', proxy shape " + local + ": " + ids(i) + " is not described"))
              i += 1
            val descriptors = interfaces.result()
            val names       = descriptors.map(_.binaryName)
            if names != names.sorted then
              throw new MetadataAbiException("Module '" + m.id + "', proxy shape " + local + " is not in canonical order: " + names.mkString(", "))
            out += new RegisteredShape(new ProxyShape(id, descriptors), pm, local, names.mkString(","), registry)
            id += 1
            local += 1
        case _ => ()
    out.result()

  private val byKey: Map[String, RegisteredShape] =
    registeredShapes.foldLeft(Map.empty[String, RegisteredShape])((m, s) => if m.contains(s.key) then m else m.updated(s.key, s))

  def shapes: Seq[ProxyShape] = registeredShapes.map(_.shape)

  /** The registered shape behind `shape`, or [[UnregisteredProxyShapeException]]. Canonical order is applied first, so
    * the order in which a caller lists the interfaces does not matter.
    */
  def registered(shape: ProxyShape): RegisteredShape =
    val names = shape.interfaces.map(_.binaryName).sorted
    byKey.get(names.mkString(",")) match
      case Some(r) => r
      case None =>
        throw new UnregisteredProxyShapeException(
          "No proxy shape [" + names.mkString(", ") + "] is registered (registered: " +
            registeredShapes.map(s => "[" + s.key.replace(",", ", ") + "]").mkString(", ") +
            "). A class requests its shape through an annotation meta-annotated with @proxied; combinations known only at assembly are declared with reflectionProxyShapes (11.4)."
        )

  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape] =
    val d   = cls.asInstanceOf[ClassDescriptorImpl[?]]
    val ids = mutable.ArrayBuffer.empty[String]
    if d.kind == ClassKind.Trait then ids += d.id.value
    ids ++= d.slot.entry.baseClasses
    val proxyable = ids.iterator
      .flatMap(id => registry.bySymbol(SymbolId(id)))
      .map(_.asInstanceOf[ClassDescriptorImpl[?]])
      .filter(t => t.kind == ClassKind.Trait && isProxyable(t))
      .toVector
      .distinct
    val minimal = proxyable.filterNot(t => proxyable.exists(o => (o ne t) && o.slot.entry.baseClasses.contains(t.id.value)))
    if minimal.isEmpty then None else byKey.get(minimal.map(_.binaryName).sorted.mkString(",")).map(_.shape)

  private def isProxyable(t: ClassDescriptorImpl[?]): Boolean = t.state.metadata.isInstanceOf[ProxyClassMetadata[?]]

  def newProxy(
      shape: ProxyShape,
      source: TargetSource[AnyRef],
      interceptors: Member => Seq[Interceptor],
      objectMethods: ObjectMethods = ObjectMethods.Identity
  ): AnyRef =
    if source == null then throw new IllegalArgumentException("source is null")
    val r = registered(shape)
    creation.create(r, new ProxyInvocationHandler(r, source, interceptors, null, objectMethods))

  def newTargetless(shape: ProxyShape, handler: ProxyHandler): AnyRef =
    if handler == null then throw new IllegalArgumentException("handler is null")
    val r = registered(shape)
    creation.create(r, new ProxyInvocationHandler(r, null, null, handler, ObjectMethods.Identity))

  def isProxy(value: Any): Boolean = value match
    case ref: AnyRef => Proxy.isProxyClass(ref.getClass) && Proxy.getInvocationHandler(ref).isInstanceOf[ProxyInvocationHandler]
    case _           => false
