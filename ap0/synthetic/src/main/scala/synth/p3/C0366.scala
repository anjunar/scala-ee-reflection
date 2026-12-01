package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0366", weight = 366)
class C0366(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0365]) extends Base[Long](id) with Repo[C0366]:
  var score: Double = 0.0
  val created: Long = 366L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0366, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
