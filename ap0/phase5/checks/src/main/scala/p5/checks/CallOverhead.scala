package p5.checks

import java.lang.reflect.{InvocationHandler, Method as JvmMethod, Proxy}
import java.util.Locale

import com.anjunar.scalaee.reflection.{Member, Reflection}
import com.anjunar.scalaee.reflection.intercept.*
import com.acme.proxy.*

/** Phase 5 (14.4 "Proxy overhead", 11.8): the per-call cost without JMH, a loop harness for the native image and, as a
  * cross-check, the JVM. Method `Exotic.++(x: Int): Int`. Variants: the direct call; a JDK proxy whose handler calls the
  * target directly (the JDK's own cost); the framework's proxy with 0, 1 and 3 pass-through interceptors, with a fixed
  * target and with a contextual one (a target source reading a volatile field). Each variant has its own loop method,
  * so every call site stays monomorphic. 7 rounds of 20 million calls, the first 2 warm-up; the median of the other 5,
  * with its range. The loop's own cost is included in every row.
  */
object CallOverhead:

  final val Calls  = 20000000
  final val Rounds = 7
  final val Warmup = 2

  private final class Pass extends Interceptor:
    def aroundInvoke(c: InvocationContext): Any = c.proceed()

  private final class Contextual(initial: AnyRef) extends TargetSource[AnyRef]:
    @volatile var current: AnyRef = initial
    def target(): AnyRef          = current

  private final class Trivial(target: Exotic) extends InvocationHandler:
    def invoke(proxy: AnyRef, m: JvmMethod, args: Array[AnyRef]): AnyRef =
      Integer.valueOf(target ++ args(0).asInstanceOf[Integer].intValue)

  // One loop per variant: every call site sees one receiver class.
  def loop0(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop1(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop2(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop3(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop4(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop5(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop6(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop7(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }

  def main(args: Array[String]): Unit =
    val factory    = Reflection.registry.proxies
    val shape      = factory.shapeOf(Reflection.registry.find("com.acme.proxy.ExoticImpl").get).get
    val impl       = new ExoticImpl
    val fixed      = TargetSource.fixed[AnyRef](impl)
    val contextual = new Contextual(impl)
    def chain(n: Int): Member => Seq[Interceptor] =
      val interceptors = Seq.fill[Interceptor](n)(new Pass)
      (_: Member) => interceptors
    val variants: Array[(String, Exotic)] = Array(
      "direct"                          -> impl,
      "jdk proxy, direct handler"       -> Proxy.newProxyInstance(classOf[Exotic].getClassLoader, Array[Class[?]](classOf[Exotic]), new Trivial(impl)).asInstanceOf[Exotic],
      "proxy, fixed, 0 interceptors"    -> factory.newProxy(shape, fixed, chain(0)).asInstanceOf[Exotic],
      "proxy, fixed, 1 interceptor"     -> factory.newProxy(shape, fixed, chain(1)).asInstanceOf[Exotic],
      "proxy, fixed, 3 interceptors"    -> factory.newProxy(shape, fixed, chain(3)).asInstanceOf[Exotic],
      "proxy, context, 0 interceptors"  -> factory.newProxy(shape, contextual, chain(0)).asInstanceOf[Exotic],
      "proxy, context, 1 interceptor"   -> factory.newProxy(shape, contextual, chain(1)).asInstanceOf[Exotic],
      "proxy, context, 3 interceptors"  -> factory.newProxy(shape, contextual, chain(3)).asInstanceOf[Exotic]
    )
    val results = Array.ofDim[Double](variants.length, Rounds)
    var check   = 0L
    var r       = 0
    while r < Rounds do
      var v = 0
      while v < variants.length do
        val x  = variants(v)._2
        val t0 = System.nanoTime()
        val s = v match
          case 0 => loop0(x)
          case 1 => loop1(x)
          case 2 => loop2(x)
          case 3 => loop3(x)
          case 4 => loop4(x)
          case 5 => loop5(x)
          case 6 => loop6(x)
          case _ => loop7(x)
        results(v)(r) = (System.nanoTime() - t0).toDouble / Calls
        if check == 0 then check = s else if check != s then throw new AssertionError("variants disagree")
        v += 1
      r += 1

    println("platform: " + (if System.getProperty("org.graalvm.nativeimage.imagecode") != null then "native image" else "JVM " + System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version")))
    println("method Exotic.++(Int): Int, " + Calls + " calls per round, " + Rounds + " rounds, first " + Warmup + " warm-up; ns per call: median [min, max] of the measured rounds, loop included")
    var v = 0
    while v < variants.length do
      val measured = results(v).drop(Warmup).sorted
      println(String.format(Locale.ROOT, "  %-34s %6.2f  [%6.2f, %6.2f]", variants(v)._1, java.lang.Double.valueOf(measured(measured.length / 2)), java.lang.Double.valueOf(measured.head), java.lang.Double.valueOf(measured.last)))
      v += 1
    println("checksum " + check)
