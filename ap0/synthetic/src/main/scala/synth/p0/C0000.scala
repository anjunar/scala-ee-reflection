package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0000", weight = 0)
class C0000(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0000]:
  var score: Double = 0.0
  val created: Long = 0L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0000, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0000:
  def create(name: String): C0000 = new C0000(0L, name, Map.empty, None)
