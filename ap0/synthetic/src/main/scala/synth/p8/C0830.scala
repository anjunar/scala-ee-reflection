package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0830", weight = 830)
class C0830(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0829]) extends Base[Long](id) with Repo[C0830]:
  var score: Double = 0.0
  val created: Long = 830L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0830, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0830:
  def create(name: String): C0830 = new C0830(830L, name, Map.empty, None)
