package com.anjunar.scalaee.reflection.runtime

import java.util.concurrent.ConcurrentHashMap

import scala.collection.mutable.ArrayBuffer

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.internal.Discovery
import com.anjunar.scalaee.reflection.spi.*
import com.anjunar.scalaee.reflection.internal.*

/** The runtime's [[ReflectionProvider]], registered in `META-INF/services/com.anjunar.scalaee.reflection.spi.ReflectionProvider`.
  * Public class with a public no-argument constructor, as `ServiceLoader` requires.
  */
final class RuntimeProvider extends ReflectionProvider:
  private val instance: Registry = RegistryAssembly.assemble()
  override def registry: ClassRegistry = instance

/** Anchor entry of the runtime's own `META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule` (finding F10 of
  * docs/ap0/report.md). It is never instantiated and never part of the registry: the JVM's discovery
  * (`com.anjunar.scalaee.reflection.internal.Discovery.ModuleAnchor`, which names this class) skips it by its provider type.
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
  def load(slot: Int): ClassMetadata = noSuchSlot(slot)

/** One described class: the module that contributes it and its slot there. */
private[runtime] final class Slot(val module: MetadataModule, val local: Int, val entry: IndexEntry)

/** Registry-wide interning type factory (6.7); [[SpecCodec]] creates every decoded type through it. */
private[runtime] final class InterningTypeFactory extends TypeFactory:

  private val table = new ConcurrentHashMap[Type, Type]()

  override def intern(t: Type): Type =
    val previous = table.putIfAbsent(t, t)
    if previous == null then t else previous

private[runtime] object RegistryAssembly:

  /** Range of generated-code ABI versions this runtime accepts (5.4): exactly the ABI of this generator release,
    * [[Abi.Version]] (Q-23; kept at 1.0: one ABI per major release line, docs/guide/compatibility.md). Modules of ABI 1
    * (AP0), ABI 2 (the earlier phase-1 builds) and ABI 3 (phase 5) are rejected.
    */
  final val MinAbi = Abi.Version
  final val MaxAbi = Abi.Version

  /** Registry assembly (9.3): find the modules, check their ABI, decode and merge their indexes. Loads no metadata
    * class and no application class.
    */
  def assemble(): Registry =
    // Review finding F1: first, before anything of the api's package `internal` is called, whose members only the api's
    // own release guarantees.
    checkRelease(Abi.release, RuntimeRelease.Version)
    // The platform's discovery (com.anjunar.scalaee.reflection.internal.Discovery): on the JVM and in the native image the
    // `ServiceLoader` providers of `MetadataModule`, the anchor skipped by type. The list goes through one ABI check,
    // ordering and duplicate check below.
    assemble(Discovery.metadataModules())

  /** Api and runtime come from one release (docs/guide/compatibility.md; review finding F1 of docs/phase6/freeze.md):
    * `api` is the release of the `scala-ee-reflection-api` on the class path ([[Abi.release]]), `runtime` this runtime's.
    * A build that resolves a newer api, because a framework requires it, and keeps an older runtime would otherwise fail
    * later and obscurely (`NoSuchMethodError` in the api's internal package).
    * @throws ReflectionException naming both releases if they differ
    */
  def checkRelease(api: String, runtime: String): Unit =
    if api != runtime then
      throw new ReflectionException(
        "scala-ee-reflection-api " + api + " and scala-ee-reflection-runtime " + runtime + " are on the class path; " +
          "api and runtime must come from one release (docs/guide/compatibility.md). A dependency probably requires api " + api +
          ": use scala-ee-reflection-runtime " + api + " (with the sbt plugin: reflectionVersion := \"" + api + "\")."
      )

  /** System property that makes adopted duplicates with different fingerprints an error (9.6): `true` for strict mode.
    * Read once, when the registry is assembled.
    */
  final val StrictProperty = "com.anjunar.scalaee.reflection.strict"

  /** Strict mode as assembly applies it. In the native-image builder, where the registry is assembled when it is
    * initialised at image build time (13.4), the property is the image build's, and a conflict is an error unless the
    * build sets it to `false`: what the program would set when it runs cannot be known, and the image must not carry a
    * conflict the run would have refused (review finding F9 of docs/phase6/freeze.md).
    */
  private def strictMode: Boolean =
    val value = System.getProperty(StrictProperty)
    if ImageBuild.inProgress then !"false".equalsIgnoreCase(value) else "true".equalsIgnoreCase(value)

  /** How the error of strict mode names its cause: the property, or the image build that applies it (F9). */
  private def strictCause: String =
    if ImageBuild.inProgress then
      s" The registry is assembled while the native image is built (--initialize-at-build-time, 13.4), where strict mode " +
        s"applies unless the image build sets -D$StrictProperty=false; the property has no effect when the image runs."
    else s" Strict mode ($StrictProperty=true) makes this an error."

  /** The kind of the warnings of 9.6, the prefix of their entries in [[ClassRegistry.warnings]]. */
  final val RegistryConflict = "RegistryConflict"

  private def warnOnStandardError(message: String): Unit = System.err.println("[scala-ee-reflection] warning " + RegistryConflict + ": " + message)

  /** Assembly from given modules; the ServiceLoader-free part, also used by tests. */
  def assemble(found: Vector[MetadataModule]): Registry = assemble(found, strictMode, warnOnStandardError)

  /** Assembly with an explicit strict mode and a sink for the warnings of 9.6. Every warning also goes to the
    * registry's [[ClassRegistry.warnings]], as `RegistryConflict: <message>` (Q-42).
    */
  def assemble(found: Vector[MetadataModule], strict: Boolean, warn: String => Unit): Registry =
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

    val slots        = ArrayBuffer.empty[Slot]
    val notInherited = scala.collection.mutable.HashSet.empty[String]
    val metaEntries  = ArrayBuffer.empty[(MetaAnnotationEntry, Slot)]
    val shapes       = ArrayBuffer.empty[(MetadataModule, Seq[ProxyShapeSpec], Seq[InterceptedSpec])]
    // Phase 6a (RR-24): the modules generated before the member-annotation records, whose specifications memberAnnotatedWith reads.
    val unindexed    = scala.collection.mutable.HashSet.empty[String]
    for m <- modules do
      val index   = SpecCodec.decodeModuleIndex(m.index, "module '" + m.id + "'")
      val entries = index.entries
      notInherited ++= index.notInherited
      if !index.membersIndexed then unindexed += m.id
      val first   = slots.size
      var s       = 0
      while s < entries.length do
        slots += new Slot(m, s, entries(s))
        s += 1
      // Phase 2: an annotation class without descriptor and the slot of this module that carries its meta-annotations.
      index.metaAnnotations.foreach(e => metaEntries += ((e, slots(first + e.carrier))))
      // Phase 5: the proxy shapes the module registers (11.4), and its intercepted classes (milestone 3).
      if index.proxyShapes.nonEmpty || index.intercepted.nonEmpty then shapes += ((m, index.proxyShapes, index.intercepted))
    // A stable sort: the descriptors of one class stay in module id order.
    val sorted   = slots.sortBy(_.entry.id).toVector
    val kept     = Vector.newBuilder[Slot]
    val warnings = Vector.newBuilder[String]
    var k        = 0
    while k < sorted.size do
      var end = k + 1
      while end < sorted.size && sorted(end).entry.id == sorted(k).entry.id do end += 1
      kept += (if end == k + 1 then sorted(k) else resolve(sorted.slice(k, end), strict, warn, warnings))
      k = end
    new Registry(modules, kept.result(), notInherited.toSet, metaEntries.toVector, shapes.toVector, unindexed.toSet, warnings.result())

  /** One class described by more than one module (9.6), its descriptors in module id order. The owning module's
    * descriptor wins over adopted ones; two owning modules are a conflict. Among adopted descriptors with the same
    * structural fingerprint the first module in id order wins; different fingerprints mean the modules adopted different
    * versions of the class: a warning, the first in id order winning, or in strict mode a `RegistryConflictException`.
    * A losing descriptor's slot is dropped; its module's other classes stay.
    */
  // `warnings` has the builder's own type, as `kept` above: the same calls, no new collection method (collectionUsageCheck).
  private def resolve(group: Vector[Slot], strict: Boolean, warn: String => Unit, warnings: scala.collection.mutable.ReusableBuilder[String, Vector[String]]): Slot =
    val id     = group.head.entry.id
    val owning = group.filter(!_.entry.adopted)
    if owning.size > 1 then
      throw new RegistryConflictException(s"$id is described by module '${owning(0).module.id}' and by module '${owning(1).module.id}'")
    else if owning.size == 1 then owning.head
    else
      val first = group.head
      if group.forall(_.entry.fingerprint == first.entry.fingerprint) then first
      else
        val modules = group.map(s => "'" + s.module.id + "' (fingerprint " + s.entry.fingerprint + ")").mkString(", ")
        val message = s"$id is adopted by modules $modules: they adopted different versions of the class (9.6)."
        if strict then throw new RegistryConflictException(message + strictCause)
        val full =
          message + s" The descriptor of module '${first.module.id}', the first in id order, is used; which of the generated " +
            s"classes of that name the class loader loads is not defined. Align the versions, or set -D$StrictProperty=true to fail."
        warnings += RegistryConflict + ": " + full
        warn(full)
        first
