package lib

final class Tag(val value: String) extends scala.annotation.StaticAnnotation

@Tag("v1")
trait Audited:
  @Tag("audit-v1") def audit(who: String): String = who
