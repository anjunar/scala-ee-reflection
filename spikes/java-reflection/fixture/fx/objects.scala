package fx.objects

object Registry:
  val name: String = "reg"
  var count: Int = 0
  def bump(): Int = { count += 1; count }
  lazy val heavy: String = "heavy"

class Companion(val x: Int):
  def plus(y: Int): Int = x + y

object Companion:
  def create(x: Int): Companion = new Companion(x)
  val default: Companion = new Companion(0)
  def apply(s: String): Companion = new Companion(s.length)
  def plus(a: Int, b: Int): Int = a + b

enum Color:
  case Red, Green, Blue
  def hex: String = "#" + ordinal

enum Shape(val sides: Int):
  case Circle(r: Double) extends Shape(0)
  case Rect(w: Double, h: Double) extends Shape(4)
  case Dot extends Shape(0)
  def describe: String = toString

enum Planet(val mass: Double) extends java.lang.Enum[Planet]:
  case Earth extends Planet(5.97)
  case Mars extends Planet(0.642)

case class Point(x: Int, y: Int = 0):
  def moved(dx: Int): Point = copy(x = x + dx)

case class Gen[T](value: T, more: List[T] = Nil)

case class Curried(a: Int)(val b: String)

case object Singleton:
  def ping: String = "pong"

trait Marker
object Marker:
  def mark: String = "m"
