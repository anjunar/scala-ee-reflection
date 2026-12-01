package fx.values

class Meters(val value: Double) extends AnyVal:
  def +(other: Meters): Meters = Meters(value + other.value)
  def scaled(k: Int): Meters = Meters(value * k)
  override def toString: String = "Meters(" + value + ")"

object Meters:
  def apply(v: Double): Meters = new Meters(v)

final case class Id(raw: Long) extends AnyVal

class Hidden private (val secret: Int) extends AnyVal
object Hidden:
  def of(i: Int): Hidden = new Hidden(i)

class Wrapped(private val inner: String) extends AnyVal:
  def length: Int = inner.length

class GenericVC[T](val t: T) extends AnyVal

class ArrayVC(val xs: Array[Int]) extends AnyVal:
  def size: Int = xs.length

object Units:
  class Celsius(val deg: Double) extends AnyVal
  opaque type Kelvin = Double
  object Kelvin:
    def apply(d: Double): Kelvin = d
    extension (k: Kelvin) def value: Double = k
  opaque type Name <: String = String
  object Name:
    def apply(s: String): Name = s
  opaque type Pos = Meters
  object Pos:
    def apply(m: Meters): Pos = m

class Measure(var length: Meters, val id: Id):
  var maybe: Option[Meters] = None
  val celsius: Units.Celsius = Units.Celsius(1.0)
  def double(m: Meters): Meters = Meters(m.value * 2)
  def ids(xs: List[Id]): Int = xs.size
  def option(m: Option[Meters]): Option[Meters] = m
  def arr(ms: Array[Meters]): Int = ms.length
  def arrResult: Array[Meters] = Array(length)
  def nestedVC(c: Units.Celsius): Units.Celsius = c
  def kelvin(k: Units.Kelvin): Units.Kelvin = k
  def name(n: Units.Name): Int = 0
  def pos(p: Units.Pos): Units.Pos = p
  def hidden(h: Hidden): Hidden = h
  def wrapped(w: Wrapped): Int = w.length
  def generic(g: GenericVC[String]): GenericVC[String] = g
  def genericInt(g: GenericVC[Int]): GenericVC[Int] = g
  def arrayVC(a: ArrayVC): ArrayVC = a
  def vcResult: Id = id
  def tupled(p: (Meters, Id)): Int = 0
  def func(f: Meters => Meters): Meters = f(length)

class Arrays:
  def prim(xs: Array[Int]): Array[Int] = xs
  def prim2(xs: Array[Array[Long]]): Int = xs.length
  def ref(xs: Array[String]): Array[String] = xs
  def nested(xs: Array[Array[String]]): Int = 0
  def generic[A](xs: Array[A]): Array[A] = xs
  def genericRef[A <: AnyRef](xs: Array[A]): Array[A] = xs
  def genericNested[A](xs: Array[Array[A]]): Int = 0
  def obj(xs: Array[Any]): Int = 0
  def anyRefArr(xs: Array[AnyRef]): Int = 0
  def unitArr(xs: Array[Unit]): Int = 0
  def bools(xs: Array[Boolean]): Array[Char] = Array('a')
  def nestedCls(xs: Array[fx.nesting.Outer.Inner]): Int = 0
  def arrOfList(xs: Array[List[Int]]): Int = 0
