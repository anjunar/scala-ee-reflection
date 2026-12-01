package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0590", weight = 590)
class C0590(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0589]) extends Base[Long](id) with Repo[C0590]:
  var score: Double = 0.0
  val created: Long = 590L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0590, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0590:
  def create(name: String): C0590 = new C0590(590L, name, Map.empty, None)
