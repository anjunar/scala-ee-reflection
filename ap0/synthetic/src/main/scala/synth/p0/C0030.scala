package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0030", weight = 30)
class C0030(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0029]) extends Base[Long](id) with Repo[C0030]:
  var score: Double = 0.0
  val created: Long = 30L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0030, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0030:
  def create(name: String): C0030 = new C0030(30L, name, Map.empty, None)
