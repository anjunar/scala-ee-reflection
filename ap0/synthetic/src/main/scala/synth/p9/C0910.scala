package synth.p9

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0910", weight = 910)
class C0910(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0909]) extends Base[Long](id) with Repo[C0910]:
  var score: Double = 0.0
  val created: Long = 910L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0910, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0910:
  def create(name: String): C0910 = new C0910(910L, name, Map.empty, None)
