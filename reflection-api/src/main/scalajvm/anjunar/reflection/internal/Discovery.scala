package anjunar.reflection.internal

import java.util.ServiceLoader

import scala.collection.mutable.ArrayBuffer

import anjunar.reflection.spi.{MetadataModule, MetadataModuleSource, ReflectionProvider}

/** How the runtime and the metadata modules are found: the one place that knows the platform's mechanism (architecture
  * document 9.3 step 1, ADR-005; docs/platforms/spike.md, section 4; docs/phase1/spi-finalisation.md, milestone 1).
  * Nothing else in `reflection-api` and `reflection-runtime` calls `java.util.ServiceLoader`.
  *
  * One file per platform, chosen at compile time by source directory. This is the JVM's, also used by the native
  * image: `ServiceLoader` for the provider types, unchanged in behaviour from ABI 2 and the AP0-R prototype. Scala.js and
  * Scala Native would look up `anjunar.reflection.runtime.RuntimeProvider` and the program's generated
  * [[anjunar.reflection.spi.ModuleList]] by their fixed names instead (`Reflect.lookupInstantiatableClass`); the JVM does
  * not use the module list.
  *
  * Internal: not part of the public API or of the generated-code SPI.
  */
private[reflection] object Discovery:

  /** The runtime's anchor provider for `MetadataModule` (13.2, finding F10 of docs/ap0/report.md). Recognised by its
    * type and never instantiated.
    */
  final val ModuleAnchor = "anjunar.reflection.runtime.NoMetadataModuleAnchor"

  /** The runtime's anchor provider for `MetadataModuleSource` (AP0-R prototype), for the same reason. */
  final val SourceAnchor = "anjunar.reflection.runtime.NoMetadataModuleSourceAnchor"

  /** Every [[ReflectionProvider]] on the class path, instantiated in class-path order. The caller rejects none and more
    * than one. Instantiating the runtime's provider assembles the registry.
    */
  def reflectionProviders(): Vector[ReflectionProvider] =
    val found = ArrayBuffer.empty[ReflectionProvider]
    val it    = ServiceLoader.load(classOf[ReflectionProvider]).iterator()
    while it.hasNext do found += it.next()
    found.toVector

  /** Every metadata module, in discovery order (the caller sorts by id and checks ABI and duplicates): first the modules
    * registered as `MetadataModule` providers, one per generated module class, then the modules of every
    * `MetadataModuleSource` provider (the dynamic backend of the AP0-R prototype, which reads its modules from named
    * resources). Both anchors are skipped by type, without instantiating them. Loads no metadata class and no
    * application class.
    */
  def metadataModules(): Vector[MetadataModule] =
    val found     = ArrayBuffer.empty[MetadataModule]
    val providers = ServiceLoader.load(classOf[MetadataModule]).stream().iterator()
    while providers.hasNext do
      val provider = providers.next()
      if provider.`type`().getName != ModuleAnchor then found += provider.get()
    val sources = ServiceLoader.load(classOf[MetadataModuleSource]).stream().iterator()
    while sources.hasNext do
      val source = sources.next()
      if source.`type`().getName != SourceAnchor then
        val modules = source.get().modules
        var i       = 0
        while i < modules.length do
          found += modules(i)
          i += 1
    found.toVector
