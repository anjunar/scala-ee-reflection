package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0280", weight = 280)
class C0280(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0279]) extends Base[Long](id) with Repo[C0280]:
  var score: Double = 0.0
  val created: Long = 280L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0280, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0280:
  def create(name: String): C0280 = new C0280(280L, name, Map.empty, None)
