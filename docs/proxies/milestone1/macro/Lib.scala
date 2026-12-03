package m1m
trait T:
  val v: Int
  def d: Int
final class Impl(var n: Int) extends T:
  val v: Int = n
  def d: Int = n * 10
