package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0780", weight = 780)
class C0780(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0779]) extends Base[Long](id) with Repo[C0780]:
  var score: Double = 0.0
  val created: Long = 780L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0780, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0780:
  def create(name: String): C0780 = new C0780(780L, name, Map.empty, None)
