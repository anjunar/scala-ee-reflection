package fx.names

import scala.annotation.targetName

/** Symbolic, encoded and renamed members. */
class Names:
  def +(other: Int): Int = other + 1
  def ++(xs: List[Int]): List[Int] = xs
  def unary_- : Names = this
  def `odd name`(x: Int): Int = x
  def `with-dash`(): String = "d"
  def ::(x: Int): List[Int] = List(x)
  def ==>(s: String): String = s
  @targetName("plusAll") def +++(xs: Int*): Int = xs.sum
  @targetName("concat") def <>(a: String, b: String): String = a + b
  @targetName("renamedDef") def original: Int = 1
  @targetName("renamedVar") var counter: Int = 0
  @targetName("renamedVal") val fixed: String = "f"
  def update(i: Int, v: String): Unit = ()
  def apply(i: Int): String = i.toString
  def `type`: String = "keyword"
  def été(x: Int): Int = x

/** Overloads, including ones that differ only after erasure of generics. */
class Overloads:
  def find(id: Int): String = "int"
  def find(id: Long): String = "long"
  def find(name: String): String = "string"
  def find(id: Long, active: Boolean): String = "long,bool"
  def find(ids: Array[Int]): String = "ints"
  def find[A](xs: List[A]): String = "list"
  def pick(x: Int): Int = x
  def pick(x: Integer): Int = 2
  def pick(x: Int, y: Int*): Int = 3
