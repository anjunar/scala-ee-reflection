package fx.ctors

class Primary(val a: Int, val b: String)

class Secondary(val a: Int, val b: String):
  def this(a: Int) = this(a, "default")
  def this() = this(0)

class PrivateCtor private (val a: Int)
object PrivateCtor:
  def of(a: Int): PrivateCtor = new PrivateCtor(a)

class ProtectedCtor protected (val a: Int)

class QualifiedCtor private[ctors] (val a: Int)

class Empty

abstract class Abstract(val x: Int)

object Holder:
  class NestedCtor(val n: Int)
  class NestedWithDefault(val n: Int = 5)

class Outer2(val o: Int):
  class InnerCtor(val i: Int):
    def total: Int = o + i
  class InnerUnused(val i: Int)
  final class InnerFinalUnused(val i: Int)
  final class InnerFinalUsed(val i: Int):
    def total: Int = o + i
