package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0730", weight = 730)
class C0730(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0729]) extends Base[Long](id) with Repo[C0730]:
  var score: Double = 0.0
  val created: Long = 730L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0730, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0730:
  def create(name: String): C0730 = new C0730(730L, name, Map.empty, None)
