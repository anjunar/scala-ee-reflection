package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0885", weight = 885)
class C0885(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0884]) extends Base[Long](id) with Repo[C0885]:
  var score: Double = 0.0
  val created: Long = 885L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0885, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
