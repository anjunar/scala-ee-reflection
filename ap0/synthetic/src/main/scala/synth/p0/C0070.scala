package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0070", weight = 70)
class C0070(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0069]) extends Base[Long](id) with Repo[C0070]:
  var score: Double = 0.0
  val created: Long = 70L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0070, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0070:
  def create(name: String): C0070 = new C0070(70L, name, Map.empty, None)
