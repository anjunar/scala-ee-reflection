package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0210", weight = 210)
class C0210(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0209]) extends Base[Long](id) with Repo[C0210]:
  var score: Double = 0.0
  val created: Long = 210L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0210, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0210:
  def create(name: String): C0210 = new C0210(210L, name, Map.empty, None)
