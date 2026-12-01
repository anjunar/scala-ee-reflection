package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0690", weight = 690)
class C0690(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0689]) extends Base[Long](id) with Repo[C0690]:
  var score: Double = 0.0
  val created: Long = 690L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0690, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0690:
  def create(name: String): C0690 = new C0690(690L, name, Map.empty, None)
