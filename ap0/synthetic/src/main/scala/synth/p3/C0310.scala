package synth.p3

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0310", weight = 310)
class C0310(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0309]) extends Base[Long](id) with Repo[C0310]:
  var score: Double = 0.0
  val created: Long = 310L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0310, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0310:
  def create(name: String): C0310 = new C0310(310L, name, Map.empty, None)
