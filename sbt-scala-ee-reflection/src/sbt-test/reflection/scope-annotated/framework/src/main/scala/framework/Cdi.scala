package framework

import com.anjunar.scalaee.reflection.annotation.{proxied, proxiedResult, reflect}

// CDI RR-5: what a CDI-like framework marks once, for the discovery of the Annotated scope.

// A scope: an annotation class that carries it is a stereotype, and what that marks is a root (rule 1).
@reflect
final class Scoped extends scala.annotation.StaticAnnotation

// A framework trait marked @reflect: its subtypes in an application are roots (rule 2).
@reflect
trait Extension

// A qualifier marker without @reflect: the annotation classes it marks are described (rule 3), not what they mark.
final class Qualifier extends scala.annotation.StaticAnnotation

// A bean annotation that requests a proxy (rule 4), and a producer annotation that requests its result type's shape.
@reflect @proxied
final class Service extends scala.annotation.StaticAnnotation

@proxiedResult
final class Produces extends scala.annotation.StaticAnnotation

// A cycle of meta-annotations that does not reach @reflect.
@Loop2
final class Loop1 extends scala.annotation.StaticAnnotation

@Loop1
final class Loop2 extends scala.annotation.StaticAnnotation
