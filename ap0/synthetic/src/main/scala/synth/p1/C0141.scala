package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0141", weight = 141)
class C0141(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0140]) extends Base[Long](id) with Repo[C0141]:
  var score: Double = 0.0
  val created: Long = 141L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0141, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
