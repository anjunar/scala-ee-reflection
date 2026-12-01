package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0809", weight = 809)
class C0809(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0808]) extends Base[Long](id) with Repo[C0809]:
  var score: Double = 0.0
  val created: Long = 809L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0809, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)
