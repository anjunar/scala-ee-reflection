package com.anjunar.scalaee.reflection.annotation

/** Marks a framework annotation class (architecture document 8.2, 8.6, ADR-022; phase 2): a framework relies on the
  * values of its occurrences, so the generator enforces what the structural and the typed view need, and a violation
  * fails the build with a diagnostic and its position:
  *
  *  - the class extends `scala.annotation.StaticAnnotation` (R115);
  *  - every parameter of its primary constructor is a public `val` (R115);
  *  - every argument of every occurrence, in any module, is in the supported subset of 8.6 (R102 as an error).
  *
  * Read at build time only. Phase 3 also uses it for the root-driven scope `reflectionScope := Annotated` (9.1): every
  * class that carries an annotation whose class is marked `@reflect`, written on it or inherited (8.7), is a root, and
  * the classes of the module its signatures reach are described with it. On a class that is not an annotation class
  * (one that does not extend `scala.annotation.Annotation`) `@reflect` makes that class itself a root; the rules above
  * apply to annotation classes only.
  *
  * {{{
  * @reflect
  * final class Entity(val table: String = "") extends scala.annotation.StaticAnnotation
  * }}}
  */
final class reflect extends scala.annotation.StaticAnnotation
