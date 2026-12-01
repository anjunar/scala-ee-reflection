package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0419", weight = 419)
class C0419(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0418]) extends Base[Long](id) with Repo[C0419]:
  var score: Double = 0.0
  val created: Long = 419L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0419, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
