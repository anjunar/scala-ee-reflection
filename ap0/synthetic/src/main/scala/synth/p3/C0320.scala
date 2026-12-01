package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0320", weight = 320)
class C0320(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0319]) extends Base[Long](id) with Repo[C0320]:
  var score: Double = 0.0
  val created: Long = 320L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0320, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0320:
  def create(name: String): C0320 = new C0320(320L, name, Map.empty, None)
