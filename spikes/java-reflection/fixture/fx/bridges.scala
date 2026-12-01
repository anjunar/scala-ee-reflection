package fx.bridges

/** Covariant returns and generic bridges. `Dog.name` is the shape of oracle/graal#14824. */
abstract class Animal:
  def self: Animal
  def name: Object = "animal"

class Dog extends Animal:
  override def self: Dog = this
  override def name: String = "dog"

trait Repo[T]:
  def save(t: T): T
  def all: List[T] = Nil

class StringRepo extends Repo[String]:
  def save(t: String): String = t.toUpperCase

abstract class Base[K]:
  def key(k: K): K

class IntKeys extends Base[Int]:
  def key(k: Int): Int = k + 1

trait Shape:
  def area: Double
  def copyShape: Shape

case class Square(side: Double) extends Shape:
  def area: Double = side * side
  def copyShape: Square = copy()

trait Source[+A]:
  def next: A

class Numbers extends Source[Int]:
  def next: Int = 42

/** Two levels: the middle class narrows, the leaf narrows again. */
class Level0:
  def me: Object = this
class Level1 extends Level0:
  override def me: Level1 = this
class Level2 extends Level1:
  override def me: Level2 = this
