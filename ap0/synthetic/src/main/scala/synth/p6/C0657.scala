package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0657", weight = 657)
class C0657(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0656]) extends Base[Long](id) with Repo[C0657]:
  var score: Double = 0.0
  val created: Long = 657L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0657, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
