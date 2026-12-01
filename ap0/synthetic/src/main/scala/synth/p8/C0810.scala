package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0810", weight = 810)
class C0810(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0809]) extends Base[Long](id) with Repo[C0810]:
  var score: Double = 0.0
  val created: Long = 810L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0810, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0810:
  def create(name: String): C0810 = new C0810(810L, name, Map.empty, None)
