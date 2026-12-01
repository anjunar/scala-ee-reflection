package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0850", weight = 850)
class C0850(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0849]) extends Base[Long](id) with Repo[C0850]:
  var score: Double = 0.0
  val created: Long = 850L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0850, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0850:
  def create(name: String): C0850 = new C0850(850L, name, Map.empty, None)
