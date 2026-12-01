package synth.p8

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0880", weight = 880)
class C0880(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0879]) extends Base[Long](id) with Repo[C0880]:
  var score: Double = 0.0
  val created: Long = 880L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0880, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0880:
  def create(name: String): C0880 = new C0880(880L, name, Map.empty, None)
