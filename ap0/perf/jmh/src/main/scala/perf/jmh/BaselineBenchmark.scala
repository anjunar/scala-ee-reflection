package perf.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.*

/** Phase 6b, 14.4 rows "Constructor invocation", "Property access" and "Method invocation" (monomorphic): the public
  * descriptor API against its baselines, the direct call, `java.lang.reflect` (`Constructor.newInstance`,
  * `Method.invoke`) and `java.lang.invoke` (`MethodHandle`, `VarHandle`), each held as a constant ([[Handles]]). Workloads
  * as `ap0r.jmh.CallBenchmark` (E-29) on `ext.Target`, and primitive properties on `perf.Counter` (`count: Int`,
  * `total: Long`). Run with `-prof gc` for the allocation per operation. Arguments are boxed once in the setup, as a
  * caller that holds values of type `Any` has them; the JDK's reflective calls get the same boxes.
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class BaselineBenchmark:

  var ctor: Constructor[Any]                 = null
  var name: Property[Any, Any]               = null
  var count: Property[Any, Any]              = null
  var total: Property[Any, Any]              = null
  var zero: Method[Any]                      = null
  var one: Method[Any]                       = null
  var four: Method[Any]                      = null
  var instance: ext.Target                   = null
  var counter: perf.Counter                  = null
  var seed: Int                              = 7
  var str: String                            = "value"
  var i7: AnyRef                             = null
  var i1, i2, i3, i4: AnyRef                 = null
  var l9: AnyRef                             = null
  var noArgs: Array[AnyRef]                  = null
  var ctorArgs: Array[AnyRef]                = null
  var oneArgs: Array[AnyRef]                 = null
  var fourArgs: Array[AnyRef]                = null
  var nameArgs: Array[AnyRef]                = null
  var countArgs: Array[AnyRef]               = null

  @Setup
  def setup(): Unit =
    val registry = Reflection.registry
    val target   = registry.find("ext.Target").get.asInstanceOf[ClassDescriptor[Any]]
    ctor = target.primaryConstructor.get
    name = target.property("name").get.asInstanceOf[Property[Any, Any]]
    zero = target.methodsNamed("zero").head
    one = target.methodsNamed("one").head
    four = target.methodsNamed("four").head
    val c = registry.find("perf.Counter").get.asInstanceOf[ClassDescriptor[Any]]
    count = c.property("count").get.asInstanceOf[Property[Any, Any]]
    total = c.property("total").get.asInstanceOf[Property[Any, Any]]
    instance = new ext.Target(1, "t")
    counter = new perf.Counter(1, 2L, "c")
    i7 = Integer.valueOf(7); i1 = Integer.valueOf(1); i2 = Integer.valueOf(2); i3 = Integer.valueOf(3); i4 = Integer.valueOf(4)
    l9 = java.lang.Long.valueOf(9L)
    noArgs = new Array[AnyRef](0)
    ctorArgs = Array[AnyRef](i7, str)
    oneArgs = Array[AnyRef](i7)
    fourArgs = Array[AnyRef](i1, i2, i3, i4)
    nameArgs = Array[AnyRef](str)
    countArgs = Array[AnyRef](i7)

  // ---- construct Target(Int, String)
  @Benchmark def construct_direct(): AnyRef        = new ext.Target(seed, str)
  @Benchmark def construct_descriptor(): Any       = ctor.newInstance(i7, str)
  @Benchmark def construct_reflect(): AnyRef       = Handles.TARGET_CONSTRUCTOR.newInstance(ctorArgs*).asInstanceOf[AnyRef]
  @Benchmark def construct_methodHandle(): AnyRef  = Handles.newTarget(seed, str)

  // ---- get and set the reference property `name`
  @Benchmark def getRef_direct(): String           = instance.name
  @Benchmark def getRef_descriptor(): Any          = name.get(instance)
  @Benchmark def getRef_reflect(): AnyRef          = Handles.TARGET_NAME_METHOD.invoke(instance)
  @Benchmark def getRef_varHandle(): String        = Handles.getName(instance)
  @Benchmark def setRef_direct(): Unit             = instance.name = str
  @Benchmark def setRef_descriptor(): Unit         = name.setAny(instance, str)
  @Benchmark def setRef_reflect(): AnyRef          = Handles.TARGET_NAME_SETTER.invoke(instance, nameArgs*)
  @Benchmark def setRef_varHandle(): Unit          = Handles.setName(instance, str)

  // ---- get and set the primitive properties `count: Int` and `total: Long`
  @Benchmark def getInt_direct(): Int              = counter.count
  @Benchmark def getInt_descriptor(): Any          = count.get(counter)
  @Benchmark def getInt_reflect(): AnyRef          = Handles.COUNTER_COUNT_METHOD.invoke(counter)
  @Benchmark def getInt_varHandle(): Int           = Handles.getCount(counter)
  @Benchmark def setInt_direct(): Unit             = counter.count = seed
  @Benchmark def setInt_descriptor(): Unit         = count.setAny(counter, i7)
  @Benchmark def setInt_reflect(): AnyRef          = Handles.COUNTER_COUNT_SETTER.invoke(counter, countArgs*)
  @Benchmark def setInt_varHandle(): Unit          = Handles.setCount(counter, seed)
  @Benchmark def getLong_direct(): Long            = counter.total
  @Benchmark def getLong_descriptor(): Any         = total.get(counter)
  @Benchmark def getLong_varHandle(): Long         = Handles.getTotal(counter)
  // A long outside the box cache: the descriptor's `get` must box it unless the JIT removes the box.
  @Benchmark def getLongBoxed_descriptor(): Long   = { counter.total = seed.toLong << 20; total.get(counter).asInstanceOf[Long] }
  @Benchmark def getLongBoxed_direct(): Long       = { counter.total = seed.toLong << 20; counter.total }

  // ---- invoke with 0, 1 and 4 arguments
  @Benchmark def invoke0_direct(): Int             = instance.zero()
  @Benchmark def invoke0_descriptor(): Any         = zero.invoke(instance)
  @Benchmark def invoke0_reflect(): AnyRef         = Handles.TARGET_ZERO_METHOD.invoke(instance, noArgs*)
  @Benchmark def invoke0_methodHandle(): Int       = Handles.zero(instance)
  @Benchmark def invoke1_direct(): Int             = instance.one(seed)
  @Benchmark def invoke1_descriptor(): Any         = one.invoke(instance, i7)
  @Benchmark def invoke1_reflect(): AnyRef         = Handles.TARGET_ONE_METHOD.invoke(instance, oneArgs*)
  @Benchmark def invoke1_methodHandle(): Int       = Handles.one(instance, seed)
  @Benchmark def invoke4_direct(): Int             = instance.four(1, 2, seed, 4)
  @Benchmark def invoke4_descriptor(): Any         = four.invoke(instance, i1, i2, i3, i4)
  @Benchmark def invoke4_reflect(): AnyRef         = Handles.TARGET_FOUR_METHOD.invoke(instance, fourArgs*)
  @Benchmark def invoke4_methodHandle(): Int       = Handles.four(instance, 1, 2, seed, 4)
