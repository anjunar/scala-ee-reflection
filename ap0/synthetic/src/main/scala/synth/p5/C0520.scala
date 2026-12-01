package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0520", weight = 520)
class C0520(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0519]) extends Base[Long](id) with Repo[C0520]:
  var score: Double = 0.0
  val created: Long = 520L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0520, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0520:
  def create(name: String): C0520 = new C0520(520L, name, Map.empty, None)
