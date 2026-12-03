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
  *
  * `optional = true` (phase-5 follow-up, decided on the phase-5 report, section 11, item 4): a class without a proxyable
  * trait that requests a shape only through optional requests gets that diagnostic (R130) as an info, not a warning, and
  * no shape; the downstream framework judges, as CDI does for a normal-scoped bean that no injection point resolves to
  * (CDI requirement RR-21). A request is optional when every route from the annotation to `@proxied`, through
  * meta-annotations, says `optional = true`; an interceptor binding, which is never optional, keeps the warning.
  *
  * {{{
  * @proxied(optional = true)
  * final class NormalScope extends scala.annotation.StaticAnnotation
  * }}}
  *
  * @param optional whether a class without proxyable trait is left to the downstream framework (an info) rather than
  *                 reported (a warning)
  */
final class proxied(val optional: Boolean = false) extends scala.annotation.StaticAnnotation
