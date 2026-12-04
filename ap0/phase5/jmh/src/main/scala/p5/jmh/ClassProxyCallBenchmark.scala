package p5.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.{ClassDescriptor, Member, Reflection}
import com.anjunar.scalaee.reflection.intercept.*
import com.acme.proxy.Tariff

/** Generated proxies, milestone 6 (14.4 "Proxy overhead", 11.8): one call of `Tariff.price(units: Int): Long` (one
  * boxed argument, boxed result) directly, through the intercepted subclass (S4, the proxy is the instance) and through
  * the delegating class proxy (S5, fixed target), each with 0, 1 and 3 pass-through interceptors. Settings and
  * `-prof gc` as [[ProxyCallBenchmark]].
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class ClassProxyCallBenchmark:

  var direct: Tariff       = null
  var intercepted0: Tariff = null
  var intercepted1: Tariff = null
  var intercepted3: Tariff = null
  var delegating0: Tariff  = null
  var delegating1: Tariff  = null
  var delegating3: Tariff  = null
  var intercepted3d: Tariff = null
  var delegating3d: Tariff  = null
  var argument: Int        = 0

  @Setup
  def setup(): Unit =
    val factory = Reflection.registry.proxies
    val tariff  = Reflection.registry.find("com.acme.proxy.Tariff").get.asInstanceOf[ClassDescriptor[Tariff]]
    val shape   = factory.classShape(tariff).fold(r => throw new AssertionError(r), identity)
    def chain(n: Int): Member => Seq[Interceptor] =
      val interceptors = Seq.fill[Interceptor](n)(new PassThrough)
      (_: Member) => interceptors
    def delegating(n: Int): Tariff = factory.newProxy(shape, TargetSource.fixed[AnyRef](new Tariff(3L, "t")), chain(n)).asInstanceOf[Tariff]
    direct = new Tariff(3L, "t")
    intercepted0 = factory.newIntercepted(tariff, Seq(3L, "t"), chain(0))
    intercepted1 = factory.newIntercepted(tariff, Seq(3L, "t"), chain(1))
    intercepted3 = factory.newIntercepted(tariff, Seq(3L, "t"), chain(3))
    delegating0 = delegating(0)
    delegating1 = delegating(1)
    delegating3 = delegating(3)
    // Phase 6b: three interceptors of three classes (ProxyCallBenchmark).
    val distinct: Member => Seq[Interceptor] = { val i = Seq[Interceptor](new PassA, new PassB, new PassC); (_: Member) => i }
    intercepted3d = factory.newIntercepted(tariff, Seq(3L, "t"), distinct)
    delegating3d = factory.newProxy(shape, TargetSource.fixed[AnyRef](new Tariff(3L, "t")), distinct).asInstanceOf[Tariff]

  @Benchmark def class_direct_call(): Long             = { argument += 1; direct.price(argument) }
  @Benchmark def s4_intercepted_0_interceptors(): Long = { argument += 1; intercepted0.price(argument) }
  @Benchmark def s4_intercepted_1_interceptor(): Long  = { argument += 1; intercepted1.price(argument) }
  @Benchmark def s4_intercepted_3_interceptors(): Long = { argument += 1; intercepted3.price(argument) }
  @Benchmark def s5_delegating_0_interceptors(): Long  = { argument += 1; delegating0.price(argument) }
  @Benchmark def s5_delegating_1_interceptor(): Long   = { argument += 1; delegating1.price(argument) }
  @Benchmark def s5_delegating_3_interceptors(): Long  = { argument += 1; delegating3.price(argument) }
  @Benchmark def s4_intercepted_3_distinct_interceptors(): Long = { argument += 1; intercepted3d.price(argument) }
  @Benchmark def s5_delegating_3_distinct_interceptors(): Long  = { argument += 1; delegating3d.price(argument) }
