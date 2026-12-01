package anjunar.reflection.annotation

/** The class author's opt-in to reflective access to the class's `private` and `protected` members (AP0-R prototype,
  * docs/ap0r/prototype.md; stands in for Q-10 of the architecture document).
  *
  * Read at build time only. It has an effect only when the module is built for the dynamic (Java-reflection) backend
  * with `reflectionDynamicExtensions := true`: then the class's private and protected constructors, properties and
  * methods are described and executable, through `setAccessible`. Final fields are never written: a private `val` is
  * read-only (JEP 500). The static backend never executes private or protected members (ADR-008) and ignores the
  * annotation.
  */
final class privateAccess extends scala.annotation.StaticAnnotation
