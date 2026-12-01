package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0890", weight = 890)
class C0890(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0889]) extends Base[Long](id) with Repo[C0890]:
  var score: Double = 0.0
  val created: Long = 890L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0890, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0890:
  def create(name: String): C0890 = new C0890(890L, name, Map.empty, None)
