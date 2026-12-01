package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0440", weight = 440)
class C0440(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0439]) extends Base[Long](id) with Repo[C0440]:
  var score: Double = 0.0
  val created: Long = 440L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0440, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0440:
  def create(name: String): C0440 = new C0440(440L, name, Map.empty, None)
