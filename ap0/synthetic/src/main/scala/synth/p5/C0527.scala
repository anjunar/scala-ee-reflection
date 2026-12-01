package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0527", weight = 527)
class C0527(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0526]) extends Base[Long](id) with Repo[C0527]:
  var score: Double = 0.0
  val created: Long = 527L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0527, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
