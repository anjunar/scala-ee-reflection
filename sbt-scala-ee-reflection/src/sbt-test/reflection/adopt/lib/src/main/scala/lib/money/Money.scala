package lib.money

final case class Money(amount: Long, currency: String):
  def plus(other: Money): Money = copy(amount = amount + other.amount)

object Rates:
  def toCents(m: Money): Long = m.amount * 100
