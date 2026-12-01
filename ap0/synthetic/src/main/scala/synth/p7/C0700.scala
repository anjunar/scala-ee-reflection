package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0700", weight = 700)
class C0700(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0700]:
  var score: Double = 0.0
  val created: Long = 700L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0700, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0700:
  def create(name: String): C0700 = new C0700(700L, name, Map.empty, None)
