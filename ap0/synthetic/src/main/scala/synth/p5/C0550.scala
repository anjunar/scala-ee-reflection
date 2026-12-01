package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0550", weight = 550)
class C0550(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0549]) extends Base[Long](id) with Repo[C0550]:
  var score: Double = 0.0
  val created: Long = 550L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0550, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0550:
  def create(name: String): C0550 = new C0550(550L, name, Map.empty, None)
