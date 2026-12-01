package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0365", weight = 365)
class C0365(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0364]) extends Base[Long](id) with Repo[C0365]:
  var score: Double = 0.0
  val created: Long = 365L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0365, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
