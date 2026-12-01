package ext.app

import java.util.ServiceLoader

import anjunar.reflection.spi.*

/** Benchmark helper of the AP0-R prototype (docs/ap0r/prototype.md): the `ClassMetadata` of a described class, found
  * through the SPI exactly as the runtime finds it (`MetadataModule` providers and `MetadataModuleSource` providers),
  * with its decoded specification, so that a benchmark can call the backend below the descriptor layer, without the
  * validation and message building of `reflection-runtime`.
  */
final class SpiAccess(val metadata: ClassMetadata[Any], val spec: ClassSpec):
  def constructor: Int            = spec.constructors.head.index
  def getter(name: String): Int   = spec.properties.find(_.name == name).get.getter
  def setter(name: String): Int   = spec.properties.find(_.name == name).get.setter
  def method(name: String): Int   = spec.methods.find(_.name == name).get.index

object SpiAccess:

  def of(binaryName: String): SpiAccess =
    val modules = scala.collection.mutable.ArrayBuffer.empty[MetadataModule]
    val direct  = ServiceLoader.load(classOf[MetadataModule]).iterator()
    while direct.hasNext do
      val m = direct.next()
      if m.id != "scala_ee_reflection_runtime_anchor" then modules += m
    val sources = ServiceLoader.load(classOf[MetadataModuleSource]).iterator()
    while sources.hasNext do modules ++= sources.next().modules
    val found = modules.iterator.flatMap { m =>
      val entries = SpecCodec.decodeIndex(m.index, m.id)
      val slot    = entries.indexWhere(_.binaryName == binaryName)
      if slot < 0 then None
      else
        val metadata = m.load(slot).asInstanceOf[ClassMetadata[Any]]
        Some(new SpiAccess(metadata, SpecCodec.decodeClass(metadata.encoded, new TypeFactory, metadata.classes.length, binaryName)))
    }
    if found.hasNext then found.next() else throw new NoSuchElementException(binaryName + " has no metadata")
