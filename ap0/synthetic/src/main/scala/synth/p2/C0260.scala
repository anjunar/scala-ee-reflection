package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0260", weight = 260)
class C0260(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0259]) extends Base[Long](id) with Repo[C0260]:
  var score: Double = 0.0
  val created: Long = 260L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0260, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0260:
  def create(name: String): C0260 = new C0260(260L, name, Map.empty, None)
