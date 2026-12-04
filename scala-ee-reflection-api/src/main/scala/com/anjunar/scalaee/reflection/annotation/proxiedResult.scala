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
  * result type's shape where it is used on a member and the class's shape where it is used on a class.
  *
  * A class result type without proxyable trait gets its delegating class proxy (S5) where one is possible (phase 6a, CDI
  * requirement RR-3): the class's own module generates it when the class is its own, the requesting module when the
  * class is of another module whose manifest records its members (RR-29). A result type with neither is a build
  * diagnostic (R136): a warning, or an info with `optional = true` (phase 6a, Q-45; CDI requirement RR-21), where the
  * downstream framework judges, as for `@proxied(optional = true)`. A request is optional when every route from the
  * annotation to `@proxiedResult` says so.
  *
  * @param optional whether a result type without proxy is left to the downstream framework (an info) rather than reported
  *                 (a warning)
  */
final class proxiedResult(val optional: Boolean = false) extends scala.annotation.StaticAnnotation
