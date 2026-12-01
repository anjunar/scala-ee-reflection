package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0100", weight = 100)
class C0100(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0100]:
  var score: Double = 0.0
  val created: Long = 100L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0100, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0100:
  def create(name: String): C0100 = new C0100(100L, name, Map.empty, None)
