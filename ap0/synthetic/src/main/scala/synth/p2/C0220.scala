package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0220", weight = 220)
class C0220(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0219]) extends Base[Long](id) with Repo[C0220]:
  var score: Double = 0.0
  val created: Long = 220L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0220, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0220:
  def create(name: String): C0220 = new C0220(220L, name, Map.empty, None)
