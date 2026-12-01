package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0840", weight = 840)
class C0840(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0839]) extends Base[Long](id) with Repo[C0840]:
  var score: Double = 0.0
  val created: Long = 840L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0840, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0840:
  def create(name: String): C0840 = new C0840(840L, name, Map.empty, None)
