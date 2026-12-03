package m1r
final class TProxyLazy(target: () => T) extends T:
  override lazy val v: Int = target().v
  def w: String = target().w
  def w_=(x: String): Unit = target().w = x
  def d: Int = target().d
