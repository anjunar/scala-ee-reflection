package p4

// Phase 6 (docs/phase6/types.md; milestone 6 of phase 4): members whose type parameters or parameter types the direct
// dispatch cases cannot write, dispatched through generic helpers, and opaque parameter types (CDI RR-20). The checks
// (ap0/phase4/checks) invoke each on the JVM, in a native image and on Node.js.

final class Version(val n: Int) extends Ordered[Version]:
  def compare(o: Version): Int = Integer.compare(n, o.n)
  override def toString: String = "Version(" + n + ")"

object Units:
  opaque type Celsius = Double
  def celsius(d: Double): Celsius     = d
  def degrees(c: Celsius): Double     = c
  opaque type Code[A] = List[A]
  def code[A](as: A*): Code[A]        = as.toList
  def length[A](c: Code[A]): Int      = c.length

class Generics:
  /** F-bounded. */
  def max[T <: Ordered[T]](xs: List[T]): T = xs.reduce((a, b) => if a >= b then a else b)
  /** F-bounded, parameters of the type parameter itself. */
  def least[T <: Comparable[T]](a: T, b: T): T = if a.compareTo(b) <= 0 then a else b
  /** Higher-kinded with a bound. */
  def sizeOf[F[_] <: Iterable[?]](f: F[Int]): Int = f.size
  /** Higher-kinded without a bound. */
  def show[F[_]](f: F[String]): String = String.valueOf(f)
  /** A lower and an upper bound. */
  def orString[B >: String <: AnyRef](b: B): B = b
  /** A bound that is another type parameter. */
  def widen[A <: AnyRef, B <: A](b: B): A = b
  /** An opaque parameter type (RR-20). */
  def warmer(c: Units.Celsius, by: Double): Units.Celsius = Units.celsius(Units.degrees(c) + by)
  /** An applied opaque parameter type. */
  def codeLength(c: Units.Code[String]): Int = Units.length(c)
  /** A refinement stays outside the subset (decided): not invocable. */
  def named(p: Pet { def name: String }): Int = 0

/** A class type parameter with an F-bound: constructor, setter and a method that takes it. */
final class Ranked[T <: Ordered[T]](var best: T):
  def offer(t: T): Boolean =
    val better = t > best
    if better then best = t
    better

/** A higher-kinded class type parameter: every member that takes a target goes through a helper. */
final class Wrap[F[_], A](val value: F[A]):
  def describe: String       = String.valueOf(value)
  def same(other: F[A]): Boolean = value == other

/** A case class with an F-bounded type parameter: `copy` through a helper. */
final case class Pair[T <: Comparable[T]](left: T, right: T)

/** A value class over a primitive (10.3; phase 6): the runtime rejects `null` for it, which a cast would turn into
  * `Grams(0.0)`.
  */
final class Grams(val value: Double) extends AnyVal:
  override def toString: String = "Grams(" + value + ")"

/** A value class over a reference type. */
final class Label(val text: String) extends AnyVal

class Scales:
  var last: Grams                                = new Grams(0.0)
  def heavier(a: Grams, b: Grams): Grams         = if a.value >= b.value then a else b
  def tag(l: Label): String                      = "[" + l.text + "]"
  /** A type parameter bounded by a value class: its token is the value class, and `null` is rejected as well. */
  def weigh[G <: Grams](g: G): Double            = g.value
  /** An Option of a value class is a reference: `null` passes the check. */
  def maybe(g: Option[Grams]): Boolean           = g == null
