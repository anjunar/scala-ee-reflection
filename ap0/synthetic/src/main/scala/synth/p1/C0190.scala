package synth.p1

import synth.base.{Base, Repo, Tag}

@Tag(name = "c0190", weight = 190)
class C0190(id: Long, var name: String, val tags: Map[String, List[Int]], val prev: Option[C0189]) extends Base[Long](id) with Repo[C0190]:
  var score: Double = 0.0
  val created: Long = 190L
  def label: String = name + "#" + id
  def greet(prefix: String): String = prefix + " " + name
  def greet(times: Int): String = name * times
  def greet(prefix: String, times: Int): String = prefix + name * times
  def merge(other: C0190, weights: Seq[Double]): Double = score + other.score + weights.sum
  def pick[A](items: List[A], index: Int): Option[A] = items.lift(index)

object C0190:
  def create(name: String): C0190 = new C0190(190L, name, Map.empty, None)
