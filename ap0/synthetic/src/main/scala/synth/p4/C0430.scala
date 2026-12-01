package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0430", weight = 430)
class C0430(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0429]) extends Base[Long](id) with Repo[C0430]:
  var score: Double = 0.0
  val created: Long = 430L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0430, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0430:
  def create(name: String): C0430 = new C0430(430L, name, Map.empty, None)
