package com.anjunar.scalaee.reflection.annotation

/** Meta-annotation for annotation classes (architecture document 8.7, ADR-025): occurrences of an annotation whose
  * class carries `@notInherited` appear only in `declaredAnnotations` of the element they are written on; base classes
  * and overridden members never pass them on, and `registry.annotatedWith` matches only the classes that declare them.
  * The author of the annotation decides, not Reflection. Read at build time only.
  *
  * {{{
  * @notInherited
  * final class Audited(val by: String) extends scala.annotation.StaticAnnotation
  * }}}
  */
final class notInherited extends scala.annotation.StaticAnnotation
