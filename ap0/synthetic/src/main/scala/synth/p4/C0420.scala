package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0420", weight = 420)
class C0420(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0419]) extends Base[Long](id) with Repo[C0420]:
  var score: Double = 0.0
  val created: Long = 420L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0420, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0420:
  def create(name: String): C0420 = new C0420(420L, name, Map.empty, None)
