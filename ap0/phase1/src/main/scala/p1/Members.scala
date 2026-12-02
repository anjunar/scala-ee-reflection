package p1

/** Phase-1 fixture (docs/phase1/completion.md): the entry points of 10.1 that ABI 2 lacked (immutable update, default
  * arguments, array creation) and by-name parameters (10.3). The checks are in `ap0/phase1-checks`; the generated code
  * and the decoded model are pinned by the golden oracle `ap0/phase1-metadata`.
  */

/** Immutable objects (7.4): every constructor property is updatable through `copy`. */
@com.anjunar.scalaee.reflection.annotation.arrays
final case class Point(x: Int, y: Int, label: String = "origin")

/** A generic case class: `copy` is called at the upper bound of its type parameter. */
final case class Pair[A](left: A, right: A)

/** Pair is the element type of a nested array in a described signature: it gets array creation without opting in. */
class Shelf(val rows: Array[Array[Pair[Int]]])

/** `copy` has two parameter clauses: no property is updatable. */
final case class Tagged(name: String)(val tag: Int)

/** A case class with a private constructor: `copy` is private, nothing is updatable. */
final case class Sealed private (code: Int)

object Sealed:
  def of(code: Int): Sealed = Sealed(code)

/** Defaults (7.4, 10.3): constructor and method defaults, a default that depends on an earlier clause, a generic method,
  * a default of a `using` clause, and a method without defaults.
  */
class Defaults(val base: Int = 10, val label: String = "d"):
  def greet(prefix: String = "Hello", times: Int = 1): String = (prefix + " " + label) * times
  def scaled(a: Int)(b: Int = a * 2, c: Int = base): Int = a + b + c
  def pick[A](items: List[A], index: Int = 0): A = items(index)
  def contextual(a: Int)(using scale: Int = 3): Int = a * scale
  def counted(n: Int = Defaults.next()): Int = n
  def plain(x: Int): Int = x

object Defaults:
  private var counter = 0
  /** Counts how often a default getter ran: each omitted argument must be computed exactly once. */
  def next(): Int =
    counter += 1
    counter
  def make(base: Int = 1, label: String = "made"): Defaults = new Defaults(base, label)

/** Secondary constructor with defaults: the default getters are numbered per constructor. */
class Window(val width: Int, val height: Int):
  def this(side: Int = 5) = this(side, side)
  def area: Int = width * height

/** By-name parameters (10.3): the argument is a `scala.Function0`, evaluated by the callee as often as it reads it. */
class Lazy(init: => Int):
  def value: Int = init
  def twice(x: => Int): Int = x + x
  def unless(cond: Boolean)(body: => String): String = if cond then "skipped" else body
  def both(a: => Int, b: => String): String = b * a
  def never(x: => Int): Int = 0
  /** A by-name parameter with a default: the default runs whenever the method reads the parameter. */
  def orDefault(x: => Int = Defaults.next()): Int = x + x

/** Dynamic overload selection (10.4) and the error model (7.5): overloads whose parameter classes are related by
  * subclassing, a pair that no argument list makes unambiguous, an inline method, a read-only property.
  */
class Overloads:
  def pick(x: Int): String          = "Int"
  def pick(x: String): String       = "String"
  def pick(x: CharSequence): String = "CharSequence"
  def pick(x: Any): String          = "Any"
  def pair(a: AnyRef, b: String): String = "AnyRef,String"
  def pair(a: String, b: AnyRef): String = "String,AnyRef"
  inline def twice(x: Int): Int = x * 2
  val constant: Int = 1

/** An annotation whose argument is outside the supported subset (8.6): structural value only, no typed instance. */
final class Note(val text: String) extends scala.annotation.StaticAnnotation

object Texts:
  def computed: String = "computed"

@Note(Texts.computed)
class Annotated

/** A class without public constructor arguments for the not-invocable case of an abstract class. */
abstract class Shape:
  def area: Double
  def scale(factor: Double): Shape

/** The allocation test of the descriptor layer (docs/phase1/completion.md, milestone 9): a property, a writable
  * property and methods with 0, 1 and 4 arguments whose results need no allocation (small `Int`s come from the cache).
  */
final class Counter(var count: Int, val label: String):
  def zero(): Int                                = 0
  def one(a: Int): Int                           = a
  def four(a: Int, b: Int, c: Int, d: Int): Int  = a

/** Members the corpus run found outside the renderable subset (milestone 8): a property of a context function type
  * (described, not readable), an operator name that must stay unquoted (`:\`), a method with an implicit clause (passed
  * with `using`).
  */
class Corners:
  def scaled: Int ?=> Int                       = summon[Int] * 2
  def :\(x: Int): Int                           = x + 1
  def withImplicit(a: Int)(implicit b: Int): Int = a * b

/** Milestone 3a: class and method modifiers, parameter lists, companion links, invocability, override chains. */
sealed trait Animal:
  def name: String
  def describe(prefix: String): String = prefix + " animal " + name
  infix def meets(other: Animal): String = name + " meets " + other.name

open class Dog(val name: String) extends Animal:
  override def describe(prefix: String): String = prefix + " dog " + name
  final def bark(times: Int)(using loud: Boolean): String = (if loud then "WOOF" else "woof") * times

object Dog:
  def of(name: String): Dog = new Dog(name)
  extension (d: Dog) def wag: String = d.name + " wags"

final class Meter(val value: Double) extends AnyVal

/** Milestone 3b: inherited members (7.4, ADR-012). `Stamped` has no descriptor (qualified private), so its members are
  * flattened into the first described subclass; `Box` is described, so `IntBox` inherits its members through `Box`'s
  * descriptor, with `A` as seen from `IntBox`; `Version` flattens the library trait `Ordered`, whose `compare` it
  * overrides.
  */
private[p1] trait Stamped:
  def stamp: String                   = "v1"
  var revision: Int                   = 0
  def stamped(prefix: String): String = prefix + stamp
  def tagged[T](t: T): String         = stamp + t

class Box[A](val value: A):
  def put(a: A): Box[A] = new Box(a)
  def show: String      = "Box(" + value + ")"

class IntBox(v: Int) extends Box[Int](v), Stamped:
  override def show: String = "IntBox(" + value + ")"
  def doubled: Int          = value * 2

final class Version(val major: Int) extends Ordered[Version]:
  def compare(that: Version): Int = Integer.compare(major, that.major)

/** Milestone 3c: classes, traits and objects nested in objects are described (7.4), at any depth of objects; a class
  * nested in a class is an inner class of its instances and is not (R104).
  */
object Catalog:
  final case class Entry(key: String, value: Int):
    def describe: String = key + "=" + value
  object Limits:
    val size: Int = 16
    class Deep(val level: Int)
  trait Visitor:
    def visit(e: Entry): String
  class Holder:
    class Inner

/** Milestone 3d: enum cases (7.4). Singleton cases, singleton cases with constructor arguments, and cases
  * with parameters, which are classes nested in the enum's compiler-generated companion.
  */
enum Signal:
  case Red, Amber
  case Custom(r: Int, g: Int, b: Int)
  case Green
  case Blink(times: Int = 2)

enum Planet(val mass: Double):
  case Mercury extends Planet(0.33)
  case Earth extends Planet(5.97)
  def heavier(than: Planet): Boolean = mass > than.mass
