package synth.p6

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0640", weight = 640)
class C0640(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0639]) extends Base[Long](id) with Repo[C0640]:
  var score: Double = 0.0
  val created: Long = 640L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0640, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0640:
  def create(name: String): C0640 = new C0640(640L, name, Map.empty, None)
