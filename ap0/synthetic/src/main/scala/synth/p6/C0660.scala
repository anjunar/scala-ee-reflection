package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0660", weight = 660)
class C0660(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0659]) extends Base[Long](id) with Repo[C0660]:
  var score: Double = 0.0
  val created: Long = 660L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0660, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0660:
  def create(name: String): C0660 = new C0660(660L, name, Map.empty, None)
