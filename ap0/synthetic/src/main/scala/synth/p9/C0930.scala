package synth.p9

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0930", weight = 930)
class C0930(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0929]) extends Base[Long](id) with Repo[C0930]:
  var score: Double = 0.0
  val created: Long = 930L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0930, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0930:
  def create(name: String): C0930 = new C0930(930L, name, Map.empty, None)
