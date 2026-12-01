package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0021", weight = 21)
class C0021(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0020]) extends Base[Long](id) with Repo[C0021]:
  var score: Double = 0.0
  val created: Long = 21L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0021, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
