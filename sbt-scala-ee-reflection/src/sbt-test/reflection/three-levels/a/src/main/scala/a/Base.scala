package a

final class Tag(val value: String) extends scala.annotation.StaticAnnotation

@Tag("named")
trait Named:
  def name: String

abstract class Base(val id: Long) extends Named:
  def describe(prefix: String): String = prefix + " " + name + " #" + id
