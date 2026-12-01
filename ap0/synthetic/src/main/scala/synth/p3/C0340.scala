package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0340", weight = 340)
class C0340(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0339]) extends Base[Long](id) with Repo[C0340]:
  var score: Double = 0.0
  val created: Long = 340L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0340, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0340:
  def create(name: String): C0340 = new C0340(340L, name, Map.empty, None)
