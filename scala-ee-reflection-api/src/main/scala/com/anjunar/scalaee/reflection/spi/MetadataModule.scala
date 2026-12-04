package com.anjunar.scalaee.reflection.spi

import com.anjunar.scalaee.reflection.ClassRegistry

/** Version of the generated-code ABI (architecture document 5.4). Every [[MetadataModule]] reports the version it was
  * generated for; the runtime rejects versions outside the range it supports with a `MetadataAbiException`.
  *
  * ABI 1 was the AP0 layout: the specification of a class built by generated code. ABI 2 is the encoded layout of
  * ADR-024: specifications and the module index are text in string constants, read by [[com.anjunar.scalaee.reflection.internal.SpecCodec]]; generated code
  * contains only what executes. The format of that text is part of the ABI; its version is [[com.anjunar.scalaee.reflection.internal.SpecCodec.FormatVersion]].
  *
  * ABI 3 was the phase-1 SPI: private access through the class author's `PrivateAccess` (ADR-027,
  * [[ClassMetadata.accessorLayout]]), [[ByNameCall]] for by-name parameters, `update`, `…WithDefaults`, `newArray`,
  * `enumCase` and their `x` records of format 2; phase 5 added JDK proxies under it.
  *
  * ABI 4 is the ABI of this generator release (generated proxies, decision D5): proxies are classes the generator
  * writes in Scala source, the same on every platform. A module with proxies contributes [[ProxyModule]] through
  * [[MetadataModule.proxies]]; its proxy classes implement [[GeneratedProxy]], its intercepted subclasses
  * [[InterceptedProxy]], and they call [[ProxyHandle]]. The index records the members of each shape (`x s`, `x t`), the
  * intercepted classes (`x i`) and why a class has no class proxy (`x u`, `x v`).
  *
  * One version per generator release, not per module content (Q-23, decided 2026-12-02): every module this generator
  * emits declares ABI 4, whatever its classes use, and the runtime accepts exactly 4; a module of another version is
  * rejected at start-up with a message that names it and the supported range. Nothing had been published before 1.0, so
  * the ABI 3 modules of earlier builds are given up. (Phase 1 had briefly let a module declare the lowest version its
  * code needed, 2 to 4; docs/phase1/completion.md, section 13.)
  *
  * 1.0 keeps ABI 4 (decision of the 1.0 freeze, docs/phase6/freeze.md). From 1.0 on the ABI is constant within a major
  * release line: a 1.x runtime reads every module a 1.y generator wrote, additions to the format are `x` records that
  * older readers skip, and the API classes generated code calls (this package, `PrivateAccess`, the annotations) change
  * only compatibly, which MiMa checks against 1.0.0 (docs/guide/compatibility.md). A new ABI comes with a new major
  * release.
  *
  * The SPI is no API for applications: it is what generated code and the runtime use, and it is versioned with the ABI.
  */
object Abi:
  /** The ABI of this release. Generated code writes the literal value, not a reference to this constant. */
  final val Version = 4

  /** The release of the `scala-ee-reflection-api` on the class path, such as `1.0.0` (review finding F1 of
    * docs/phase6/freeze.md). A method, not a constant: a runtime or a framework compiled against another release reads
    * the value of the api it runs with. The runtime compares it with its own release when it assembles the registry
    * and fails with a `ReflectionException` that names both if they differ: api and runtime come from one release
    * (docs/guide/compatibility.md).
    */
  def release: String = com.anjunar.scalaee.reflection.internal.ReleaseInfo.Version

/** The metadata of one build module, found at run time through `java.util.ServiceLoader` (9.2, 9.3, ADR-005).
  *
  * ==What a build module contributes==
  *
  *  1. One module class `com.anjunar.scalaee.reflection.generated.<module id>.Module`: `final class Module extends MetadataModule`,
  *     public, with a public no-argument constructor (a class, never a Scala `object`: `ServiceLoader` instantiates
  *     it).
  *  1. One line naming that class in `META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule`.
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
  * final class Module extends _root_.com.anjunar.scalaee.reflection.spi.MetadataModule:
  *   override def id: _root_.java.lang.String = "com_anjunar_ap0_domain"
  *   override def abiVersion: _root_.scala.Int = 4
  *   override def index: _root_.scala.Array[_root_.java.lang.String] =
  *     _root_.scala.Array[_root_.java.lang.String]("anjunar-index 2\n...")
  *   override def load(slot: _root_.scala.Int): _root_.com.anjunar.scalaee.reflection.spi.ClassMetadata =
  *     (slot: @_root_.scala.annotation.switch) match
  *       case 0 => (new _root_.com.acme.domain.`Entity$$Reflection`(): _root_.scala.AnyRef).asInstanceOf[_root_.com.anjunar.scalaee.reflection.spi.ClassMetadata]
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

  /** The encoded module index ([[com.anjunar.scalaee.reflection.internal.SpecCodec.decodeIndex]]), in chunks that each stay within the class-file limit of a
    * string constant and end at a line boundary. Read once at registry assembly; must not load any metadata class or
    * application class.
    */
  def index: Array[String]

  /** Creates the metadata of the class in `slot`. Called at most once per slot by the runtime, but must be safe to
    * call repeatedly.
    */
  def load(slot: Int): ClassMetadata

  /** The module's proxy classes ([[ProxyModule]]; generated proxies), or `null` for a module without proxy shapes. An
    * addition with a default (ADR-028): a module that lists shapes in its index overrides it with
    * `(new Proxies(): AnyRef).asInstanceOf[ProxyModule]`, the detour through `AnyRef` for the reason given for [[load]].
    * Called by the runtime on the first proxy of one of the module's shapes, not at registry assembly.
    */
  def proxies: ProxyModule = null

  /** The module's type information ([[com.anjunar.scalaee.reflection.internal.SpecCodec.decodeTypes]]; phase 4, 6.5, 9.4), in chunks as [[index]]: the
    * skeletons of the ancestors of its classes that have no descriptor, and the opaque types, aliases and stable values
    * its classes declare or their signatures use. `null` for a module without any (or of an earlier generator). An
    * addition with a default (ADR-028). Read on the first query that needs type information (`typeInfo`, conformance
    * through the registry), not at registry assembly; must not load any metadata class or application class.
    */
  def types: Array[String] = null

  /** Default case of [[load]]. */
  protected final def noSuchSlot(slot: Int): Nothing =
    throw new IndexOutOfBoundsException(s"Metadata module '$id' has no slot $slot")

/** Binds the runtime to the API (ADR-020). `scala-ee-reflection-runtime` registers exactly one implementation in
  * `META-INF/services/com.anjunar.scalaee.reflection.spi.ReflectionProvider`; it must be a public class with a public no-argument
  * constructor. Platforms without `ServiceLoader` instantiate it by its fixed name `com.anjunar.scalaee.reflection.runtime.RuntimeProvider`
  * ([[ReflectivelyInstantiable]], docs/platforms/spike.md section 4).
  */
abstract class ReflectionProvider extends ReflectivelyInstantiable:
  /** The registry. Called once, during initialisation of `com.anjunar.scalaee.reflection.Reflection`'s holder. */
  def registry: ClassRegistry
