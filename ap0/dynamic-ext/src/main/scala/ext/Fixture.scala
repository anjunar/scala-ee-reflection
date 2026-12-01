package ext

import anjunar.reflection.annotation.privateAccess

/** Extension fixture of the AP0-R prototype (docs/ap0r/prototype.md): one class per member category that only the
  * dynamic (Java-reflection) backend can execute, the persistence-like entities, and the benchmark target. Built with
  * either backend; the dynamic-only members are executable only with `reflectionDynamicExtensions := true`.
  */

/** Opaque types in signatures: the static backend cannot render a class literal for an opaque type (10.5, 16.6). */
object Ids:
  opaque type UserId = Long
  object UserId:
    def apply(value: Long): UserId = value
  extension (id: UserId) def raw: Long = id

class Accounts:
  def describe(id: Ids.UserId): String = "user#" + id.raw
  def next(id: Ids.UserId): Ids.UserId = Ids.UserId(id.raw + 1)
  def plain(id: Long): String = "plain#" + id

/** F-bounded and higher-kinded type parameters: "not invocable at first" for generated dispatchers (10.5). */
class Ranking:
  def max[A <: Comparable[A]](a: A, b: A): A = if a.compareTo(b) >= 0 then a else b
  def sizeOf[F[_] <: Iterable[?]](items: F[Int]): Int = items.size

/** A class whose author opts in to reflective access of its private and protected members (stand-in for Q-10). */
@privateAccess
class Vault private (private var secret: String, val owner: String):
  private val created: Long = 7L
  private def this() = this("hidden", "nobody")
  protected def hint: String = secret.take(1)
  private def reveal(times: Int): String = secret * times
  def summary: String = owner + ":" + secret.length + ":" + created

object Vault:
  def open(owner: String): Vault = new Vault("open-" + owner, owner)

/** Persistence scenario (a): hydration through the public primary constructor, with both backends. */
final class Order(val id: Long, val customer: String, val amount: Double, val paid: Boolean):
  override def toString: String = s"Order($id, $customer, $amount, $paid)"

/** Persistence scenario (b): hydration through a private constructor and private `var` fields, as an ORM does, with the
  * author's opt-in and the dynamic backend only. `version` is a private `val`: a final field, read but never written.
  */
@privateAccess
final class OrderRecord private ():
  private var id: Long         = 0L
  private var customer: String = null
  private var amount: Double   = 0.0
  private var paid: Boolean    = false
  private val version: Int     = 1
  def total: Double            = if paid then 0.0 else amount
  override def toString: String = s"OrderRecord($id, $customer, $amount, $paid, v$version)"

/** Benchmark target: construction, a property, and methods with 0, 1 and 4 arguments. */
final class Target(val seed: Int, var name: String):
  def zero(): Int                               = seed
  def one(a: Int): Int                          = seed + a
  def four(a: Int, b: Int, c: Int, d: Int): Int = seed + a + b + c + d
