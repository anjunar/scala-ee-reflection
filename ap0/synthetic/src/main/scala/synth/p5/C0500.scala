package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0500", weight = 500)
class C0500(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0500]:
  var score: Double = 0.0
  val created: Long = 500L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0500, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0500:
  def create(name: String): C0500 = new C0500(500L, name, Map.empty, None)
