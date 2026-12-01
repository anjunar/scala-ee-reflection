package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0360", weight = 360)
class C0360(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0359]) extends Base[Long](id) with Repo[C0360]:
  var score: Double = 0.0
  val created: Long = 360L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0360, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0360:
  def create(name: String): C0360 = new C0360(360L, name, Map.empty, None)
