package com.anjunar.scalaee.reflection.spi

/** Marker of the SPI classes that a platform without `java.util.ServiceLoader` instantiates by their fixed name: the
  * runtime's [[ReflectionProvider]] and the program's generated [[ModuleList]] (docs/platforms/spike.md, section 4).
  *
  * One file per platform. This is the JVM's (also used by the native image): a plain trait without meaning, because
  * `ServiceLoader` instantiates providers here. On Scala.js and Scala Native the same trait carries
  * `@EnableReflectiveInstantiation`, which every concrete subclass inherits, so that `Reflect.lookupInstantiatableClass`
  * finds it; the spike's port (`spikes/scala-js-native/port/api/{js,native}`) shows those variants.
  */
trait ReflectivelyInstantiable
