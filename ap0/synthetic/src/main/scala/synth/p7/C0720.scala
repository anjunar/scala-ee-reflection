package synth.p7

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0720", weight = 720)
class C0720(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0719]) extends Base[Long](id) with Repo[C0720]:
  var score: Double = 0.0
  val created: Long = 720L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0720, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0720:
  def create(name: String): C0720 = new C0720(720L, name, Map.empty, None)
