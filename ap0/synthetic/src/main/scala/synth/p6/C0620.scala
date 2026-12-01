package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0620", weight = 620)
class C0620(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0619]) extends Base[Long](id) with Repo[C0620]:
  var score: Double = 0.0
  val created: Long = 620L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0620, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0620:
  def create(name: String): C0620 = new C0620(620L, name, Map.empty, None)
