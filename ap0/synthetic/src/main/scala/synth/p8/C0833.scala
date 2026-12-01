package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0833", weight = 833)
class C0833(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0832]) extends Base[Long](id) with Repo[C0833]:
  var score: Double = 0.0
  val created: Long = 833L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0833, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
