package com.anjunar.scalaee.reflection.internal

import java.util.ServiceLoader

import scala.collection.mutable.ArrayBuffer

import com.anjunar.scalaee.reflection.spi.{MetadataModule, ReflectionProvider}

/** How the runtime and the metadata modules are found: the one place that knows the platform's mechanism (architecture
  * document 9.3 step 1, ADR-005; docs/platforms/spike.md, section 4; docs/phase1/spi-finalisation.md, milestone 1).
  * Nothing else in `scala-ee-reflection-api` and `scala-ee-reflection-runtime` calls `java.util.ServiceLoader`.
  *
  * One file per platform, chosen at compile time by source directory. This is the JVM's, also used by the native
  * image: `ServiceLoader` for the two provider types, unchanged in behaviour from ABI 2. Scala.js and Scala Native would
  * look up `com.anjunar.scalaee.reflection.runtime.RuntimeProvider` and the program's generated
  * [[com.anjunar.scalaee.reflection.spi.ModuleList]] by their fixed names instead (`Reflect.lookupInstantiatableClass`); the JVM does
  * not use the module list.
  *
  * Internal: not part of the public API or of the generated-code SPI.
  */
private[reflection] object Discovery:

  /** The runtime's anchor provider for `MetadataModule` (13.2, finding F10 of docs/ap0/report.md). Recognised by its
    * type and never instantiated.
    */
  final val ModuleAnchor = "com.anjunar.scalaee.reflection.runtime.NoMetadataModuleAnchor"

  /** Every [[ReflectionProvider]] on the class path, instantiated in class-path order. The caller rejects none and more
    * than one. Instantiating the runtime's provider assembles the registry.
    */
  def reflectionProviders(): Vector[ReflectionProvider] =
    val found = ArrayBuffer.empty[ReflectionProvider]
    val it    = ServiceLoader.load(classOf[ReflectionProvider]).iterator()
    while it.hasNext do found += it.next()
    found.toVector

  /** Every metadata module registered as a `MetadataModule` provider, one per generated module class, in discovery
    * order (the caller sorts by id and checks ABI and duplicates). The anchor is skipped by type, without instantiating
    * it. Loads no metadata class and no application class.
    */
  def metadataModules(): Vector[MetadataModule] =
    val found     = ArrayBuffer.empty[MetadataModule]
    val providers = ServiceLoader.load(classOf[MetadataModule]).stream().iterator()
    while providers.hasNext do
      val provider = providers.next()
      if provider.`type`().getName != ModuleAnchor then found += provider.get()
    found.toVector

  /** The runtime's anchor provider for [[com.anjunar.scalaee.reflection.spi.ProxyModule]] (phase 5): never instantiated,
    * for the reason of [[ModuleAnchor]].
    */
  final val ProxyAnchor = "com.anjunar.scalaee.reflection.runtime.proxy.NoProxyModuleAnchor"

  /** Every module's proxy creation call sites (10.1; phase 5), JVM and native image only: the `ServiceLoader`
    * providers of `ProxyModule`, the anchor skipped by type, in discovery order. Called on the first use of
    * `registry.proxies`, not at registry assembly. Scala.js and Scala Native have no such method: they have no proxies.
    */
  def proxyModules(): Vector[com.anjunar.scalaee.reflection.spi.ProxyModule] =
    val found     = ArrayBuffer.empty[com.anjunar.scalaee.reflection.spi.ProxyModule]
    val providers = ServiceLoader.load(classOf[com.anjunar.scalaee.reflection.spi.ProxyModule]).stream().iterator()
    while providers.hasNext do
      val provider = providers.next()
      if provider.`type`().getName != ProxyAnchor then found += provider.get()
    found.toVector
