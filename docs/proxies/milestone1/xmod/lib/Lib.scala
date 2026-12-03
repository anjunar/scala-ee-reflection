package xlib
class QuietBase(val id: Int):
  def m(): Int = id
class LiteralBase(x: Int):
  private var n: Int = 0
  def m(): Int = n + x
class NoisyBase(x: Int):
  println("noisy " + x)
trait QuietTrait:
  def q(): Int = 1
trait LiteralTrait:
  val origin: String = "literal"
