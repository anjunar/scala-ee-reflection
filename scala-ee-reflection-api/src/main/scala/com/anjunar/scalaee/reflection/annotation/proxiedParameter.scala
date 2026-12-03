package com.anjunar.scalaee.reflection.annotation

/** Marks an annotation class as a request for the proxy shape of a parameter's type (phase-5 follow-up; CDI requirement
  * RR-22, decided on the phase-5 report, section 11, item 3). Read at build time only.
  *
  * A parameter of a constructor or method of a described class that carries an annotation whose class carries
  * `@proxiedParameter` (directly or through other annotation classes) registers the shape of the parameter's type: the
  * type itself if it is a proxyable trait or Java interface, the minimal set of proxyable traits it implements if it is a
  * class. The delegates of decorators are the use:
  *
  * {{{
  * @proxiedParameter
  * final class Delegate extends scala.annotation.StaticAnnotation
  *
  * final class AuditingRepository(@Delegate inner: Repository) extends Repository   // registers [Repository]
  * }}}
  *
  * A parameter type without a proxyable trait is a build diagnostic (R137): a warning, or an info with `optional = true`
  * (phase 6a, Q-45; CDI requirement RR-21), where the downstream framework judges. A request is optional when every route
  * from the annotation to `@proxiedParameter` says so. A class parameter type gets no delegating class proxy: a decorator's
  * delegate is typed by the decorated types, which a delegate proxy implements as traits.
  *
  * @param optional whether a parameter type without proxy shape is left to the downstream framework (an info) rather than
  *                 reported (a warning)
  */
final class proxiedParameter(val optional: Boolean = false) extends scala.annotation.StaticAnnotation
