package perf.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.*

/** Phase 6b, 14.4 "Not measured yet: … the error path": what a rejected call costs, through the descriptor and through
  * `Method.invoke` (held as a constant, [[Handles]]), on `ext.Target.one(Int)`. Each benchmark makes the call, catches
  * the exception and returns it, so that the JIT keeps its construction. The descriptor throws its own exceptions
  * (`ArgumentTypeException`, `ArgumentCountException`, with the stack trace a `RuntimeException` fills); the JDK throws
  * `IllegalArgumentException`. Run with `-prof gc`.
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class ErrorPathBenchmark:

  var one: Method[Any]           = null
  var instance: ext.Target       = null
  var counter: perf.Counter      = null
  var i7: AnyRef                 = null
  var text: AnyRef               = "x"
  var oneArgs: Array[AnyRef]     = null
  var textArgs: Array[AnyRef]    = null
  var noArgs: Array[AnyRef]      = null

  @Setup
  def setup(): Unit =
    val target = Reflection.registry.find("ext.Target").get.asInstanceOf[ClassDescriptor[Any]]
    one = target.methodsNamed("one").head
    instance = new ext.Target(1, "t")
    counter = new perf.Counter(1, 2L, "c")
    i7 = Integer.valueOf(7)
    oneArgs = Array[AnyRef](i7)
    textArgs = Array[AnyRef](text)
    noArgs = new Array[AnyRef](0)

  private inline def caught(inline call: Any): Throwable =
    try
      call
      throw new IllegalStateException("the call was not rejected")
    catch case e: (ReflectionException | IllegalArgumentException) => e

  // ---- an argument of the wrong class
  @Benchmark def wrongArgument_descriptor(): Throwable = caught(one.invoke(instance, text))
  @Benchmark def wrongArgument_reflect(): Throwable    = caught(Handles.TARGET_ONE_METHOD.invoke(instance, textArgs*))
  // ---- null for a primitive parameter
  @Benchmark def nullPrimitive_descriptor(): Throwable = caught(one.invoke(instance, null))
  // ---- a target of the wrong class
  @Benchmark def wrongTarget_descriptor(): Throwable   = caught(one.invoke(counter, i7))
  @Benchmark def wrongTarget_reflect(): Throwable      = caught(Handles.TARGET_ONE_METHOD.invoke(counter, oneArgs*))
  // ---- the wrong number of arguments
  @Benchmark def wrongArity_descriptor(): Throwable    = caught(one.invoke(instance))
  @Benchmark def wrongArity_reflect(): Throwable       = caught(Handles.TARGET_ONE_METHOD.invoke(instance, noArgs*))
