package m1r
class WithPrivate(x: Int):
  private def hidden(): Int = x
  private[m1r] def pkgPrivate(): Int = x + 1
  def callsHidden(): Int = hidden()
class ProtectedCtor protected (x: Int):
  def m(): Int = x
class ByNameRepeated(a: => Int, xs: String*)(using n: Int):
  def m(): Int = n
