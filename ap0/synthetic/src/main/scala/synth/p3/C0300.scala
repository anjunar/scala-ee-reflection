package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0300", weight = 300)
class C0300(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0300]:
  var score: Double = 0.0
  val created: Long = 300L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0300, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0300:
  def create(name: String): C0300 = new C0300(300L, name, Map.empty, None)
