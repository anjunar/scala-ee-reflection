package m1r
// abstract var implemented by a getter/setter pair; abstract val implemented by a val read at construction
final class TProxyVal(target: () => T) extends T:
  val v: Int = 0
  def w: String = target().w
  def w_=(x: String): Unit = target().w = x
  def d: Int = target().d
