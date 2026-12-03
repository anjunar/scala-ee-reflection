package com.anjunar.scalaee.reflection.annotation

/** Marks an annotation class as a request for the proxy shape of a member's result type (phase-5 follow-up; CDI
  * requirement RR-3, decided on the phase-5 report, section 11, item 3). Read at build time only.
  *
  * A method, `val`, `var` or parameterless `def` that carries an annotation whose class carries `@proxiedResult`
  * (directly or through other annotation classes, as `@proxied`) registers the shape of its result type: the type itself
  * if it is a proxyable trait or Java interface, the minimal set of proxyable traits it implements if it is a class. The
  * producer methods of a dependency-injection container are the use:
  *
  * {{{
  * @proxied @proxiedResult
  * final class RequestScoped extends scala.annotation.StaticAnnotation
  *
  * object Producers:
  *   @RequestScoped def session: UserSession = ...   // registers [UserSession], not the shape of Producers
  * }}}
  *
  * On a member, `@proxiedResult` takes precedence over `@proxied`: an annotation class that carries both requests the
  * result type's shape where it is used on a member and the class's shape where it is used on a class. A result type
  * without a proxyable trait is a build diagnostic (R136).
  */
final class proxiedResult extends scala.annotation.StaticAnnotation
