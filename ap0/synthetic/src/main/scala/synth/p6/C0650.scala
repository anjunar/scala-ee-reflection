package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0650", weight = 650)
class C0650(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0649]) extends Base[Long](id) with Repo[C0650]:
  var score: Double = 0.0
  val created: Long = 650L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0650, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0650:
  def create(name: String): C0650 = new C0650(650L, name, Map.empty, None)
