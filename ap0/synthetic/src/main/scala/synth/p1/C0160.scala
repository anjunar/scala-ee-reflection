package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0160", weight = 160)
class C0160(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0159]) extends Base[Long](id) with Repo[C0160]:
  var score: Double = 0.0
  val created: Long = 160L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0160, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0160:
  def create(name: String): C0160 = new C0160(160L, name, Map.empty, None)
