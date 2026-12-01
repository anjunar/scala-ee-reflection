package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0782", weight = 782)
class C0782(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0781]) extends Base[Long](id) with Repo[C0782]:
  var score: Double = 0.0
  val created: Long = 782L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0782, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
