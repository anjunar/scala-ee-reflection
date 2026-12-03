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
  * A parameter type without a proxyable trait is a build diagnostic (R137).
  */
final class proxiedParameter extends scala.annotation.StaticAnnotation
