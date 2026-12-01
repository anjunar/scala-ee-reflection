package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0380", weight = 380)
class C0380(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0379]) extends Base[Long](id) with Repo[C0380]:
  var score: Double = 0.0
  val created: Long = 380L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0380, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0380:
  def create(name: String): C0380 = new C0380(380L, name, Map.empty, None)
