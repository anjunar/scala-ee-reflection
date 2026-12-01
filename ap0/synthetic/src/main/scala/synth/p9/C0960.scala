package synth.p9

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0960", weight = 960)
class C0960(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0959]) extends Base[Long](id) with Repo[C0960]:
  var score: Double = 0.0
  val created: Long = 960L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0960, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0960:
  def create(name: String): C0960 = new C0960(960L, name, Map.empty, None)
