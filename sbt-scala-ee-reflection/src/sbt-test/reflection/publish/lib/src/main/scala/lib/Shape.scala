package lib

@Shape.Kind("round")
class Circle(val radius: Double):
  def area: Double = 3.0 * radius * radius

object Shape:
  final class Kind(val name: String) extends scala.annotation.StaticAnnotation
