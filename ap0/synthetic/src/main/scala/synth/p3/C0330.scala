package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0330", weight = 330)
class C0330(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0329]) extends Base[Long](id) with Repo[C0330]:
  var score: Double = 0.0
  val created: Long = 330L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0330, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0330:
  def create(name: String): C0330 = new C0330(330L, name, Map.empty, None)
