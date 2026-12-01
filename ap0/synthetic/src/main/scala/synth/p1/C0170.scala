package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0170", weight = 170)
class C0170(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0169]) extends Base[Long](id) with Repo[C0170]:
  var score: Double = 0.0
  val created: Long = 170L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0170, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0170:
  def create(name: String): C0170 = new C0170(170L, name, Map.empty, None)
