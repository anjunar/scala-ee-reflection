package m1r
final class OpProxy(target: () => Op) extends Op(0):
  override def m(): Int = target().m()
