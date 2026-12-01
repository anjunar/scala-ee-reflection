package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0110", weight = 110)
class C0110(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0109]) extends Base[Long](id) with Repo[C0110]:
  var score: Double = 0.0
  val created: Long = 110L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0110, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0110:
  def create(name: String): C0110 = new C0110(110L, name, Map.empty, None)
