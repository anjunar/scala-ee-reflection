package synth.p5

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0570", weight = 570)
class C0570(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0569]) extends Base[Long](id) with Repo[C0570]:
  var score: Double = 0.0
  val created: Long = 570L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0570, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0570:
  def create(name: String): C0570 = new C0570(570L, name, Map.empty, None)
