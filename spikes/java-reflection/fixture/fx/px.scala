package fx.px

import fx.meta.proxied
import fx.values.Meters

trait Base[T]:
  def save(t: T): String
  def describe: String = "base"

@proxied
trait UserRepo extends Base[String]:
  def save(t: String): String
  def find(id: Int): String
  def find(name: String, exact: Boolean): String
  val origin: String = "db"
  var note: String
  def length(m: Meters): Meters
  def fail(): Int

trait Animal:
  def self: Animal
  def kind: String

@proxied
trait Dog extends Animal:
  override def self: Dog
  def bark(times: Int): String = "woof" * times

final class UserRepoImpl extends UserRepo:
  private var n: String = "none"
  def save(t: String): String = "saved " + t
  def find(id: Int): String = "id " + id
  def find(name: String, exact: Boolean): String = "name " + name + " " + exact
  def note: String = n
  def note_=(v: String): Unit = n = v
  def length(m: Meters): Meters = Meters(m.value * 2)
  def fail(): Int = throw new IllegalStateException("repo failure")
  override def equals(other: Any): Boolean = other.isInstanceOf[UserRepoImpl]
  override def hashCode: Int = 4711
  override def toString: String = "UserRepoImpl"

case class DogImpl(name: String) extends Dog:
  def self: Dog = this
  def kind: String = "dog " + name
