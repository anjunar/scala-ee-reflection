package anjunar.reflection.spi

import anjunar.reflection.{ClassKind, ClassRegistry}

/** Version of the generated-code ABI (architecture document 5.4). Every [[MetadataModule]] reports the version it was
  * generated for; the runtime rejects versions outside the range it supports with a `MetadataAbiException`.
  */
object Abi:
  /** The ABI described by this package. Generated code writes the literal value, not a reference to this constant. */
  final val Version = 1

/** The metadata of one build module, found at run time through `java.util.ServiceLoader` (9.2, 9.3, ADR-005).
  *
  * ==What a build module contributes==
  *
  *  1. One module class `anjunar.reflection.generated.<module id>.Module`: `final class Module extends MetadataModule`,
  *     public, with a public no-argument constructor (a class, never a Scala `object`: `ServiceLoader` instantiates
  *     it).
  *  1. One line naming that class in `META-INF/services/anjunar.reflection.spi.MetadataModule`.
  *  1. For every described class `C` one metadata class `C$$Reflection` (see [[ClassMetadata]]) in the package of `C`.
  *
  * ==Module id==
  *
  * Matches `[a-z][a-z0-9_]*` and is the last segment of the module class's package. It is derived from the build
  * module's name (sbt `moduleName`) by lower-casing it and replacing every character outside `[a-z0-9]` with `_`:
  * `ap0-domain` gives `ap0_domain`. The registry orders modules by id.
  *
  * ==Slots==
  *
  * The [[index]] lists the described classes of the module, sorted by [[IndexEntry.id]] in `String` order. A class's
  * slot is its position in that array. [[load]] is a `switch` over the slot that instantiates the class's metadata
  * class with `new`; it is the only place where metadata classes are referenced, so a metadata class is loaded only
  * when its descriptor is first used, and the reference is visible to static analysis (9.5).
  */
abstract class MetadataModule:

  /** The module id, see above. */
  def id: String

  /** The ABI version the module was generated for, written as a literal. */
  def abiVersion: Int

  /** Index of the module. Read once at registry assembly; must not load any metadata class or application class. */
  def index: ModuleIndex

  /** Creates the metadata of the class in `slot`. Called at most once per slot by the runtime, but must be safe to
    * call repeatedly.
    */
  def load(slot: Int): ClassMetadata[?]

  /** Default case of [[load]]. */
  protected final def noSuchSlot(slot: Int): Nothing =
    throw new IndexOutOfBoundsException(s"Metadata module '$id' has no slot $slot")

/** The index of one module: one entry per described class, sorted by [[IndexEntry.id]]; position = slot.
  *
  * AP0 uses plain arrays. The string-encoded index of section 9.2 can be added later as a second constructor path
  * without changing [[MetadataModule]].
  */
final class ModuleIndex(val entries: Array[IndexEntry])

/** What the registry needs to know about a class without loading its metadata class.
  *
  * @param id          `SymbolId` of the class or object, for example `com/acme/domain/User#`
  * @param fullName    Scala full name, `com.acme.domain.User`; for an object the name without `$`
  * @param binaryName  JVM binary name as returned by `Class.getName`: `com.acme.domain.User`, `com.acme.app.Conformance$`
  * @param kind        kind of the declaration
  * @param annotations `SymbolId`s of the class-level annotations in declaration order, one per occurrence
  * @param baseClasses `SymbolId`s of all base classes in linearisation order, excluding the class itself and
  *                    including `java/lang/Object#`, `scala/Matchable#` and `scala/Any#` where the compiler reports them
  */
final class IndexEntry(
    val id: String,
    val fullName: String,
    val binaryName: String,
    val kind: ClassKind,
    val annotations: Array[String],
    val baseClasses: Array[String]
)

/** Binds the runtime to the API (ADR-020). `reflection-runtime` registers exactly one implementation in
  * `META-INF/services/anjunar.reflection.spi.ReflectionProvider`; it must be a public class with a public no-argument
  * constructor.
  */
abstract class ReflectionProvider:
  /** The registry. Called once, during initialisation of `anjunar.reflection.Reflection`'s holder. */
  def registry: ClassRegistry
