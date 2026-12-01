package anjunar.reflection.spi

import anjunar.reflection.ClassRegistry

/** Version of the generated-code ABI (architecture document 5.4). Every [[MetadataModule]] reports the version it was
  * generated for; the runtime rejects versions outside the range it supports with a `MetadataAbiException`.
  *
  * ABI 1 was the AP0 layout: the specification of a class built by generated code. ABI 2 is the encoded layout of
  * ADR-024: specifications and the module index are text in string constants, read by [[SpecCodec]]; generated code
  * contains only what executes. The format of that text is part of the ABI; its version is [[SpecCodec.FormatVersion]].
  */
object Abi:
  /** The ABI described by this package. Generated code writes the literal value, not a reference to this constant. */
  final val Version = 2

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
  * `<organization>_<module name>` (9.2), lower-cased, every character outside `[a-z0-9_]` replaced by `_`; the test
  * configuration appends `_test`: organisation `com.anjunar` and module `ap0-domain` give `com_anjunar_ap0_domain`.
  * It matches `[a-z][a-z0-9_]*` and is the last segment of the module class's package, so it must be unique on a
  * class path. The registry orders modules by id.
  *
  * ==Shape of a generated module class==
  *
  * {{{
  * final class Module extends _root_.anjunar.reflection.spi.MetadataModule:
  *   override def id: _root_.java.lang.String = "com_anjunar_ap0_domain"
  *   override def abiVersion: _root_.scala.Int = 2
  *   override def index: _root_.scala.Array[_root_.java.lang.String] =
  *     _root_.scala.Array[_root_.java.lang.String]("anjunar-index 2\n...")
  *   override def load(slot: _root_.scala.Int): _root_.anjunar.reflection.spi.ClassMetadata[?] =
  *     (slot: @_root_.scala.annotation.switch) match
  *       case 0 => (new _root_.com.acme.domain.`Entity$$Reflection`(): _root_.scala.AnyRef).asInstanceOf[_root_.anjunar.reflection.spi.ClassMetadata[?]]
  *       ...
  *       case _ => noSuchSlot(slot)
  * }}}
  *
  * The detour through `AnyRef` is deliberate: returned directly, every `new X$$Reflection()` would make the JVM's
  * bytecode verifier load `X$$Reflection` when it verifies `load` (to check it against the return type), so registry
  * assembly would load every metadata class of the module.
  *
  * ==Slots==
  *
  * The [[index]] lists the described classes of the module, sorted by `SymbolId` in `String` order. A class's slot is
  * its position in the index. [[load]] is a `switch` over the slot that instantiates the class's metadata class with
  * `new`; it is the only place where metadata classes are referenced, so a metadata class is loaded only when its
  * descriptor is first used, and the reference is visible to static analysis (9.5). Above a threshold the switch is
  * split into ranges handled by private helper methods, so that no method exceeds the JVM's 64 KB limit (10.7).
  */
abstract class MetadataModule:

  /** The module id, see above. */
  def id: String

  /** The ABI version the module was generated for, written as a literal. The runtime reads it before anything else
    * and rejects the module if it is outside the supported range; no other member is called then.
    */
  def abiVersion: Int

  /** The encoded module index ([[SpecCodec.decodeIndex]]), in chunks that each stay within the class-file limit of a
    * string constant and end at a line boundary. Read once at registry assembly; must not load any metadata class or
    * application class.
    */
  def index: Array[String]

  /** Creates the metadata of the class in `slot`. Called at most once per slot by the runtime, but must be safe to
    * call repeatedly.
    */
  def load(slot: Int): ClassMetadata[?]

  /** The execution backend that serves this module: `static` for generated module classes (the default, never
    * overridden by generated code), `dynamic` for the modules of the Java-reflection backend of the AP0-R prototype
    * (docs/ap0r/prototype.md). Reported by `ModuleInfo.backend`. Additive: ABI 2 code generated before it existed
    * inherits the default.
    */
  def backend: String = "static"

  /** Default case of [[load]]. */
  protected final def noSuchSlot(slot: Int): Nothing =
    throw new IndexOutOfBoundsException(s"Metadata module '$id' has no slot $slot")

/** A provider of metadata modules that are not classes of their own (AP0-R prototype, docs/ap0r/prototype.md): the
  * dynamic backend reads its modules from named resources and returns one [[MetadataModule]] per module.
  *
  * Found through `java.util.ServiceLoader` like [[MetadataModule]] (ADR-005), in
  * `META-INF/services/anjunar.reflection.spi.MetadataModuleSource`. The registry adds the modules of every source to
  * those found directly, then sorts all of them by id and refuses duplicate ids, whatever their origin. As for
  * `MetadataModule`, `reflection-runtime` names an anchor provider for this service, so that a native image without
  * any source starts (13.2); the registry skips it by its type.
  *
  * Additive to ABI 2: a runtime that does not know this type ignores the service file.
  */
abstract class MetadataModuleSource:

  /** The modules of this source, in any order. Called once, at registry assembly; must not load any metadata or
    * application class.
    */
  def modules: Array[MetadataModule]

/** Binds the runtime to the API (ADR-020). `reflection-runtime` registers exactly one implementation in
  * `META-INF/services/anjunar.reflection.spi.ReflectionProvider`; it must be a public class with a public no-argument
  * constructor. Platforms without `ServiceLoader` instantiate it by its fixed name `anjunar.reflection.runtime.RuntimeProvider`
  * ([[ReflectivelyInstantiable]], docs/platforms/spike.md section 4).
  */
abstract class ReflectionProvider extends ReflectivelyInstantiable:
  /** The registry. Called once, during initialisation of `anjunar.reflection.Reflection`'s holder. */
  def registry: ClassRegistry
