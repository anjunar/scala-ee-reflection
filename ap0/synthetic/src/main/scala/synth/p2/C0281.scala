package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0281", weight = 281)
class C0281(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0280]) extends Base[Long](id) with Repo[C0281]:
  var score: Double = 0.0
  val created: Long = 281L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0281, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
