package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0250", weight = 250)
class C0250(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0249]) extends Base[Long](id) with Repo[C0250]:
  var score: Double = 0.0
  val created: Long = 250L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0250, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0250:
  def create(name: String): C0250 = new C0250(250L, name, Map.empty, None)
