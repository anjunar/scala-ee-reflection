package com.anjunar.scalaee.reflection.spi

/** The proxy creation call sites of one build module (architecture document 10.1, 11.1, 13.2; phase 5). JVM-only: this
  * class exists in `src/main/scalajvm` of `scala-ee-reflection-api` and nowhere else, so that Scala.js and Scala Native,
  * which have no `java.lang.reflect.Proxy`, never link it (docs/platforms/spike.md, section 7). [[MetadataModule]] stays
  * as it was (ADR-028: the SPI shape is frozen; this is an addition beside it).
  *
  * ==What a module contributes==
  *
  * A module whose encoded index lists proxy shapes ([[ProxyShapeSpec]], 11.4) gets, on the JVM, one more generated class
  * `com.anjunar.scalaee.reflection.generated.<module id>.Proxies extends ProxyModule`, public with a public no-argument
  * constructor, named on one line of `META-INF/services/com.anjunar.scalaee.reflection.spi.ProxyModule`. The runtime
  * finds it through `java.util.ServiceLoader` (the JVM's `Discovery`), on the first use of `registry.proxies`, and joins it
  * to the metadata module of the same [[id]]: shape `n` of that module's index is case `n` of [[newProxyInstance]].
  *
  * ==Shape of the generated class==
  *
  * {{{
  * final class Proxies extends _root_.com.anjunar.scalaee.reflection.spi.ProxyModule:
  *   override def id: _root_.java.lang.String = "com_acme_app"
  *   override def abiVersion: _root_.scala.Int = 3
  *   override def newProxyInstance(shape: _root_.scala.Int, h: _root_.java.lang.reflect.InvocationHandler): _root_.scala.AnyRef =
  *     (shape: @_root_.scala.annotation.switch) match
  *       case 0 => _root_.java.lang.reflect.Proxy.newProxyInstance(_root_.scala.Predef.classOf[_root_.com.acme.Auditable].getClassLoader,
  *         _root_.scala.Array[_root_.java.lang.Class[?]](_root_.scala.Predef.classOf[_root_.com.acme.Auditable], _root_.scala.Predef.classOf[_root_.com.acme.UserRepo]), h)
  *       case _ => noSuchShape(shape)
  * }}}
  *
  * Every interface array is an array literal of class constants, which lets the native-image builder register each
  * shape by itself (13.2); the generator also writes the module's shapes to `reachability-metadata.json`. Above 64
  * shapes the switch is split into ranges, each a private method with its own switch (10.7). These call sites are the
  * only place where proxies are created (13.1 rule 7).
  *
  * Its ABI is the module's (ADR-028): the runtime accepts exactly [[Abi.Version]].
  */
abstract class ProxyModule:

  /** The id of the [[MetadataModule]] whose index lists this module's shapes. */
  def id: String

  /** The ABI version the class was generated for, written as a literal; checked like the metadata module's. */
  def abiVersion: Int

  /** A new JDK proxy of shape `shape` (its position among the index's shapes) with handler `h`. */
  def newProxyInstance(shape: Int, h: java.lang.reflect.InvocationHandler): AnyRef

  /** Default case of [[newProxyInstance]]. */
  protected final def noSuchShape(shape: Int): Nothing =
    throw new IndexOutOfBoundsException("Proxy module '" + id + "' has no proxy shape " + shape)
