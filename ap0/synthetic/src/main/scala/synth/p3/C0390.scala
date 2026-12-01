package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0390", weight = 390)
class C0390(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0389]) extends Base[Long](id) with Repo[C0390]:
  var score: Double = 0.0
  val created: Long = 390L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0390, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0390:
  def create(name: String): C0390 = new C0390(390L, name, Map.empty, None)
