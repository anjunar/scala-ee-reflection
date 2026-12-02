package com.anjunar.scalaee.reflection.spi

import scala.scalanative.reflect.annotation.EnableReflectiveInstantiation

/** Marker of the SPI classes that Scala Native instantiates by their fixed name: the runtime's [[ReflectionProvider]] and the
  * program's generated [[ModuleList]] (docs/platforms/spike.md, section 4; architecture document 9.3, 13.7). The
  * annotation is inherited: the linker registers every concrete subclass with a public no-argument constructor for
  * `Reflect.lookupInstantiatableClass`. One file per platform; the JVM's is a plain trait.
  */
@EnableReflectiveInstantiation
trait ReflectivelyInstantiable
