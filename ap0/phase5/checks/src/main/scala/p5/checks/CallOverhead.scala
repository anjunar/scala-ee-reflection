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
  * with its range. The loop's own cost is included in every row. Generated proxies, milestone 6: also the class proxies,
  * `Tariff.price(Int): Long` directly, through the intercepted subclass (S4) and through the delegating class proxy (S5),
  * with 0, 1 and 3 interceptors. In a native image the JDK proxy needs a registration, which the harness supplies
  * (project/Phase5.scala); the suite's own image has none. Phase 6b: the three interceptors also as three different
  * classes (`distinct`), as CDI's chains are; three of one class are `3 interceptors`.
  */
object CallOverhead:

  final val Calls  = 20000000
  final val Rounds = 7
  final val Warmup = 2

  private final class Pass extends Interceptor:
    def aroundInvoke(c: InvocationContext): Any = c.proceed()
  private final class PassA extends Interceptor:
    def aroundInvoke(c: InvocationContext): Any = c.proceed()
  private final class PassB extends Interceptor:
    def aroundInvoke(c: InvocationContext): Any = c.proceed()
  private final class PassC extends Interceptor:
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
  def loop8(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }
  def loop9(x: Exotic): Long = { var s = 0L; var i = 0; while i < Calls do { s += x ++ i; i += 1 }; s }

  // Generated proxies, milestone 6: class proxies, method `Tariff.price(units: Int): Long`. One loop per variant.
  def classLoop0(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop1(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop2(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop3(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop4(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop5(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop6(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop7(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }
  def classLoop8(x: Tariff): Long = { var s = 0L; var i = 0; while i < Calls do { s += x.price(i); i += 1 }; s }

  /** Rounds of `loops` over `variants`: ns per call, per variant and round; every variant's checksum must agree. */
  private def measure[A](variants: Array[(String, A)], loop: (Int, A) => Long): Array[Array[Double]] =
    val results = Array.ofDim[Double](variants.length, Rounds)
    var check   = 0L
    var r       = 0
    while r < Rounds do
      var v = 0
      while v < variants.length do
        val t0 = System.nanoTime()
        val s  = loop(v, variants(v)._2)
        results(v)(r) = (System.nanoTime() - t0).toDouble / Calls
        if check == 0 then check = s else if check != s then throw new AssertionError("variants disagree: " + variants(v)._1)
        v += 1
      r += 1
    println("checksum " + check)
    results

  private def report(variants: Array[? <: (String, ?)], results: Array[Array[Double]]): Unit =
    var v = 0
    while v < variants.length do
      val measured = results(v).drop(Warmup).sorted
      println(String.format(Locale.ROOT, "  %-34s %6.2f  [%6.2f, %6.2f]", variants(v)._1, java.lang.Double.valueOf(measured(measured.length / 2)), java.lang.Double.valueOf(measured.head), java.lang.Double.valueOf(measured.last)))
      v += 1

  def main(args: Array[String]): Unit =
    val factory    = Reflection.registry.proxies
    val shape      = factory.shapeOf(Reflection.registry.find("com.acme.proxy.ExoticImpl").get).get
    val impl       = new ExoticImpl
    val fixed      = TargetSource.fixed[AnyRef](impl)
    val contextual = new Contextual(impl)
    def chain(n: Int): Member => Seq[Interceptor] =
      val interceptors = Seq.fill[Interceptor](n)(new Pass)
      (_: Member) => interceptors
    val distinct: Member => Seq[Interceptor] =
      val interceptors = Seq[Interceptor](new PassA, new PassB, new PassC)
      (_: Member) => interceptors
    val variants: Array[(String, Exotic)] = Array(
      "direct"                          -> impl,
      "jdk proxy, direct handler"       -> Proxy.newProxyInstance(classOf[Exotic].getClassLoader, Array[Class[?]](classOf[Exotic]), new Trivial(impl)).asInstanceOf[Exotic],
      "proxy, fixed, 0 interceptors"    -> factory.newProxy(shape, fixed, chain(0)).asInstanceOf[Exotic],
      "proxy, fixed, 1 interceptor"     -> factory.newProxy(shape, fixed, chain(1)).asInstanceOf[Exotic],
      "proxy, fixed, 3 interceptors"    -> factory.newProxy(shape, fixed, chain(3)).asInstanceOf[Exotic],
      "proxy, context, 0 interceptors"  -> factory.newProxy(shape, contextual, chain(0)).asInstanceOf[Exotic],
      "proxy, context, 1 interceptor"   -> factory.newProxy(shape, contextual, chain(1)).asInstanceOf[Exotic],
      "proxy, context, 3 interceptors"  -> factory.newProxy(shape, contextual, chain(3)).asInstanceOf[Exotic],
      "proxy, fixed, 3 distinct"        -> factory.newProxy(shape, fixed, distinct).asInstanceOf[Exotic],
      "proxy, context, 3 distinct"      -> factory.newProxy(shape, contextual, distinct).asInstanceOf[Exotic]
    )
    println("platform: " + (if System.getProperty("org.graalvm.nativeimage.imagecode") != null then "native image" else "JVM " + System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version")))
    val results = measure[Exotic](variants, (v, x) =>
      v match
        case 0 => loop0(x)
        case 1 => loop1(x)
        case 2 => loop2(x)
        case 3 => loop3(x)
        case 4 => loop4(x)
        case 5 => loop5(x)
        case 6 => loop6(x)
        case 7 => loop7(x)
        case 8 => loop8(x)
        case _ => loop9(x)
    )
    println("method Exotic.++(Int): Int, " + Calls + " calls per round, " + Rounds + " rounds, first " + Warmup + " warm-up; ns per call: median [min, max] of the measured rounds, loop included")
    report(variants, results)

    // Class proxies (generated proxies, milestone 6): the intercepted subclass (S4) is the instance; the delegating
    // class proxy (S5) delegates to a fixed target.
    val tariff      = Reflection.registry.find("com.acme.proxy.Tariff").get.asInstanceOf[com.anjunar.scalaee.reflection.ClassDescriptor[Tariff]]
    val tariffShape = factory.classShape(tariff).fold(r => throw new AssertionError(r), identity)
    def intercepted(n: Int): Tariff = factory.newIntercepted(tariff, Seq(3L, "t"), chain(n))
    def delegating(n: Int): Tariff  = factory.newProxy(tariffShape, TargetSource.fixed[AnyRef](new Tariff(3L, "t")), chain(n)).asInstanceOf[Tariff]
    val classVariants: Array[(String, Tariff)] = Array(
      "class, direct"                   -> new Tariff(3L, "t"),
      "S4 intercepted, 0 interceptors"  -> intercepted(0),
      "S4 intercepted, 1 interceptor"   -> intercepted(1),
      "S4 intercepted, 3 interceptors"  -> intercepted(3),
      "S5 delegating, 0 interceptors"   -> delegating(0),
      "S5 delegating, 1 interceptor"    -> delegating(1),
      "S5 delegating, 3 interceptors"   -> delegating(3),
      "S4 intercepted, 3 distinct"      -> factory.newIntercepted(tariff, Seq(3L, "t"), distinct),
      "S5 delegating, 3 distinct"       -> factory.newProxy(tariffShape, TargetSource.fixed[AnyRef](new Tariff(3L, "t")), distinct).asInstanceOf[Tariff]
    )
    val classResults = measure[Tariff](classVariants, (v, x) =>
      v match
        case 0 => classLoop0(x)
        case 1 => classLoop1(x)
        case 2 => classLoop2(x)
        case 3 => classLoop3(x)
        case 4 => classLoop4(x)
        case 5 => classLoop5(x)
        case 6 => classLoop6(x)
        case 7 => classLoop7(x)
        case _ => classLoop8(x)
    )
    println("method Tariff.price(Int): Long, the same rounds")
    report(classVariants, classResults)
