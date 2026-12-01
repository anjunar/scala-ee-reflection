package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0800", weight = 800)
class C0800(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[synth.base.Base[Long]]) extends Base[Long](id) with Repo[C0800]:
  var score: Double = 0.0
  val created: Long = 800L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0800, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0800:
  def create(name: String): C0800 = new C0800(800L, name, Map.empty, None)
