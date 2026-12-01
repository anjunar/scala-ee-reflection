package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0490", weight = 490)
class C0490(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0489]) extends Base[Long](id) with Repo[C0490]:
  var score: Double = 0.0
  val created: Long = 490L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0490, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0490:
  def create(name: String): C0490 = new C0490(490L, name, Map.empty, None)
