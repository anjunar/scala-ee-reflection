package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0350", weight = 350)
class C0350(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0349]) extends Base[Long](id) with Repo[C0350]:
  var score: Double = 0.0
  val created: Long = 350L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0350, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0350:
  def create(name: String): C0350 = new C0350(350L, name, Map.empty, None)
