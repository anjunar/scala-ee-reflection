package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0196", weight = 196)
class C0196(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0195]) extends Base[Long](id) with Repo[C0196]:
  var score: Double = 0.0
  val created: Long = 196L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0196, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
