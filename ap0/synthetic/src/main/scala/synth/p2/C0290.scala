package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0290", weight = 290)
class C0290(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0289]) extends Base[Long](id) with Repo[C0290]:
  var score: Double = 0.0
  val created: Long = 290L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0290, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0290:
  def create(name: String): C0290 = new C0290(290L, name, Map.empty, None)
