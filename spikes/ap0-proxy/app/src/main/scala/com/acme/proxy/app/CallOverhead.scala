package com.acme.proxy.app

import java.lang.reflect.{InvocationHandler, Method as JvmMethod, Proxy}
import java.util.Locale

import anjunar.reflection.{Member, Reflection}
import anjunar.reflection.intercept.*
import anjunar.reflection.runtime.proxy.ProxyRuntime
import com.acme.proxy.*

/** Check 11, per-call overhead without JMH: a loop harness for the native image (and, as a cross-check, the JVM).
  *
  * Method `Exotic.++(x: Int): Int` (primitive argument and result, so the JDK proxy boxes both ways). Variants: direct
  * call on the implementation; a plain JDK proxy whose handler calls the target directly (the JDK's own cost); the
  * Anjunar proxy with 0 and with 2 pass-through interceptors. Each variant has its own loop method so every call site
  * stays monomorphic. 7 rounds of 20 million calls; the first 2 rounds are warm-up; the median of the other 5 is
  * reported.
  */
object CallOverhead:

  final val Calls  = 20000000
  final val Rounds = 7
  final val Warmup = 2

  private final class Pass extends Interceptor:
    def aroundInvoke(c: InvocationContext): Any = c.proceed()

  private final class Trivial(target: Exotic) extends InvocationHandler:
    def invoke(proxy: AnyRef, m: JvmMethod, args: Array[AnyRef]): AnyRef =
      Integer.valueOf(target ++ args(0).asInstanceOf[Integer].intValue)

  def loopDirect(x: Exotic): Long =
    var sum = 0L
    var i   = 0
    while i < Calls do
      sum += x ++ i
      i += 1
    sum

  def loopJdk(x: Exotic): Long =
    var sum = 0L
    var i   = 0
    while i < Calls do
      sum += x ++ i
      i += 1
    sum

  def loopProxy0(x: Exotic): Long =
    var sum = 0L
    var i   = 0
    while i < Calls do
      sum += x ++ i
      i += 1
    sum

  def loopProxy2(x: Exotic): Long =
    var sum = 0L
    var i   = 0
    while i < Calls do
      sum += x ++ i
      i += 1
    sum

  def main(args: Array[String]): Unit =
    val factory = ProxyRuntime.factory(Reflection.registry)
    val shape   = factory.shapeOf(Reflection.registry.find("com.acme.proxy.ExoticImpl").get).get
    val impl    = new ExoticImpl
    val direct  = impl: Exotic
    val jdk     = Proxy.newProxyInstance(classOf[Exotic].getClassLoader, Array[Class[?]](classOf[Exotic]), new Trivial(impl)).asInstanceOf[Exotic]
    val p0      = factory.newProxy(shape, TargetSource.fixed(impl), (_: Member) => Nil).asInstanceOf[Exotic]
    val two     = Seq[Interceptor](new Pass, new Pass)
    val p2      = factory.newProxy(shape, TargetSource.fixed(impl), (_: Member) => two).asInstanceOf[Exotic]

    val names   = Array("direct", "jdk proxy, trivial handler", "anjunar proxy, 0 interceptors", "anjunar proxy, 2 interceptors")
    val results = Array.ofDim[Double](names.length, Rounds)
    var check   = 0L
    var r       = 0
    while r < Rounds do
      var v = 0
      while v < names.length do
        val t0 = System.nanoTime()
        val s = v match
          case 0 => loopDirect(direct)
          case 1 => loopJdk(jdk)
          case 2 => loopProxy0(p0)
          case _ => loopProxy2(p2)
        results(v)(r) = (System.nanoTime() - t0).toDouble / Calls
        if check == 0 then check = s else if check != s then throw new AssertionError("variants disagree")
        v += 1
      r += 1

    println("platform: " + (if System.getProperty("org.graalvm.nativeimage.imagecode") != null then "native image" else "JVM " + System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version")))
    println("method Exotic.++(Int): Int, " + Calls + " calls per round, " + Rounds + " rounds, first " + Warmup + " warm-up; ns per call: median [min, max] of the measured rounds")
    var v = 0
    while v < names.length do
      val measured = results(v).drop(Warmup).sorted
      println(String.format(Locale.ROOT, "  %-32s %6.2f  [%6.2f, %6.2f]", names(v), java.lang.Double.valueOf(measured(measured.length / 2)), java.lang.Double.valueOf(measured.head), java.lang.Double.valueOf(measured.last)))
      v += 1
    println("checksum " + check)
