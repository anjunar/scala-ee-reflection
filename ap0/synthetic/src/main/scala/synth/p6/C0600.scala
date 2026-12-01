package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0600", weight = 600)
class C0600(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0600]:
  var score: Double = 0.0
  val created: Long = 600L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0600, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0600:
  def create(name: String): C0600 = new C0600(600L, name, Map.empty, None)
