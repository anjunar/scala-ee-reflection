package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0778", weight = 778)
class C0778(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0777]) extends Base[Long](id) with Repo[C0778]:
  var score: Double = 0.0
  val created: Long = 778L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0778, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
