package fx.nesting

object Outer:
  class Inner(val x: Int):
    def twice: Int = x * 2
  object Deep:
    class Deeper(val s: String)
    object Deepest:
      def ping: String = "pong"
  case class Pair(a: Int, b: Int)
  def make(i: Int): Inner = Inner(i)
  def nested(i: Inner): Deep.Deeper = Deep.Deeper(i.x.toString)

class Host(val base: Int):
  class Member(val y: Int):
    def sum: Int = base + y
  final class Detached(val z: Int):
    def get: Int = z
  class Plain(val w: Int)
  def member(y: Int): Member = Member(y)
  object Local:
    def hi: String = "hi"

extension (s: String)
  def shout: String = s.toUpperCase
  def repeat(n: Int): String = s * n

def topLevel(x: Int): Int = x + 1
val topVal: String = "top"
var topVar: Int = 0

object Ext:
  extension (i: Int) def squared: Int = i * i
  extension [A](xs: List[A]) def second: A = xs(1)
  extension (m: fx.values.Meters) def half: fx.values.Meters = fx.values.Meters(m.value / 2)
