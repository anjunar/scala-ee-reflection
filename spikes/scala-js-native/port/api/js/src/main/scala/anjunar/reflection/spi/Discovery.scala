package anjunar.reflection.spi

import scala.scalajs.reflect.Reflect
import scala.scalajs.reflect.annotation.EnableReflectiveInstantiation

/** Spike: the SPI classes the runtime instantiates by name. The annotation is inherited: every concrete subclass with
  * a public no-argument constructor is registered by the Scala.js linker for [[Reflect.lookupInstantiatableClass]].
  */
@EnableReflectiveInstantiation
trait ReflectivelyInstantiable

/** Spike (docs/platforms/spike.md, question 3): discovery on Scala.js. There is no `java.util.ServiceLoader`
  * (scalajs-javalib 1.22.0 has none). The runtime's provider and the program's generated [[ModuleList]] are looked
  * up by their fixed names; the module classes are reached statically from the list.
  */
object Discovery:

  final val RuntimeProviderClassName = "anjunar.reflection.runtime.RuntimeProvider"

  def platform: String = "js"

  def reflectionProviders(): Vector[ReflectionProvider] =
    Reflect.lookupInstantiatableClass(RuntimeProviderClassName) match
      case Some(c) => Vector(c.newInstance().asInstanceOf[ReflectionProvider])
      case None    => Vector.empty

  def metadataModules(): Vector[MetadataModule] =
    Reflect.lookupInstantiatableClass(ModuleList.ClassName) match
      case Some(c) => c.newInstance().asInstanceOf[ModuleList].modules.toVector
      case None    => Vector.empty
