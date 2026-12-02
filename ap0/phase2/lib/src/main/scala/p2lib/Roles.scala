package p2lib

/** Annotation classes of a library built without the reflection plugin (phase 2, 8.5): they have no descriptor, so a
  * module that uses them stores their meta-annotations once (the carrier of `x k`, the index's `x m`).
  */
final class LibRole(val tier: String = "core") extends scala.annotation.StaticAnnotation

@LibRole("library")
final class LibMarker(val v: String = "x") extends scala.annotation.StaticAnnotation
