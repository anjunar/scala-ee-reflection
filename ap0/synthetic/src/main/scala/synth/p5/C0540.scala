package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0540", weight = 540)
class C0540(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0539]) extends Base[Long](id) with Repo[C0540]:
  var score: Double = 0.0
  val created: Long = 540L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0540, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0540:
  def create(name: String): C0540 = new C0540(540L, name, Map.empty, None)
