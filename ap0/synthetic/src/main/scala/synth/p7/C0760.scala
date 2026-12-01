package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0760", weight = 760)
class C0760(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0759]) extends Base[Long](id) with Repo[C0760]:
  var score: Double = 0.0
  val created: Long = 760L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0760, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0760:
  def create(name: String): C0760 = new C0760(760L, name, Map.empty, None)
