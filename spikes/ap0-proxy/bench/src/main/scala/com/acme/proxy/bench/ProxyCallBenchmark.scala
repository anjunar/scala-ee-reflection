package com.acme.proxy.bench

import java.lang.reflect.{InvocationHandler, Method as JvmMethod, Proxy}
import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import anjunar.reflection.{Member, Reflection}
import anjunar.reflection.intercept.*
import anjunar.reflection.runtime.proxy.ProxyRuntime
import com.acme.proxy.*

/** Check 11 on HotSpot: cost of one call of `Exotic.++(x: Int): Int` (primitive argument and result) directly, through
  * a plain JDK proxy whose handler calls the target (the JDK's own share), and through the Anjunar proxy with 0 and 2
  * pass-through interceptors. JMH forks each benchmark into its own JVM, so every call site sees one handler type.
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class ProxyCallBenchmark:

  var direct: Exotic  = null
  var jdk: Exotic     = null
  var proxy0: Exotic  = null
  var proxy2: Exotic  = null
  var argument: Int   = 0

  @Setup
  def setup(): Unit =
    val factory = ProxyRuntime.factory(Reflection.registry)
    val shape   = factory.shapeOf(Reflection.registry.find("com.acme.proxy.ExoticImpl").get).get
    val impl    = new ExoticImpl
    direct = impl
    jdk = Proxy.newProxyInstance(classOf[Exotic].getClassLoader, Array[Class[?]](classOf[Exotic]), new TrivialHandler(impl)).asInstanceOf[Exotic]
    proxy0 = factory.newProxy(shape, TargetSource.fixed(impl), (_: Member) => Nil).asInstanceOf[Exotic]
    val two = Seq[Interceptor](new PassThrough, new PassThrough)
    proxy2 = factory.newProxy(shape, TargetSource.fixed(impl), (_: Member) => two).asInstanceOf[Exotic]

  @Benchmark
  def direct_call(): Int =
    argument += 1
    direct ++ argument

  @Benchmark
  def jdk_proxy_trivial_handler(): Int =
    argument += 1
    jdk ++ argument

  @Benchmark
  def anjunar_proxy_0_interceptors(): Int =
    argument += 1
    proxy0 ++ argument

  @Benchmark
  def anjunar_proxy_2_interceptors(): Int =
    argument += 1
    proxy2 ++ argument

final class PassThrough extends Interceptor:
  def aroundInvoke(c: InvocationContext): Any = c.proceed()

final class TrivialHandler(target: Exotic) extends InvocationHandler:
  def invoke(proxy: AnyRef, m: JvmMethod, args: Array[AnyRef]): AnyRef =
    Integer.valueOf(target ++ args(0).asInstanceOf[Integer].intValue)
