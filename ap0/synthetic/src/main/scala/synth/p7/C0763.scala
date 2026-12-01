package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0763", weight = 763)
class C0763(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0762]) extends Base[Long](id) with Repo[C0763]:
  var score: Double = 0.0
  val created: Long = 763L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0763, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
