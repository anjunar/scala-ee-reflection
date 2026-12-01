package synth.p9

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0950", weight = 950)
class C0950(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0949]) extends Base[Long](id) with Repo[C0950]:
  var score: Double = 0.0
  val created: Long = 950L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0950, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0950:
  def create(name: String): C0950 = new C0950(950L, name, Map.empty, None)
