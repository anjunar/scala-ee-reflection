package synth.p0

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0050", weight = 50)
class C0050(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0049]) extends Base[Long](id) with Repo[C0050]:
  var score: Double = 0.0
  val created: Long = 50L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0050, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0050:
  def create(name: String): C0050 = new C0050(50L, name, Map.empty, None)
