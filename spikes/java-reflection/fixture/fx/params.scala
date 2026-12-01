package fx.params

import scala.annotation.varargs

trait Show[A]:
  def show(a: A): String

object IntShow extends Show[Int]:
  def show(a: Int): String = "int:" + a

object Show:
  given intShow: Show[Int] = IntShow

class Params:
  def curried(a: Int)(b: String)(c: Boolean): String = "" + a + b + c
  def using1(x: Int)(using s: Show[Int]): String = s.show(x)
  def ctxBound[A: Show](a: A): String = summon[Show[A]].show(a)
  def implicit1(x: Int)(implicit s: Show[Int]): String = s.show(x)
  def anonUsing(x: Int)(using Show[Int]): String = summon[Show[Int]].show(x)
  def defaults(a: Int, b: String = "b", c: Int = 3): String = "" + a + b + c
  def dependent(a: Int)(b: Int = a + 1)(c: Int = a * b, d: String = "d"): String = "" + a + b + c + d
  def genericDefault[A](a: A, b: List[A] = Nil): Int = b.size
  def byName(x: => Int): Int = x + x
  def byNameGeneric[A](x: => A): A = x
  def repeated(xs: Int*): Int = xs.sum
  def repeatedRef(prefix: String, xs: String*): String = prefix + xs.mkString
  @varargs def javaVarargs(xs: String*): Int = xs.size
  @varargs def javaVarargsInt(first: Int, xs: Int*): Int = first + xs.sum
  def mixed(a: Int, b: => String, c: Int*): String = b * a
  def typeParamsOnly[A, B]: Int = 0
  def emptyLists()(): Int = 0

class CtorDefaults(val a: Int, val b: String = "x", val c: Int = 7):
  def this(s: String) = this(s.length, s)

class DependentCtor(val a: Int)(val b: Int = a * 10)

class GenericCtorDefault[T](val x: T, val xs: List[T] = Nil)

class UsingCtor(val n: Int)(using val show: Show[Int])
