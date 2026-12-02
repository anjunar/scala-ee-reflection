package mid

final class Order(val id: Long) extends lib.Audited:
  override def audit(who: String): String = who + " " + id
