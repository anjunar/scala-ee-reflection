package poc

import java.io.IOException
import scala.concurrent.Future

trait Base[T]:
  def save(t: T): String
  def describe(): String = "default:" + kind()
  def kind(): String

trait UserRepo extends Base[String]:
  override def save(t: String): String
  def find(id: Int): String
  def find(name: String): String
  def find(id: Long, deep: Boolean): String
  def label: String
  val version: Int
  val origin: String = "trait-val"
  def risky(): String
  @throws[IOException] def declared(): String
  def async(): Future[String]

trait Auditable:
  def find(id: Int): String
  def audit(): String

final class UserRepoImpl(name: String) extends UserRepo, Auditable:
  def save(t: String): String = s"$name saved $t"
  def kind(): String = "impl"
  def find(id: Int): String = s"$name find#int $id"
  def find(n: String): String = s"$name find#string $n"
  def find(id: Long, deep: Boolean): String = s"$name find#long $id $deep"
  def label: String = s"label-$name"
  val version: Int = 7
  def risky(): String = throw new IOException("undeclared checked")
  def declared(): String = throw new IOException("declared checked")
  def async(): Future[String] = Future.successful(s"$name async")
  def audit(): String = s"$name audit"
