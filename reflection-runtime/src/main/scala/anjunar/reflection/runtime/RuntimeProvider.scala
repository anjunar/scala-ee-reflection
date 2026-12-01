package anjunar.reflection.runtime

import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap

import scala.collection.mutable.ArrayBuffer

import anjunar.reflection.*
import anjunar.reflection.spi.*

/** The runtime's [[ReflectionProvider]], registered in `META-INF/services/anjunar.reflection.spi.ReflectionProvider`.
  * Public class with a public no-argument constructor, as `ServiceLoader` requires.
  */
final class RuntimeProvider extends ReflectionProvider:
  private val instance: Registry = RegistryAssembly.assemble()
  override def registry: ClassRegistry = instance

/** Anchor entry of the runtime's own `META-INF/services/anjunar.reflection.spi.MetadataModule` (finding F10 of
  * docs/ap0/report.md). It is never instantiated and never part of the registry: [[RegistryAssembly]] skips it by its
  * provider type.
  *
  * Why it exists: under `--exact-reachability-metadata` the native-image builder registers a `META-INF/services` file
  * only if it names a provider. Without any module with generated metadata on the classpath, `ServiceLoader` would then
  * fail with `MissingResourceRegistrationError` in a native image while the JVM gets an empty registry. A file with
  * only comments is not enough (tried). This anchor keeps the resource registered, without any metadata file.
  */
final class NoMetadataModuleAnchor extends MetadataModule:
  def id: String                        = "scala_ee_reflection_runtime_anchor"
  def abiVersion: Int                   = Abi.Version
  def index: Array[String]              = Array[String](SpecCodec.IndexHeader + "\n")
  def load(slot: Int): ClassMetadata[?] = noSuchSlot(slot)

/** Anchor entry of the runtime's own `META-INF/services/anjunar.reflection.spi.MetadataModuleSource` (AP0-R
  * prototype), for the same reason as [[NoMetadataModuleAnchor]]: without any registered service file for this service,
  * `ServiceLoader` fails in a native image built with `--exact-reachability-metadata`. Never instantiated.
  */
final class NoMetadataModuleSourceAnchor extends MetadataModuleSource:
  def modules: Array[MetadataModule] = new Array[MetadataModule](0)

/** One described class: the module that contributes it and its slot there. */
private[runtime] final class Slot(val module: MetadataModule, val local: Int, val entry: IndexEntry)

/** Registry-wide interning type factory (6.7); [[SpecCodec]] creates every decoded type through it. */
private[runtime] final class InterningTypeFactory extends TypeFactory:

  private val table = new ConcurrentHashMap[Type, Type]()

  override def intern(t: Type): Type =
    val previous = table.putIfAbsent(t, t)
    if previous == null then t else previous

private[runtime] object RegistryAssembly:

  /** Range of generated-code ABI versions this runtime accepts (5.4). ABI 1, the AP0 layout, is not supported. */
  final val MinAbi = 2
  final val MaxAbi = 2

  /** Registry assembly (9.3): find the modules, check their ABI, decode and merge their indexes. Loads no metadata
    * class and no application class.
    */
  def assemble(): Registry =
    val found     = ArrayBuffer.empty[MetadataModule]
    val providers = ServiceLoader.load(classOf[MetadataModule]).stream().iterator()
    while providers.hasNext do
      val provider = providers.next()
      // The runtime's own anchor entry (F10) is recognised by its type and never instantiated.
      if provider.`type`() != classOf[NoMetadataModuleAnchor] then found += provider.get()
    // Module sources (AP0-R prototype): the dynamic backend contributes its modules through one source. Same anchor
    // rule as above; the merged list goes through the same ABI check, ordering and duplicate check.
    val sources = ServiceLoader.load(classOf[MetadataModuleSource]).stream().iterator()
    while sources.hasNext do
      val source = sources.next()
      if source.`type`() != classOf[NoMetadataModuleSourceAnchor] then
        val modules = source.get().modules
        var i       = 0
        while i < modules.length do
          found += modules(i)
          i += 1
    assemble(found.toVector)

  /** Assembly from given modules; the ServiceLoader-free part, also used by tests. */
  def assemble(found: Vector[MetadataModule]): Registry =
    val modules = found.sortBy(_.id)

    // The ABI version is the first and only thing read from a module before it is accepted: the members of a module
    // generated for another ABI may have other signatures or another format.
    var i = 0
    while i < modules.size do
      val m = modules(i)
      if m.abiVersion < MinAbi || m.abiVersion > MaxAbi then
        throw new MetadataAbiException(
          s"Metadata module '${m.id}' (${m.getClass.getName}) was generated for ABI ${m.abiVersion}; this runtime supports ABI $MinAbi to $MaxAbi. " +
            "Rebuild the module with a generator that matches this runtime."
        )
      if i > 0 && modules(i - 1).id == m.id then
        throw new RegistryConflictException(s"Two metadata modules with id '${m.id}' on the classpath")
      i += 1

    val slots = ArrayBuffer.empty[Slot]
    for m <- modules do
      val entries = SpecCodec.decodeIndex(m.index, "module '" + m.id + "'")
      var s       = 0
      while s < entries.length do
        slots += new Slot(m, s, entries(s))
        s += 1
    val sorted = slots.sortBy(_.entry.id).toVector
    var k      = 1
    while k < sorted.size do
      if sorted(k).entry.id == sorted(k - 1).entry.id then
        throw new RegistryConflictException(
          s"${sorted(k).entry.id} is described by module '${sorted(k - 1).module.id}' and by module '${sorted(k).module.id}'"
        )
      k += 1
    new Registry(modules, sorted)
