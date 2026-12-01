package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0450", weight = 450)
class C0450(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0449]) extends Base[Long](id) with Repo[C0450]:
  var score: Double = 0.0
  val created: Long = 450L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0450, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0450:
  def create(name: String): C0450 = new C0450(450L, name, Map.empty, None)
