package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0460", weight = 460)
class C0460(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0459]) extends Base[Long](id) with Repo[C0460]:
  var score: Double = 0.0
  val created: Long = 460L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0460, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0460:
  def create(name: String): C0460 = new C0460(460L, name, Map.empty, None)
