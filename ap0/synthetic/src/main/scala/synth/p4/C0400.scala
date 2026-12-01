package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0400", weight = 400)
class C0400(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0400]:
  var score: Double = 0.0
  val created: Long = 400L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0400, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0400:
  def create(name: String): C0400 = new C0400(400L, name, Map.empty, None)
