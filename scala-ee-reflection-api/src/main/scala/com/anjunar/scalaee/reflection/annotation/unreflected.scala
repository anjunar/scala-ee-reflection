package com.anjunar.scalaee.reflection.annotation

/** Leaves a class out of the module's metadata whatever the scope (architecture document 9.1; phase 3): the class, trait,
  * object or enum it is written on is not described, and a reference to it from a described signature does not bring it
  * back. Its annotations and members still reach described subclasses as those of an ancestor without descriptor (8.7,
  * 7.4). On members it has no effect yet.
  *
  * Read by the generator from TASTy only; it has no run-time effect of its own.
  */
final class unreflected extends scala.annotation.StaticAnnotation
