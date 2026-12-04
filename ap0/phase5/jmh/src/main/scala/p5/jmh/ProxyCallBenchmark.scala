package p5.jmh

import java.lang.reflect.{InvocationHandler, Method as JvmMethod, Proxy}
import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.{Member, Reflection}
import com.anjunar.scalaee.reflection.intercept.*
import com.acme.proxy.*

/** Phase 5 (14.4 "Proxy overhead", 11.8): one call of `Exotic.++(x: Int): Int` (one boxed argument, boxed result)
  * directly, through JDK proxies whose handler calls the target directly or through `Method.invoke` (the baselines of
  * 14.4; benchmark code may use reflection), and through the framework's proxy with 0, 1 and 3 pass-through
  * interceptors, with a fixed and with a contextual target (a target source that reads a volatile field). JMH forks
  * every benchmark into a JVM of its own, so every call site sees one handler. Run with `-prof gc` for the allocation
  * per call (`gc.alloc.rate.norm`).
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class ProxyCallBenchmark:

  var direct: Exotic        = null
  var jdkDirect: Exotic     = null
  var jdkReflective: Exotic = null
  var fixed0: Exotic        = null
  var fixed1: Exotic        = null
  var fixed3: Exotic        = null
  var context0: Exotic      = null
  var context1: Exotic      = null
  var context3: Exotic      = null
  var fixed3d: Exotic       = null
  var context3d: Exotic     = null
  var argument: Int         = 0

  @Setup
  def setup(): Unit =
    val factory = Reflection.registry.proxies
    val shape   = factory.shapeOf(Reflection.registry.find("com.acme.proxy.ExoticImpl").get).get
    val impl    = new ExoticImpl
    direct = impl
    jdkDirect = Proxy.newProxyInstance(classOf[Exotic].getClassLoader, Array[Class[?]](classOf[Exotic]), new DirectHandler(impl)).asInstanceOf[Exotic]
    jdkReflective = Proxy.newProxyInstance(classOf[Exotic].getClassLoader, Array[Class[?]](classOf[Exotic]), new ReflectiveHandler(impl)).asInstanceOf[Exotic]
    def chain(n: Int): Member => Seq[Interceptor] =
      val interceptors = Seq.fill[Interceptor](n)(new PassThrough)
      (_: Member) => interceptors
    val fixed      = TargetSource.fixed[AnyRef](impl)
    val contextual = new Contextual(impl)
    fixed0 = factory.newProxy(shape, fixed, chain(0)).asInstanceOf[Exotic]
    fixed1 = factory.newProxy(shape, fixed, chain(1)).asInstanceOf[Exotic]
    fixed3 = factory.newProxy(shape, fixed, chain(3)).asInstanceOf[Exotic]
    context0 = factory.newProxy(shape, contextual, chain(0)).asInstanceOf[Exotic]
    context1 = factory.newProxy(shape, contextual, chain(1)).asInstanceOf[Exotic]
    context3 = factory.newProxy(shape, contextual, chain(3)).asInstanceOf[Exotic]
    // Phase 6b: three interceptors of three classes, the chains CDI builds (gate, business chain, decorator); with one
    // class three times C2 does not inline its aroundInvoke a third time, whatever the context (ContextFormBenchmark).
    val distinct: Member => Seq[Interceptor] = { val i = Seq[Interceptor](new PassA, new PassB, new PassC); (_: Member) => i }
    fixed3d = factory.newProxy(shape, fixed, distinct).asInstanceOf[Exotic]
    context3d = factory.newProxy(shape, contextual, distinct).asInstanceOf[Exotic]

  @Benchmark def direct_call(): Int                  = { argument += 1; direct ++ argument }
  @Benchmark def jdk_proxy_direct_handler(): Int     = { argument += 1; jdkDirect ++ argument }
  @Benchmark def jdk_proxy_method_invoke(): Int      = { argument += 1; jdkReflective ++ argument }
  @Benchmark def proxy_fixed_0_interceptors(): Int   = { argument += 1; fixed0 ++ argument }
  @Benchmark def proxy_fixed_1_interceptor(): Int    = { argument += 1; fixed1 ++ argument }
  @Benchmark def proxy_fixed_3_interceptors(): Int   = { argument += 1; fixed3 ++ argument }
  @Benchmark def proxy_context_0_interceptors(): Int = { argument += 1; context0 ++ argument }
  @Benchmark def proxy_context_1_interceptor(): Int  = { argument += 1; context1 ++ argument }
  @Benchmark def proxy_context_3_interceptors(): Int = { argument += 1; context3 ++ argument }
  @Benchmark def proxy_fixed_3_distinct_interceptors(): Int   = { argument += 1; fixed3d ++ argument }
  @Benchmark def proxy_context_3_distinct_interceptors(): Int = { argument += 1; context3d ++ argument }

final class PassThrough extends Interceptor:
  def aroundInvoke(c: InvocationContext): Any = c.proceed()

/** A contextual target: resolved on every call, from a volatile field (a stand-in for a scope lookup). */
final class Contextual(initial: AnyRef) extends TargetSource[AnyRef]:
  @volatile var current: AnyRef = initial
  def target(): AnyRef          = current

/** The JDK's own share: a handler that calls the target directly. */
final class DirectHandler(target: Exotic) extends InvocationHandler:
  def invoke(proxy: AnyRef, m: JvmMethod, args: Array[AnyRef]): AnyRef =
    Integer.valueOf(target ++ args(0).asInstanceOf[Integer].intValue)

/** The baseline of 14.4: a handler that calls the target through `Method.invoke`. */
final class ReflectiveHandler(target: Exotic) extends InvocationHandler:
  def invoke(proxy: AnyRef, m: JvmMethod, args: Array[AnyRef]): AnyRef = m.invoke(target, args*)
