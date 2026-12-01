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
  def index: ModuleIndex                = new ModuleIndex(new Array[IndexEntry](0))
  def load(slot: Int): ClassMetadata[?] = noSuchSlot(slot)

/** One described class: the module that contributes it and its slot there. */
private[runtime] final class Slot(val module: MetadataModule, val local: Int, val entry: IndexEntry)

/** Registry-wide interning type factory (6.7). */
private[runtime] final class InterningTypeFactory extends TypeFactory:

  private val table = new ConcurrentHashMap[Type, Type]()

  def intern(t: Type): Type =
    val previous = table.putIfAbsent(t, t)
    if previous == null then t else previous

  def cls(id: String): Type                                 = intern(Type.Class(SymbolId(id)))
  def applied(constructor: Type, arguments: Type*): Type    = intern(Type.Applied(constructor, arguments))
  def param(owner: String, index: Int): Type                = intern(Type.Param(SymbolId(owner), index))
  def wildcard(lower: Type, upper: Type): Type              = intern(Type.Wildcard(lower, upper))
  def union(members: Type*): Type                           = intern(Type.union(members))
  def intersection(members: Type*): Type                    = intern(Type.intersection(members))
  def singleton(id: String): Type                           = intern(Type.Singleton(SymbolId(id)))
  def opaque(id: String, arguments: Type*): Type            = intern(Type.Opaque(SymbolId(id), arguments))
  def member(prefix: Type, name: String): Type              = intern(Type.Member(prefix, name))
  def byName(underlying: Type): Type                        = intern(Type.ByName(underlying))
  def repeated(element: Type): Type                         = intern(Type.Repeated(element))
  def unsupported(description: String): Type               = intern(Type.Unsupported(description))
  def constant(value: Boolean | Byte | Short | Char | Int | Long | Float | Double | String): Type =
    intern(Type.Constant(value))

private[runtime] object RegistryAssembly:

  /** Range of generated-code ABI versions this runtime accepts (5.4). */
  final val MinAbi = 1
  final val MaxAbi = 1

  /** Registry assembly (9.3): find the modules, check their ABI, merge their indexes. Loads no metadata class and no
    * application class.
    */
  def assemble(): Registry =
    val found     = ArrayBuffer.empty[MetadataModule]
    val providers = ServiceLoader.load(classOf[MetadataModule]).stream().iterator()
    while providers.hasNext do
      val provider = providers.next()
      // The runtime's own anchor entry (F10) is recognised by its type and never instantiated.
      if provider.`type`() != classOf[NoMetadataModuleAnchor] then found += provider.get()
    val modules = found.sortBy(_.id).toVector

    var i = 0
    while i < modules.size do
      val m = modules(i)
      if m.abiVersion < MinAbi || m.abiVersion > MaxAbi then
        throw new MetadataAbiException(
          s"Metadata module '${m.id}' (${m.getClass.getName}) was generated for ABI ${m.abiVersion}; this runtime supports $MinAbi to $MaxAbi"
        )
      if i > 0 && modules(i - 1).id == m.id then
        throw new RegistryConflictException(s"Two metadata modules with id '${m.id}' on the classpath")
      i += 1

    val slots = ArrayBuffer.empty[Slot]
    for m <- modules do
      val entries = m.index.entries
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
