package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0820", weight = 820)
class C0820(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0819]) extends Base[Long](id) with Repo[C0820]:
  var score: Double = 0.0
  val created: Long = 820L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0820, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0820:
  def create(name: String): C0820 = new C0820(820L, name, Map.empty, None)
