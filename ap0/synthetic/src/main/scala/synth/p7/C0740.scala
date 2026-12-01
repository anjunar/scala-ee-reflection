package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0740", weight = 740)
class C0740(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0739]) extends Base[Long](id) with Repo[C0740]:
  var score: Double = 0.0
  val created: Long = 740L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0740, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0740:
  def create(name: String): C0740 = new C0740(740L, name, Map.empty, None)
