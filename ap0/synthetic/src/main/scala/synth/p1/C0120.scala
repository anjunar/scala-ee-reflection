package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0120", weight = 120)
class C0120(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0119]) extends Base[Long](id) with Repo[C0120]:
  var score: Double = 0.0
  val created: Long = 120L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0120, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0120:
  def create(name: String): C0120 = new C0120(120L, name, Map.empty, None)
