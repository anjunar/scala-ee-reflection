package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0180", weight = 180)
class C0180(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0179]) extends Base[Long](id) with Repo[C0180]:
  var score: Double = 0.0
  val created: Long = 180L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0180, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0180:
  def create(name: String): C0180 = new C0180(180L, name, Map.empty, None)
