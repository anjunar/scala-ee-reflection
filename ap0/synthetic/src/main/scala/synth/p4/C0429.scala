package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0429", weight = 429)
class C0429(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0428]) extends Base[Long](id) with Repo[C0429]:
  var score: Double = 0.0
  val created: Long = 429L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0429, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
