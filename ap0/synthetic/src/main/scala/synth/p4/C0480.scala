package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0480", weight = 480)
class C0480(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0479]) extends Base[Long](id) with Repo[C0480]:
  var score: Double = 0.0
  val created: Long = 480L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0480, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0480:
  def create(name: String): C0480 = new C0480(480L, name, Map.empty, None)
