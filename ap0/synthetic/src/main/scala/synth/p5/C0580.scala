package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0580", weight = 580)
class C0580(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0579]) extends Base[Long](id) with Repo[C0580]:
  var score: Double = 0.0
  val created: Long = 580L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0580, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0580:
  def create(name: String): C0580 = new C0580(580L, name, Map.empty, None)
