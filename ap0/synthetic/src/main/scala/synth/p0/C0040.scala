package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0040", weight = 40)
class C0040(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0039]) extends Base[Long](id) with Repo[C0040]:
  var score: Double = 0.0
  val created: Long = 40L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0040, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0040:
  def create(name: String): C0040 = new C0040(40L, name, Map.empty, None)
