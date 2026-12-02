package lib

trait Shape:
  def area: Double

final class Circle(val radius: Double) extends Shape:
  def area: Double = 3.0 * radius * radius
  def scaled(factor: Double): Circle = new Circle(radius * factor)
