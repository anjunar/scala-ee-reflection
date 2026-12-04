package com.anjunar.scalaee.reflection.annotation

/** Leaves a class out of the module's metadata whatever the scope (architecture document 9.1; phase 3): the class, trait,
  * object or enum it is written on is not described, and a reference to it from a described signature does not bring it
  * back. Its annotations and members still reach described subclasses as those of an ancestor without descriptor (8.7,
  * 7.4).
  *
  * On a member (phase 6) it leaves out the constructor, property or method it is written on: the generator describes
  * the class without it and reports it (R122, info). On a constructor parameter it leaves out the `val` or `var` of
  * that parameter (the constructor keeps the parameter); a left-out property takes its setter with it. It applies to
  * the definition it is written on: an overriding member without it is described, and a member of an ancestor without
  * descriptor that carries it is not flattened into described subclasses.
  *
  * Read by the generator from TASTy only; it has no run-time effect of its own.
  */
final class unreflected extends scala.annotation.StaticAnnotation
