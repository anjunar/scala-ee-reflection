package m1r
final class KProxy(target: () => K) extends K(0):
  override def toString: String = target().toString
