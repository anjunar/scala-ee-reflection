package m1r
final class CProxyVar(target: () => C) extends C(0):
  override def r: Int = target().r
