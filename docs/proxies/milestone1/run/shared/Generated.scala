package m1

import scala.annotation.switch
import scala.language.adhocExtensions // the only place the non-open classes are extended: generated code

// What the generator would write, by hand. No lambdas, no string interpolation (13.1 rule 8).
//
// Strategy S1/S5, a delegating proxy (client proxy): a subclass constructed with placeholder arguments; every
// overridable public member is delegated to the target the handler resolves. The class body and every trait
// initialiser run during `new`, with the placeholders.
//
// Strategy S4, the proxy is the instance (interception subclass): constructed with the real arguments; overridden
// members run the chain and end in `super`. The body runs once, with the real values.

// ---------------------------------------------------------------------------------------------------- S1, delegating

final class UserService$Delegating(h: Handler) extends UserService(null, null), ProxyInstance:
  // val createdAt, var hits, lazy val report and final def version cannot be overridden (compiler rules, see rules-out)
  override def find(id: Int): String   = h.invoke(this, 0, Args.one(id)).asInstanceOf[String]
  override def describe(): String       = h.invoke(this, 1, Args.None).asInstanceOf[String]
  override def revealed(): String       = h.invoke(this, 2, Args.None).asInstanceOf[String]
  override def trace(msg: String): String = h.invoke(this, 3, Args.one(msg)).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    val t = target.asInstanceOf[UserService]
    (index: @switch) match
      case 0 => t.find(args(0).asInstanceOf[Int])
      case 1 => t.describe()
      case 2 => t.revealed()
      case 3 => t.trace(args(0).asInstanceOf[String])

final class ReportService$Delegating(h: Handler) extends ReportService(null, 0, null), ProxyInstance:
  // val title and final def header cannot be overridden
  override def render(rows: Int): String = h.invoke(this, 0, Args.one(rows)).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    target.asInstanceOf[ReportService].render(args(0).asInstanceOf[Int])

final class InertService$Delegating(h: Handler) extends InertService(null, null), ProxyInstance:
  override def find(id: Int): String = h.invoke(this, 0, Args.one(id)).asInstanceOf[String]
  override def now(): Long           = h.invoke(this, 1, Args.None).asInstanceOf[Long]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    val t = target.asInstanceOf[InertService]
    (index: @switch) match
      case 0 => t.find(args(0).asInstanceOf[Int])
      case 1 => t.now()

final class Store$Delegating[T](h: Handler) extends Store[T](null), ProxyInstance:
  override def add(t: T): Store[T] = h.invoke(this, 0, Args.one(t)).asInstanceOf[Store[T]]
  override def first: T            = h.invoke(this, 1, Args.None).asInstanceOf[T]
  override def size: Int           = h.invoke(this, 2, Args.None).asInstanceOf[Int]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    val t = target.asInstanceOf[Store[T]]
    (index: @switch) match
      case 0 => t.add(args(0).asInstanceOf[T])
      case 1 => t.first
      case 2 => t.size

final class Greeter$Delegating(h: Handler) extends Greeter(null), ProxyInstance:
  // val name (a trait parameter) cannot be overridden
  override def greet(who: String): String = h.invoke(this, 0, Args.one(who)).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    target.asInstanceOf[Greeter].greet(args(0).asInstanceOf[String])

final class Point$Delegating(h: Handler) extends Point(0, 0), ProxyInstance:
  // the case accessors x and y are vals and cannot be overridden
  override def plus(o: Point): Point = h.invoke(this, 0, Args.one(o)).asInstanceOf[Point]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    target.asInstanceOf[Point].plus(args(0).asInstanceOf[Point])

/** S2: the class author's proxy constructor; the generator calls it instead of passing placeholders. */
final class AuthoredService$Delegating(h: Handler) extends AuthoredService(new ProxyConstruction), ProxyInstance:
  override def find(id: Int): String = h.invoke(this, 0, Args.one(id)).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any =
    target.asInstanceOf[AuthoredService].find(args(0).asInstanceOf[Int])

// ----------------------------------------------------------------------------------------- S4, the proxy is the instance

final class UserService$Intercepted(h0: Handler, repo: UserRepository, clock: Clock) extends UserService(repo, clock), ProxyInstance:
  // Assigned after the superclass constructor returns: calls during construction see null and are not intercepted.
  private val h: Handler = h0
  override def find(id: Int): String =
    if h eq null then super.find(id) else h.invoke(this, 0, Args.one(id)).asInstanceOf[String]
  override def describe(): String =
    if h eq null then super.describe() else h.invoke(this, 1, Args.None).asInstanceOf[String]
  override def revealed(): String =
    if h eq null then super.revealed() else h.invoke(this, 2, Args.None).asInstanceOf[String]
  override protected def secret(): String =
    if h eq null then super.secret() else h.invoke(this, 3, Args.None).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any = (index: @switch) match
    case 0 => super.find(args(0).asInstanceOf[Int])
    case 1 => super.describe()
    case 2 => super.revealed()
    case 3 => super.secret()

final class Eager$Intercepted(h0: Handler, seed: Int) extends Eager(seed), ProxyInstance:
  private val h: Handler = h0
  override def compute(x: Int): Int =
    // Records what this class's own fields hold when compute runs, also during Eager's constructor.
    World.record("compute(" + x + ") sees parameter field h0 " + (if h0 eq null then "null" else "set") + ", body val h " +
      (if h eq null then "null" else "set"))
    if h eq null then super.compute(x) else h.invoke(this, 0, Args.one(x)).asInstanceOf[Int]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any = super.compute(args(0).asInstanceOf[Int])

final class Store$Intercepted[T](h0: Handler, initial: List[T]) extends Store[T](initial), ProxyInstance:
  private val h: Handler = h0
  override def add(t: T): Store[T] = if h eq null then super.add(t) else h.invoke(this, 0, Args.one(t)).asInstanceOf[Store[T]]
  override def first: T            = if h eq null then super.first else h.invoke(this, 1, Args.None).asInstanceOf[T]
  override def size: Int           = if h eq null then super.size else h.invoke(this, 2, Args.None).asInstanceOf[Int]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any = (index: @switch) match
    case 0 => super.add(args(0).asInstanceOf[T])
    case 1 => super.first
    case 2 => super.size

final class Point$Intercepted(h0: Handler, x0: Int, y0: Int) extends Point(x0, y0), ProxyInstance:
  private val h: Handler = h0
  override def plus(o: Point): Point = if h eq null then super.plus(o) else h.invoke(this, 0, Args.one(o)).asInstanceOf[Point]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any = super.plus(args(0).asInstanceOf[Point])

final class Greeter$Intercepted(h0: Handler, n: String) extends Greeter(n), ProxyInstance:
  private val h: Handler = h0
  override def greet(who: String): String = if h eq null then super.greet(who) else h.invoke(this, 0, Args.one(who)).asInstanceOf[String]
  def `$terminal`(target: AnyRef, index: Int, args: Array[Any]): Any = super.greet(args(0).asInstanceOf[String])
