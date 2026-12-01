package ext

import spike.pa.PrivateAccess

/** Persistence scenario (a) of the AP0-R prototype (docs/ap0r/prototype.md 4.3): hydration through the public primary
  * constructor. Same declaration as `ap0/dynamic-ext/src/main/scala/ext/Fixture.scala`.
  */
final class Order(val id: Long, val customer: String, val amount: Double, val paid: Boolean):
  override def toString: String = s"Order($id, $customer, $amount, $paid)"

/** Persistence scenario (b): hydration through a private constructor and private `var` fields, the way an ORM
  * hydrates an entity whose author keeps its state private. `version` is a private `val`: read, never written.
  * Same members as the prototype's fixture; the opt-in is `derives PrivateAccess` instead of `@privateAccess`.
  */
final class OrderRecord private () derives PrivateAccess:
  private var id: Long         = 0L
  private var customer: String = null
  private var amount: Double   = 0.0
  private var paid: Boolean    = false
  private val version: Int     = 1
  def total: Double            = if paid then 0.0 else amount
  override def toString: String = s"OrderRecord($id, $customer, $amount, $paid, v$version)"

object OrderRecord:
  /** The baseline of the benchmark: the same hydration written by hand in the companion. */
  def hydrateDirect(row: Array[Any]): OrderRecord =
    val r = new OrderRecord()
    r.id = row(0).asInstanceOf[Long]
    r.customer = row(1).asInstanceOf[String]
    r.amount = row(2).asInstanceOf[Double]
    r.paid = row(3).asInstanceOf[Boolean]
    r

/** The prototype's `Vault` (its 4.2 rows "private constructor, private var", "private secondary constructor",
  * "private method, protected member", "private val"), with `derives PrivateAccess` instead of `@privateAccess`.
  */
class Vault private (private var secret: String, val owner: String) derives PrivateAccess:
  private val created: Long = 7L
  private def this() = this("hidden", "nobody")
  protected def hint: String = secret.take(1)
  private def reveal(times: Int): String = secret * times
  def summary: String = owner + ":" + secret.length + ":" + created

object Vault:
  def open(owner: String): Vault = new Vault("open-" + owner, owner)
