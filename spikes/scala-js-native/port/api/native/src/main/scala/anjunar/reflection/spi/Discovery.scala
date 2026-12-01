package anjunar.reflection.spi

import scala.scalanative.reflect.Reflect
import scala.scalanative.reflect.annotation.EnableReflectiveInstantiation

/** Spike: the SPI classes the runtime instantiates by name. The annotation is inherited: every concrete subclass with
  * a public no-argument constructor is registered by the Scala Native linker for [[Reflect.lookupInstantiatableClass]].
  */
@EnableReflectiveInstantiation
trait ReflectivelyInstantiable

/** Spike (docs/platforms/spike.md, question 3): discovery on Scala Native, the same as on Scala.js. Scala Native 0.5
  * has a `ServiceLoader`, resolved at link time, but it loads only providers listed in `nativeConfig` and reads only
  * one `META-INF/services` file per service (the last one on the class path), so one service file per module cannot
  * work (evidence q2-q3-orig-scala-native-link.txt).
  */
object Discovery:

  final val RuntimeProviderClassName = "anjunar.reflection.runtime.RuntimeProvider"

  def platform: String = "native"

  def reflectionProviders(): Vector[ReflectionProvider] =
    Reflect.lookupInstantiatableClass(RuntimeProviderClassName) match
      case Some(c) => Vector(c.newInstance().asInstanceOf[ReflectionProvider])
      case None    => Vector.empty

  def metadataModules(): Vector[MetadataModule] =
    Reflect.lookupInstantiatableClass(ModuleList.ClassName) match
      case Some(c) => c.newInstance().asInstanceOf[ModuleList].modules.toVector
      case None    => Vector.empty
