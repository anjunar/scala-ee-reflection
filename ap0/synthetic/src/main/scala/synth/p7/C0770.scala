package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0770", weight = 770)
class C0770(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0769]) extends Base[Long](id) with Repo[C0770]:
  var score: Double = 0.0
  val created: Long = 770L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0770, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0770:
  def create(name: String): C0770 = new C0770(770L, name, Map.empty, None)
