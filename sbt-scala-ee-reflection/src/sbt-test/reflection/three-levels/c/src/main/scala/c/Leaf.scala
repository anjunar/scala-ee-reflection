package c

final class Leaf(id: Long, level: Int, val leafy: Boolean) extends b.Middle(id, level) with b.Ranked:
  override def name: String = "leaf"
  override def rank: Int = level * 10
