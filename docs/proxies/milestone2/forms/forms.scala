//> using scala 3.9.0
package forms

import scala.annotation.targetName

trait Counter:
  def count: Int
  def count_=(v: Int): Unit
  def label: String

trait Repo[T <: Comparable[T]]:
  def save(t: T): Unit
  def all[M <: T](limit: Int)(using ord: Ordering[M]): List[M]
  def log(xs: String*): Int
  def lazily(body: => T): T
  @targetName("plusPlus") def ++(other: Repo[T]): Repo[T]
  def get: T

trait Other:
  def get: AnyRef

abstract class Handle:
  def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any

final class `Proxy$0`(`$h`: Handle) extends Counter:
  override def count: Int = `$h`.invoke(this, 0, new Array[Any](0)).asInstanceOf[Int]
  override def `count_=`(p0: Int): Unit =
    val a = new Array[Any](1)
    a(0) = p0
    `$h`.invoke(this, 1, a)
    ()
  override def label: String = `$h`.invoke(this, 2, new Array[Any](0)).asInstanceOf[String]

final class `Proxy$1`[X0 <: Comparable[X0]](`$h`: Handle) extends Repo[X0], Other:
  override def save(p0: X0): Unit =
    val a = new Array[Any](1)
    a(0) = p0
    `$h`.invoke(this, 0, a)
    ()
  override def all[M0 <: X0](p0: Int)(using p1: Ordering[M0]): List[M0] =
    val a = new Array[Any](2)
    a(0) = p0
    a(1) = p1
    `$h`.invoke(this, 1, a).asInstanceOf[List[M0]]
  override def log(p0: String*): Int =
    val a = new Array[Any](1)
    a(0) = p0
    `$h`.invoke(this, 2, a).asInstanceOf[Int]
  override def lazily(p0: => X0): X0 =
    val a = new Array[Any](1)
    a(0) = new Function0[X0] { def apply(): X0 = p0 }
    `$h`.invoke(this, 3, a).asInstanceOf[X0]
  @targetName("plusPlus") override def ++(p0: Repo[X0]): Repo[X0] =
    val a = new Array[Any](1)
    a(0) = p0
    `$h`.invoke(this, 4, a).asInstanceOf[Repo[X0]]
  override def get: X0 = `$h`.invoke(this, 5, new Array[Any](0)).asInstanceOf[X0]
  override def equals(other: Any): Boolean = false
  override def hashCode(): Int = 1
  override def toString(): String = "p"

final class `Proxy$2`(`$h`: Handle) extends java.lang.Comparable[String], java.util.function.Supplier[String]:
  override def compareTo(p0: String): Int = `$h`.invoke(this, 0, Array[Any](p0)).asInstanceOf[Int]
  override def get(): String = `$h`.invoke(this, 1, new Array[Any](0)).asInstanceOf[String]

object Main:
  def newProxy(shape: Int, h: Handle): AnyRef = shape match
    case 0 => new `Proxy$0`(h)
    case 1 => new `Proxy$1`(h)
    case _ => new `Proxy$2`(h)
  def main(args: Array[String]): Unit =
    val h = new Handle:
      def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any =
        println("member " + member + " args " + args.map {
          case f: Function0[?] => "thunk " + f()
          case x => String.valueOf(x)
        }.mkString(","))
        member match
          case 0 => 7
          case 5 => "five"
          case _ => null
    val c = newProxy(0, h).asInstanceOf[Counter]
    c.count = 3
    println(c.count)
    val r = newProxy(1, h).asInstanceOf[Repo[String]]
    r.log("a", "b")
    r.lazily("lazy")
    r.save("s")
    r ++ r
    println(r.get)
    println(newProxy(1, h).asInstanceOf[Other].get)
