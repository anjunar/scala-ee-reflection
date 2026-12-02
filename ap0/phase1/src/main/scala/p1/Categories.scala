package p1

/** Milestone 3e: the categories of 7.4 and the phase-1 rows of 6.10 that the other fixtures of this module do not
  * cover. The checks are 40 to 43 in `ap0/phase1-checks`; the generated code is pinned by the golden oracle.
  */

/** Read-only and writable properties (7.4): constructor `val` and `var`, `val`, `var`, `lazy val`, a parameterless
  * `def`, and a `def` with a matching `name_=` setter.
  */
class Props(val fixed: Int, var mutable: Int):
  val stored: String = "s"
  var counter: Int   = 0
  lazy val once: Int =
    Props.initialised += 1
    42
  def derived: Int = fixed + mutable
  private var hidden = 0
  def paired: Int = hidden
  def paired_=(v: Int): Unit = hidden = v

object Props:
  var initialised: Int = 0

/** Generic type parameters, bounds and variance (6.10); base types with arguments (`baseType`, `typeArgumentsOf`);
  * a generic method invoked with its type parameter at the upper bound (10.5).
  */
trait Source[+A]:
  def next: A

trait Sink[-A]:
  def put(a: A): Unit

class Store[A <: CharSequence](val first: A) extends Source[A]:
  def next: A = first
  def longest[B <: CharSequence](items: List[B]): Int = items.map(_.length).max

class Names extends Store[String]("n"), Sink[String]:
  var last: String = ""
  def put(a: String): Unit = last = a

/** Type aliases are dealiased (6.10). */
object Aliases:
  type Name   = String
  type Scores = Map[String, List[Int]]

class Person(val name: Aliases.Name, val scores: Aliases.Scores)

/** Top-level definitions: their wrapper `Categories$package` is not described (7.4). */
def helper: Int = 1

/** Local and anonymous classes are not described (7.4). */
object Factory:
  def local(): AnyRef =
    class Local
    new Local
  def anonymous(): Runnable = new Runnable { def run(): Unit = () }

/** Only public members are described (7.4, ADR-008; private access through `derives PrivateAccess` is ADR-027). */
class Guarded:
  protected def inner: Int  = 1
  private def secret: Int   = 2
  private[p1] def packaged: Int = 3
  def visible: Int          = inner + secret + packaged

/** Repeated parameters (one `Seq` argument, 10.3) and a value class as parameter, result and property type. */
class Measures:
  def total(xs: Int*): Int                        = xs.sum
  def joined(sep: String, parts: String*): String = parts.mkString(sep)
  def longer(a: Meter, b: Meter): Meter           = if a.value >= b.value then a else b
  val unit: Meter                                 = new Meter(1.0)

/** Found by the final corpus run: a member whose inferred type is a class private to another package is described but
  * not readable (its class cannot be named in generated code of this package); a method flattened from an ancestor
  * without descriptor that is overloaded with a declared one of the same arity is described but not invocable (the call
  * could be ambiguous, as scalatest's `TableFor1.exists` with the collections' `exists`).
  */
class Exposes:
  def leaked = p1.hidden.Gate.secret
  def plain: Int = 1

private[p1] trait Probing:
  def exists(p: Int => Boolean): Boolean = p(1)

class Probe extends Probing:
  def exists[R](f: Int => R)(implicit ev: DummyImplicit): String = "declared " + f(1)

/** A property whose type is the singleton type of a public value of an inaccessible class: its class token is `Object`. */
class Singletons:
  def token: p1.hidden.Tokens.shared.type = p1.hidden.Tokens.shared

/** Found by the final corpus run: an override in an intermediate ancestor without descriptor hides the overridden member
  * (the class has one `level`, Layer1's), as Scala's member lookup does.
  */
private[p1] trait Layer0:
  def level: Int     = 0
  def bottom: String = "zero"
  def shift(by: Int): Int = by

private[p1] trait Layer1 extends Layer0:
  override def level: Int = 1
  override def shift(by: Int): Int = by + 1

class Layered extends Layer1
