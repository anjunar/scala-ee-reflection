package ext

import com.anjunar.scalaee.reflection.PrivateAccess

/** Extension corpus (first written for the AP0-R prototype, docs/ap0r/prototype.md): one class per member category that
  * the generated dispatchers do not execute yet (opaque types, F-bounded and higher-kinded type parameters, top-level
  * definitions), the private members a class author opts in to (ADR-027), the persistence-like entities, and the
  * benchmark target. ADR-026 removed the dynamic backend that executed the first categories; the corpus stays as a
  * static test corpus whose refused members are reported (16.6).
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

/** Private and protected members, reached through the author's opt-in `derives PrivateAccess` (ADR-027): a private
  * primary and secondary constructor, a private constructor `var`, a private `val`, a protected `def`, a private method.
  */
class Vault private (private var secret: String, val owner: String) derives PrivateAccess:
  private val created: Long = 7L
  private def this() = this("hidden", "nobody")
  protected def hint: String = secret.take(1)
  private def reveal(times: Int): String = secret * times
  def summary: String = owner + ":" + secret.length + ":" + created

object Vault:
  def open(owner: String): Vault = new Vault("open-" + owner, owner)

/** Persistence scenario (a): hydration through the public primary constructor. */
final class Order(val id: Long, val customer: String, val amount: Double, val paid: Boolean):
  override def toString: String = s"Order($id, $customer, $amount, $paid)"

/** Persistence scenario (b): hydration through a private constructor and private `var` fields, as an ORM does, with the
  * author's opt-in (ADR-027). `version` is a private `val`: a final field, read but never written.
  */
final class OrderRecord private () derives PrivateAccess:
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

/** A generic class: `derives` would ask for an accessor of the type argument, so the author declares the accessor of
  * the class applied to the upper bound of its type parameter as a plain `val` (ADR-027), which is also the form for
  * authors who prefer no lazy val in the companion.
  */
class Box[A] private (private var value: A):
  private def swap(next: A): A = { val old = value; value = next; old }
  def peek: A                  = value

object Box:
  def of[A](a: A): Box[A]             = new Box(a)
  val access: PrivateAccess[Box[Any]] = PrivateAccess.derived
