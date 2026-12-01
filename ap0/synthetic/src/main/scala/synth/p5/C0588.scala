package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0588", weight = 588)
class C0588(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0587]) extends Base[Long](id) with Repo[C0588]:
  var score: Double = 0.0
  val created: Long = 588L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0588, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
