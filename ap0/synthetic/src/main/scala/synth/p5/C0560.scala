package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0560", weight = 560)
class C0560(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0559]) extends Base[Long](id) with Repo[C0560]:
  var score: Double = 0.0
  val created: Long = 560L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0560, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0560:
  def create(name: String): C0560 = new C0560(560L, name, Map.empty, None)
