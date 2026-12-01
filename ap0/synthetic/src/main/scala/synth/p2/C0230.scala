package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0230", weight = 230)
class C0230(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0229]) extends Base[Long](id) with Repo[C0230]:
  var score: Double = 0.0
  val created: Long = 230L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0230, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0230:
  def create(name: String): C0230 = new C0230(230L, name, Map.empty, None)
