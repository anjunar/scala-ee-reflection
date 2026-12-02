package com.anjunar.scalaee.reflection.internal

import scala.scalanative.reflect.Reflect

import com.anjunar.scalaee.reflection.spi.{MetadataModule, ModuleList, ReflectionProvider}

/** How the runtime and the metadata modules are found on Scala Native (architecture document 9.3 step 1, 13.7; phase 3,
  * from the platforms spike, docs/platforms/spike.md section 4). Scala Native's `ServiceLoader` is resolved at link time, loads only providers listed in `nativeConfig` and reads one `META-INF/services` file per service for the whole class path, so one service file per module cannot work (docs/platforms/spike.md, 4.1).
  *
  * The runtime's provider and the program's generated [[ModuleList]] are looked up by their two fixed names through
  * `Reflect.lookupInstantiatableClass`, a table the linker builds from classes marked [[com.anjunar.scalaee.reflection.spi.ReflectivelyInstantiable]],
  * not class loading. The module classes are reached statically from the list, so the linker's reachability analysis
  * sees them. Without a list the registry is empty. The build generates the list for every linked program (the sbt
  * plugin's ReflectLink configurations).
  *
  * Internal: not part of the public API or of the generated-code SPI.
  */
private[reflection] object Discovery:

  /** The runtime's anchor provider on the JVM (13.2); no service files are read here, so it never appears. */
  final val ModuleAnchor = "com.anjunar.scalaee.reflection.runtime.NoMetadataModuleAnchor"

  final val RuntimeProviderClassName = "com.anjunar.scalaee.reflection.runtime.RuntimeProvider"

  def reflectionProviders(): Vector[ReflectionProvider] =
    Reflect.lookupInstantiatableClass(RuntimeProviderClassName) match
      case Some(c) => Vector(c.newInstance().asInstanceOf[ReflectionProvider])
      case None    => Vector.empty

  def metadataModules(): Vector[MetadataModule] =
    Reflect.lookupInstantiatableClass(ModuleList.ClassName) match
      case Some(c) => c.newInstance().asInstanceOf[ModuleList].modules.toVector
      case None    => Vector.empty
