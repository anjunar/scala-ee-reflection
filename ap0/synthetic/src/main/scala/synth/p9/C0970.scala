package synth.p9

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0970", weight = 970)
class C0970(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0969]) extends Base[Long](id) with Repo[C0970]:
  var score: Double = 0.0
  val created: Long = 970L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0970, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0970:
  def create(name: String): C0970 = new C0970(970L, name, Map.empty, None)
