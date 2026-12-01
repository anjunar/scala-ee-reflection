package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0630", weight = 630)
class C0630(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0629]) extends Base[Long](id) with Repo[C0630]:
  var score: Double = 0.0
  val created: Long = 630L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0630, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0630:
  def create(name: String): C0630 = new C0630(630L, name, Map.empty, None)
