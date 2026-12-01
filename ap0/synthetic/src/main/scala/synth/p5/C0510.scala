package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0510", weight = 510)
class C0510(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0509]) extends Base[Long](id) with Repo[C0510]:
  var score: Double = 0.0
  val created: Long = 510L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0510, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0510:
  def create(name: String): C0510 = new C0510(510L, name, Map.empty, None)
