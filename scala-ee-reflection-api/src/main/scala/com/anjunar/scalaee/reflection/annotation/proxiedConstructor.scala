package com.anjunar.scalaee.reflection.annotation

/** Chooses the constructor that the class proxies of a class call (phase 6a, CDI requirement RR-28). Read at build time
  * only.
  *
  * On a constructor, or on an annotation class whose annotation a constructor carries (directly or through other
  * annotation classes, as `@proxied`): the intercepted subclass (S4) calls that constructor with the arguments
  * `ProxyFactory.newIntercepted` gets, and the delegating class proxy (S5) calls it with placeholders. Without one, both
  * call the primary constructor. A dependency-injection container marks its constructor-injection annotation:
  *
  * {{{
  * @proxiedConstructor
  * final class Inject extends scala.annotation.StaticAnnotation
  *
  * @RequestScoped
  * class Checkout private (cart: Cart, clock: Clock):
  *   @Inject def this(cart: Cart) = this(cart, Clock.system)   // newIntercepted(d, Seq(cart), ...) calls this one
  * }}}
  *
  * The chosen constructor must be public, so that the descriptor lists it with its parameters: a protected constructor is
  * not described, and a framework could not learn what to pass. A class with two chosen constructors has no class
  * proxies (R138, R139, or R130). A delegating class proxy of another module's class (RR-3) follows that class's choice.
  */
final class proxiedConstructor extends scala.annotation.StaticAnnotation
