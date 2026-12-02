package com.anjunar.scalaee.reflection.annotation

/** Directive for a described class (architecture document 7.2, 10.1; docs/phase1/completion.md, milestone 1): its
  * generated metadata implements array creation, so that `ClassDescriptor.newArray` returns an `Array[C]`.
  *
  * Array creation costs native-image size for every class that has it (an override and the array class, about 0.7 KB per
  * class when any code calls `newArray`), so the generator emits it only where it is needed: for classes that occur as
  * the element type of an array in a described signature of their own module (a property, parameter or result type,
  * nested arrays included), and for classes that carry this directive. A class that is an array element only in another
  * module's signatures needs the directive in its own module. Read at build time only.
  *
  * {{{
  * @arrays
  * final case class Point(x: Int, y: Int)
  * }}}
  */
final class arrays extends scala.annotation.StaticAnnotation
