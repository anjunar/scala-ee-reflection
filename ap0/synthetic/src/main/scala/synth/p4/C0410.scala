package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0410", weight = 410)
class C0410(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0409]) extends Base[Long](id) with Repo[C0410]:
  var score: Double = 0.0
  val created: Long = 410L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0410, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0410:
  def create(name: String): C0410 = new C0410(410L, name, Map.empty, None)
