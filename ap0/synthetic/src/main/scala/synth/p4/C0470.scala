package synth.p4

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0470", weight = 470)
class C0470(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0469]) extends Base[Long](id) with Repo[C0470]:
  var score: Double = 0.0
  val created: Long = 470L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0470, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0470:
  def create(name: String): C0470 = new C0470(470L, name, Map.empty, None)
