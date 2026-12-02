package com.anjunar.scalaee.reflection.annotation

/** Marks a framework annotation class (architecture document 8.2, 8.6, ADR-022; phase 2): a framework relies on the
  * values of its occurrences, so the generator enforces what the structural and the typed view need, and a violation
  * fails the build with a diagnostic and its position:
  *
  *  - the class extends `scala.annotation.StaticAnnotation` (R115);
  *  - every parameter of its primary constructor is a public `val` (R115);
  *  - every argument of every occurrence, in any module, is in the supported subset of 8.6 (R102 as an error).
  *
  * Read at build time only. Phase 3 also uses it for the root-driven scope `reflectionScope := Annotated` (9.1).
  *
  * {{{
  * @reflect
  * final class Entity(val table: String = "") extends scala.annotation.StaticAnnotation
  * }}}
  */
final class reflect extends scala.annotation.StaticAnnotation
