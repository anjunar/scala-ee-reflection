package synth.p9

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0920", weight = 920)
class C0920(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0919]) extends Base[Long](id) with Repo[C0920]:
  var score: Double = 0.0
  val created: Long = 920L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0920, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0920:
  def create(name: String): C0920 = new C0920(920L, name, Map.empty, None)
