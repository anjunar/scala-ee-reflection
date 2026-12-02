package com.anjunar.scalaee.reflection.annotation

/** A discovery root for `reflectionScope := Annotated` (architecture document 9.1, 5.5; phase 3).
  *
  * On a class, trait, object or enum: the class is described. On an annotation class: every class that carries that
  * annotation, written on it or inherited from a base class or trait (8.7), is described; downstream frameworks mark
  * their own annotations once (`@reflect final class Entity(...) extends StaticAnnotation`). With either, the classes of
  * the module that the described classes' public property, method and constructor signatures reach are described too,
  * transitively. With the default scope `All` the annotation changes nothing.
  *
  * Read by the generator from TASTy only; it has no run-time effect of its own.
  */
final class reflect extends scala.annotation.StaticAnnotation
