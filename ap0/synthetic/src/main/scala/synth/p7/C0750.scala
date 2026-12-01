package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0750", weight = 750)
class C0750(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0749]) extends Base[Long](id) with Repo[C0750]:
  var score: Double = 0.0
  val created: Long = 750L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0750, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0750:
  def create(name: String): C0750 = new C0750(750L, name, Map.empty, None)
