package oracle

// Phase 4, milestone 2: the declarations of the conformance oracle's corpus. The macro in oracle.data.OracleMacro builds
// types over them (and over library types), asks the compiler for every pair and hands answers and type information to
// the check program (Main). Nothing here is described by the plugin: the corpus exercises the algebra, not the generator.

trait Animal
trait Named
trait Pet extends Animal
class Dog extends Pet
class Cat extends Pet with Named
final class Puppy extends Dog with Named

class Box[T](val value: T)
class CoBox[+T](val value: T)
class ContraBox[-T]
trait Container[+A]:
  def first: A
class Bag[+A](val items: List[A]) extends Container[A]:
  def first: A = items.head
class StrBag extends Bag[String](Nil)

// Three and more levels of generic inheritance (member types as seen from an applied receiver).
abstract class Base0[X, Y]:
  def m(x: X): Map[X, Y]
  def n: List[Y]
  val pair: (X, Y)
  def both(x: X, y: Y): Either[X, Y]
abstract class Base1[A] extends Base0[A, Int]:
  def own(a: A): Option[A]
abstract class Base2[T] extends Base1[List[T]]
abstract class Leaf3 extends Base2[String]
abstract class Mixed[+A] extends Base1[Option[A] @annotation.unchecked.uncheckedVariance] with Container[A]
abstract class Swap[P, Q] extends Base0[Q, P]
abstract class SwapLeaf extends Swap[Dog, Box[Pet]]

class Pair[A, +B]
trait Bounded[T <: Animal]:
  def get: T
trait Lower[T >: Dog]
class Fb[T <: Fb[T]]
class FbLeaf extends Fb[FbLeaf]
trait HK[F[_]]
class ListHK extends HK[List]

object Singleton1
object Singleton2 extends Dog

enum Color:
  case Red, Green
  case Custom(rgb: Int)

sealed trait Shape
final case class Circle(r: Double) extends Shape
case object Empty extends Shape

class ValueC(val x: Int) extends AnyVal

object Units:
  opaque type Meters      = Double
  opaque type Tagged[+A] <: A = A
  opaque type Id[A]       = A
  opaque type Name <: String = String
  type Alias              = List[Dog]
  type Pairing[A]         = Pair[A, A]

object Methods:
  def poly[A <: Pet, B >: Dog](a: A, b: B): Unit = ()
  def pattern[V, W](v: V, w: W): Unit             = ()
