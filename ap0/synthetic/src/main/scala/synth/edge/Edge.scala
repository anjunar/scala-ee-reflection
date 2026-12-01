package synth.edge

import synth.base.Tag

/** Hand-written edge cases for the generator (L4, negative and boundary cases), compiled with the synthetic module.
  * The expected diagnostics are listed in docs/ap0/report.md.
  */
trait Shape:
  def area: Double

object Limits:
  final val Max = 10
  def computed: Int = "abc".length

@Tag(name = "edge", weight = Limits.Max)
class Edge(val shapes: List[Shape]):
  inline def twice(x: Int): Int = x * 2
  def refined(x: Shape { def extra: Int }): Int = 0
  def bounded[A <: Comparable[A]](a: A, b: A): Int = a.compareTo(b)
  def curried(a: Int)(b: Int): Int = a + b
  def contextual(a: Int)(using scale: Int): Int = a * scale
  def varargs(xs: String*): Int = xs.size
  def lazily(x: => Int): Int = x
  def arrays(xs: Array[Int], ys: Array[String]): Int = xs.length + ys.length
  def union(x: Int | String): String = x.toString
  def generic[A](items: List[A]): Int = items.size
  @Tag(name = "computed", weight = Limits.computed) def annotatedWithComputation(): Unit = ()
  @java.lang.Deprecated def javaAnnotated(): Unit = ()
  def x: Int = 0
  def x_=(value: Int): Unit = ()
  class Inner

abstract class Template(val name: String):
  def render: String

class Box[T <: AnyRef](val value: T):
  def replace(other: T): Box[T] = new Box(other)

class Ranked[T <: Comparable[T]](val item: T):
  def better(other: T): Boolean = item.compareTo(other) > 0

case class Point(x: Int, y: Int)

enum Color:
  case Red, Green
