package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0240", weight = 240)
class C0240(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0239]) extends Base[Long](id) with Repo[C0240]:
  var score: Double = 0.0
  val created: Long = 240L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0240, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0240:
  def create(name: String): C0240 = new C0240(240L, name, Map.empty, None)
