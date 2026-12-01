package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0270", weight = 270)
class C0270(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0269]) extends Base[Long](id) with Repo[C0270]:
  var score: Double = 0.0
  val created: Long = 270L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0270, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0270:
  def create(name: String): C0270 = new C0270(270L, name, Map.empty, None)
