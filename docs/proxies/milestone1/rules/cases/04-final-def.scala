package m1r
final class CProxyFinal(target: () => C) extends C(0):
  override def f(): Int = target().f()
