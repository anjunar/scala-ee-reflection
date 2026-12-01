package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0060", weight = 60)
class C0060(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0059]) extends Base[Long](id) with Repo[C0060]:
  var score: Double = 0.0
  val created: Long = 60L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0060, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0060:
  def create(name: String): C0060 = new C0060(60L, name, Map.empty, None)
