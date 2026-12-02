package ann.base

import com.anjunar.scalaee.reflection.annotation.notInherited

/** Effective annotations (architecture document 8.7, ADR-025), fixture of docs/phase1/annotations-and-private-access.md:
  * annotation classes. `Marker` is repeatable; `Named` labels parameters; `Local` is declared-only.
  */
final class Marker(val value: String = "") extends scala.annotation.StaticAnnotation

final class Named(val value: String) extends scala.annotation.StaticAnnotation

/** Never inherited: its class carries `@notInherited`. */
@notInherited
final class Local(val value: String = "") extends scala.annotation.StaticAnnotation
