package fx.domain

import fx.meta.{ignore, privateAccess, proxied}
import fx.values.Meters

enum Level:
  case Low, High

/** Annotation classes in the shape 8 of the architecture asks for: a Scala class, `val` parameters, defaults. */
final class Entity(
    val table: String = "",
    val level: Level = Level.Low,
    val tags: Array[String] = Array.empty[String],
    val target: Class[?] = classOf[Object],
    val weight: Int = 1
) extends scala.annotation.StaticAnnotation

final class Note(val text: String, val inner: Entity = new Entity()) extends scala.annotation.StaticAnnotation

final class Tagged(val values: Array[Entity], val numbers: Array[Int] = Array(1, 2)) extends scala.annotation.StaticAnnotation

@Entity("users", tags = Array("a", "b"), target = classOf[String])
@Note("n", new Entity(level = Level.High, weight = 3))
@Tagged(Array(new Entity("x"), new Entity(weight = 9, target = classOf[User])))
class User(val id: Long, var name: String, val height: Meters = Meters(1.8)):
  var nickname: String = "nick"
  var touched: Int = 0
  lazy val profile: String = { User.initCount += 1; "profile-" + name }
  @Entity(weight = 5) def greet(prefix: String, times: Int = 1): String = (prefix + " " + name) * times
  def grow(by: Meters): Meters = Meters(height.value + by.value)
  def touch(): Unit = touched += 1
  def fail(msg: String): Nothing = throw new IllegalArgumentException(msg)
  def failChecked(): Int = throw new java.io.IOException("checked")
  def scale(factor: Long): Long = id * factor
  def tall: Boolean = height.value > 1.5
  def zero(): Int = 0
  def one(a: Int): Int = a + 1
  def four(a: Int, b: Int, c: Int, d: Int): Int = a + b + c + d
  def oneRef(s: String): Int = s.length
  @ignore def notRegistered(): String = "hidden"
  override def toString: String = "User(" + id + "," + name + ")"

object User:
  var initCount: Int = 0
  def guest: User = new User(0L, "guest")

case class Account(owner: String, balance: Long = 0L, tags: List[String] = Nil)

/** Opt-in to private access (Part 2, point 6). */
@privateAccess
class Vault private (private var code: Int):
  private val label: String = "vault"
  private def reveal(): String = label + ":" + code
  def check: Int = code

object Vault:
  def open(code: Int): Vault = new Vault(code)

/** No opt-in: private members are metadata only. */
class Closed(private val key: Int):
  private def peek(): Int = key
  def visible: Int = 1

object Counter:
  var calls: Int = 0
  def next(): Int = { calls += 1; calls }
