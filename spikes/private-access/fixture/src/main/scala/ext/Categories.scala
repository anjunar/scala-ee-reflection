package ext

import spike.pa.PrivateAccess

/** Question 1 and 2: one class per category of the brief, each opted in by one of the three forms, so that the
  * bytecode also shows what each form compiles to:
  *
  *  - `derives PrivateAccess` on the class (Meters, Outer.Inner, Lonely, Guarded, Base, Sub, Shape)
  *  - an explicit anonymous `given` in the companion (Money)
  *  - a plain `val` in the companion (Box)
  */

/** Generic class. `derives` would ask for a `PrivateAccess[A]` of the type argument (see neg/generic-derives), so the
  * author writes the accessor for the class applied to the upper bound of its type parameter (architecture 10.5).
  */
class Box[A] private (private var value: A):
  private def swap(next: A): A                 = { val old = value; value = next; old }
  private def pick[B <: A](b: B): A            = b
  private def max[C <: Comparable[C]](a: C, b: C): C = if a.compareTo(b) >= 0 then a else b
  def peek: A                                  = value

object Box:
  def of[A](a: A): Box[A]               = new Box(a)
  val access: PrivateAccess[Box[Any]]   = PrivateAccess.derived

/** Case class with a private constructor and a private field. */
case class Money private (private val cents: Long, currency: String):
  private def doubled: Long = cents * 2
  def show: String          = "" + cents + " " + currency

object Money:
  def of(cents: Long, currency: String): Money = new Money(cents, currency)
  given PrivateAccess[Money]                   = PrivateAccess.derived

/** Value class with a private underlying field. */
class Meters(private val value: Double) extends AnyVal derives PrivateAccess:
  def show: String = "" + value + " m"

/** Class nested in an object. */
object Outer:
  final class Inner private (private var n: Int) derives PrivateAccess:
    def value: Int = n

/** A class without a companion object in the source: `derives` makes the compiler create one. */
final class Lonely private (private var x: Int) derives PrivateAccess:
  def value: Int = x

/** Protected members and a private lazy val. */
class Guarded derives PrivateAccess:
  protected var level: Int           = 1
  protected def raise(by: Int): Int  = { level += by; level }
  private lazy val expensive: String = "computed once"
  def describe: String               = "level " + level

/** Private members of a superclass: not part of the subclass's accessor (the companion of `Sub` may not reach them),
  * but reachable for a `Sub` instance through the superclass's own accessor.
  */
class Base derives PrivateAccess:
  private val hidden: String = "base-secret"
  private var counter: Int   = 0
  def bump(): Int            = { counter += 1; counter }

class Sub private () extends Base derives PrivateAccess:
  private val own: String = "sub-secret"
  def mine: String        = own

/** Abstract class: no constructor in the accessor, fields readable on any subclass instance. */
abstract class Shape derives PrivateAccess:
  private val sides: Int = 3
  def area: Double

final class Triangle extends Shape:
  def area: Double = 1.0
