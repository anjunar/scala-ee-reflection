package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0150", weight = 150)
class C0150(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0149]) extends Base[Long](id) with Repo[C0150]:
  var score: Double = 0.0
  val created: Long = 150L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0150, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0150:
  def create(name: String): C0150 = new C0150(150L, name, Map.empty, None)
