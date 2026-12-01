package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0680", weight = 680)
class C0680(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0679]) extends Base[Long](id) with Repo[C0680]:
  var score: Double = 0.0
  val created: Long = 680L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0680, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0680:
  def create(name: String): C0680 = new C0680(680L, name, Map.empty, None)
