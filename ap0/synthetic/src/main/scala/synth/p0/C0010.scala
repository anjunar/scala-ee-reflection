package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0010", weight = 10)
class C0010(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0009]) extends Base[Long](id) with Repo[C0010]:
  var score: Double = 0.0
  val created: Long = 10L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0010, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0010:
  def create(name: String): C0010 = new C0010(10L, name, Map.empty, None)
