package synth.p2

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0200", weight = 200)
class C0200(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0200]:
  var score: Double = 0.0
  val created: Long = 200L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0200, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0200:
  def create(name: String): C0200 = new C0200(200L, name, Map.empty, None)
