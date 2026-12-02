package com.anjunar.scalaee.reflection.annotation

/** Marks an annotation class as a request for a proxy shape (architecture document 11.4; phase 5). Read at build time
  * only.
  *
  * A class that carries, on itself or on one of its members, an annotation whose class carries `@proxied` gets its proxy
  * shape registered: the minimal set of proxyable traits and Java interfaces it implements, in canonical order. A trait
  * that carries one gets a shape of its own, for target-less proxies. The request follows meta-annotations: an
  * annotation class that carries a requesting annotation requests as well, transitively (a stereotype that carries
  * `@RequestScoped`, which carries `@NormalScope`, which carries `@proxied`; CDI requirement RR-2). Annotations
  * inherited from base classes and traits count, unless their class carries `@notInherited` (8.7).
  *
  * {{{
  * @proxied
  * final class Transactional extends scala.annotation.StaticAnnotation
  *
  * trait Orders:
  *   def place(o: Order): Unit
  *
  * @Transactional
  * final class OrderService extends Orders:   // registers the shape [Orders]
  *   def place(o: Order): Unit = ...
  * }}}
  *
  * A class without a proxyable trait that requests a proxy, a requested trait that is not proxyable, and a requesting
  * annotation on a method no proxied trait declares are build diagnostics (11.4, 11.5). Combinations known only at
  * application assembly are declared with the build setting `reflectionProxyShapes` (12.2).
  */
final class proxied extends scala.annotation.StaticAnnotation
