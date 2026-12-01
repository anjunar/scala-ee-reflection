package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0696", weight = 696)
class C0696(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0695]) extends Base[Long](id) with Repo[C0696]:
  var score: Double = 0.0
  val created: Long = 696L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0696, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
