package anjunar.reflection.spi

import java.util.ServiceLoader

import scala.collection.mutable.ArrayBuffer

/** Spike: marker for the SPI classes the runtime instantiates by name on Scala.js and Scala Native. On the JVM it has
  * no meaning: `ServiceLoader` instantiates providers.
  */
trait ReflectivelyInstantiable

/** Spike (docs/platforms/spike.md, question 3): how the runtime and the metadata modules are found. One file per
  * platform; this is the JVM's (and the native image's), unchanged in behaviour from ABI 2: `ServiceLoader` for both
  * provider types (ADR-005), the runtime's anchor provider skipped by its type without being instantiated (13.2).
  */
object Discovery:

  final val AnchorClassName = "anjunar.reflection.runtime.NoMetadataModuleAnchor"

  def platform: String = "jvm"

  /** Every [[ReflectionProvider]] (the caller rejects zero and more than one). */
  def reflectionProviders(): Vector[ReflectionProvider] =
    val found = ArrayBuffer.empty[ReflectionProvider]
    val it    = ServiceLoader.load(classOf[ReflectionProvider]).iterator()
    while it.hasNext do found += it.next()
    found.toVector

  /** Every [[MetadataModule]] on the class path except the runtime's anchor. */
  def metadataModules(): Vector[MetadataModule] =
    val found     = ArrayBuffer.empty[MetadataModule]
    val providers = ServiceLoader.load(classOf[MetadataModule]).stream().iterator()
    while providers.hasNext do
      val provider = providers.next()
      if provider.`type`().getName != AnchorClassName then found += provider.get()
    found.toVector
