package m1m
object Main:
  def main(args: Array[String]): Unit =
    val impl = new Impl(1)
    var current: T = impl
    val p = StableProxy.make(() => current)
    println("v=" + p.v + " d=" + p.d)
    current = new Impl(2)
    println("v=" + p.v + " d=" + p.d + " (after switching the target)")
