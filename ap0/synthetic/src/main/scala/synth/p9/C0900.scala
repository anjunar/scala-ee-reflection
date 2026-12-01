package synth.p9

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0900", weight = 900)
class C0900(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0900]:
  var score: Double = 0.0
  val created: Long = 900L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0900, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0900:
  def create(name: String): C0900 = new C0900(900L, name, Map.empty, None)
