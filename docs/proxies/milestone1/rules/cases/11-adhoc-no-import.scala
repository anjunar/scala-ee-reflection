package m1r
final class CProxyAdhoc(target: () => C) extends C(0):
  override def m(): Int = target().m()
