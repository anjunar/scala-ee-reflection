package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0182", weight = 182)
class C0182(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0181]) extends Base[Long](id) with Repo[C0182]:
  var score: Double = 0.0
  val created: Long = 182L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0182, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
