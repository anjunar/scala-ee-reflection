package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0393", weight = 393)
class C0393(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0392]) extends Base[Long](id) with Repo[C0393]:
  var score: Double = 0.0
  val created: Long = 393L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0393, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
