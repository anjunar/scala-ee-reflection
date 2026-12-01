package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0020", weight = 20)
class C0020(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0019]) extends Base[Long](id) with Repo[C0020]:
  var score: Double = 0.0
  val created: Long = 20L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0020, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0020:
  def create(name: String): C0020 = new C0020(20L, name, Map.empty, None)
