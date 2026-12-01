package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0860", weight = 860)
class C0860(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0859]) extends Base[Long](id) with Repo[C0860]:
  var score: Double = 0.0
  val created: Long = 860L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0860, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0860:
  def create(name: String): C0860 = new C0860(860L, name, Map.empty, None)
