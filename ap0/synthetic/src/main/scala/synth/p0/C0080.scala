package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0080", weight = 80)
class C0080(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0079]) extends Base[Long](id) with Repo[C0080]:
  var score: Double = 0.0
  val created: Long = 80L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0080, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0080:
  def create(name: String): C0080 = new C0080(80L, name, Map.empty, None)
