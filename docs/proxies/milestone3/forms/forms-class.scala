//> using scala 3.9.0

// Milestone 3, experiment 1: the source forms of generated class proxies (docs/proxies/generated-proxies.md, 11).
//  * S5: a delegating subclass built with placeholders `null.asInstanceOf[T]` for every constructor parameter: plain,
//    primitive, value class, opaque type, class type parameter, by-name, repeated (omitted), and `using` parameters.
//  * S4: an intercepted subclass with the real constructor arguments, the handle a body val, overrides that call
//    `super` while the handle is null, and a switch of terminal `super` calls from an `Array[Any]` in descriptor
//    representation (value class boxed, by-name as Function0, repeated as one Seq), method type parameters given as
//    their upper bounds.
//  * The creation of an S4 instance from an `Array[Any]` of constructor arguments.

package m3forms

import scala.annotation.switch

final class UserId(val value: Long) extends AnyVal

object Codes:
  opaque type Code = Int
  def apply(i: Int): Code            = i
  extension (c: Code) def raw: Int   = c
import Codes.*

object World:
  var effects = 0

class Inert[T](owner: String, id: UserId, code: Code, n: Int, t: T, by: => Int, xs: String*)(using ord: Ordering[T]):
  private val entries = new java.util.ArrayList[String]()
  def describe(): String = "Inert(" + owner + ", " + id.value + ", " + code.raw + ", " + n + ", " + t + ", " + xs.size + ")"
  def size(): Int        = entries.size

trait Handle:
  def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any

// ---- S5 -----------------------------------------------------------------------------------------------------------
final class InertProxy[X0](`$h`: Handle)
    extends Inert[X0](
      null.asInstanceOf[String], null.asInstanceOf[UserId], null.asInstanceOf[Code], null.asInstanceOf[Int], null.asInstanceOf[X0],
      null.asInstanceOf[Int]
    )(using null.asInstanceOf[Ordering[X0]]):
  override def describe(): String = `$h`.invoke(this, 0, new Array[Any](0)).asInstanceOf[String]
  override def size(): Int        = `$h`.invoke(this, 1, new Array[Any](0)).asInstanceOf[Int]

// ---- S4 -----------------------------------------------------------------------------------------------------------
class Svc(repo: String, by: => Int, xs: Int*):
  World.effects += 1
  val first: String = name() // a call from the constructor
  def name(): String                          = "svc " + repo
  def sum(ys: Int*): Int                      = ys.sum + xs.sum
  def later(x: => Int): Int                   = x + by
  def id(u: UserId): UserId                   = new UserId(u.value + 1)
  def gen[A](a: A): A                         = a
  def bounded[A <: CharSequence](a: A): Int   = a.length
  def label: String                           = "label " + name()
  def curried(a: Int)(using b: String): String = b * a

final class `Svc$Intercepted`(`$h0`: Handle, c0: String, c1: => Int, c2: Int*) extends Svc(c0, c1, c2*):
  private val `$h`: Handle = `$h0`
  override def name(): String =
    if `$h` eq null then super.name() else `$h`.invoke(this, 0, new Array[Any](0)).asInstanceOf[String]
  override def sum(p0: Int*): Int =
    if `$h` eq null then super.sum(p0*)
    else
      val a = new Array[Any](1)
      a(0) = p0
      `$h`.invoke(this, 1, a).asInstanceOf[Int]
  override def later(p0: => Int): Int =
    if `$h` eq null then super.later(p0)
    else
      val a = new Array[Any](1)
      a(0) = new Function0[Int] { def apply(): Int = p0 }
      `$h`.invoke(this, 2, a).asInstanceOf[Int]
  override def id(p0: UserId): UserId =
    if `$h` eq null then super.id(p0)
    else
      val a = new Array[Any](1)
      a(0) = p0
      `$h`.invoke(this, 3, a).asInstanceOf[UserId]
  override def gen[M0](p0: M0): M0 =
    if `$h` eq null then super.gen[M0](p0)
    else
      val a = new Array[Any](1)
      a(0) = p0
      `$h`.invoke(this, 4, a).asInstanceOf[M0]
  override def bounded[M0 <: CharSequence](p0: M0): Int =
    if `$h` eq null then super.bounded[M0](p0)
    else
      val a = new Array[Any](1)
      a(0) = p0
      `$h`.invoke(this, 5, a).asInstanceOf[Int]
  override def label: String =
    if `$h` eq null then super.label else `$h`.invoke(this, 6, new Array[Any](0)).asInstanceOf[String]
  override def curried(p0: Int)(using p1: String): String =
    if `$h` eq null then super.curried(p0)(using p1)
    else
      val a = new Array[Any](2)
      a(0) = p0
      a(1) = p1
      `$h`.invoke(this, 7, a).asInstanceOf[String]
  def `$reflectionSuper`(member: Int, a: Array[Any]): Any = (member: @switch) match
    case 0 => super.name()
    case 1 => super.sum(a(0).asInstanceOf[Seq[Int]]*)
    case 2 => super.later(a(0).asInstanceOf[Function0[Int]].apply())
    case 3 => super.id(a(0).asInstanceOf[UserId])
    case 4 => super.gen[Any](a(0).asInstanceOf[Any])
    case 5 => super.bounded[CharSequence](a(0).asInstanceOf[CharSequence])
    case 6 => super.label
    case 7 => super.curried(a(0).asInstanceOf[Int])(using a(1).asInstanceOf[String])
    case _ => throw new IndexOutOfBoundsException(member.toString)

object Create:
  def intercepted(h: Handle, a: Array[Any]): AnyRef =
    new `Svc$Intercepted`(h, a(0).asInstanceOf[String], a(1).asInstanceOf[Function0[Int]].apply(), a(2).asInstanceOf[Seq[Int]]*)

@main def run(): Unit =
  // S5: placeholders of every kind; construction has no effect, every call reaches the handle.
  val calls = new java.util.ArrayList[String]()
  val h5 = new Handle:
    def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any =
      calls.add("member " + member)
      if member == 0 then "delegated describe" else 42
  val p5 = new InertProxy[String](h5)
  println("S5 placeholders built: " + p5.isInstanceOf[Inert[?]] + " | " + p5.describe() + " | " + p5.size() + " | " + calls)

  // S4: the handle answers with the terminal super call, recording each member.
  val seen = new java.util.ArrayList[String]()
  lazy val h4: Handle = new Handle:
    def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any =
      seen.add("intercepted " + member)
      proxy.asInstanceOf[`Svc$Intercepted`].`$reflectionSuper`(member, args)
  var byCount = 0
  val s = Create.intercepted(h4, Array[Any]("repo", new Function0[Int] { def apply(): Int = { byCount += 1; 10 } }, Seq(1, 2))).asInstanceOf[Svc]
  println("S4 constructed: effects " + World.effects + ", first = " + s.first + " (constructor call not intercepted: " + seen.isEmpty + ")")
  println("S4 name: " + s.name())
  println("S4 sum: " + s.sum(3, 4))
  println("S4 later: " + s.later(5) + " (by-name constructor argument read " + byCount + " time(s))")
  println("S4 id: " + s.id(new UserId(41)).value)
  println("S4 gen: " + s.gen[String]("g") + " " + s.gen(7))
  println("S4 bounded: " + s.bounded(new java.lang.StringBuilder("abc")))
  println("S4 label (self-invocation of name inside): " + s.label)
  println("S4 curried: " + s.curried(2)(using "ab"))
  println("S4 seen: " + seen)
