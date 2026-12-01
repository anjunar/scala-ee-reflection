package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0558", weight = 558)
class C0558(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0557]) extends Base[Long](id) with Repo[C0558]:
  var score: Double = 0.0
  val created: Long = 558L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0558, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
