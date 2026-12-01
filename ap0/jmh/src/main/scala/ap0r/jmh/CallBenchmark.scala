package ap0r.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import anjunar.reflection.*

/** AP0-R prototype (docs/ap0r/prototype.md): warm cost per operation through the public descriptor API, with argument
  * validation, for whichever backend the build selected, against the direct call. HotSpot only; the native image is
  * measured with the timed loops of `ext.app.Bench`. Run with `-prof gc` for the allocation per operation.
  *
  * Workloads as `ext.app.Bench`: construct `Target(Int, String)`; get and set `var name`; invoke with 0, 1 and 4
  * arguments; persistence-like workload (a): construct `Order(Long, String, Double, Boolean)` from a row of boxed
  * values. Arguments are boxed once in the setup, as a caller that holds values of type `Any` has them.
  *
  * Three variants per workload: `direct` (the compiled call), `descriptor` (the public API: validation, then the
  * backend) and `spi` (the backend alone, `ClassMetadata` called with prepared arguments as the runtime calls it).
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(1)
class CallBenchmark:

  var ctor: Constructor[Any]        = null
  var name: Property[Any, Any]      = null
  var zero: Method[Any]             = null
  var one: Method[Any]              = null
  var four: Method[Any]             = null
  var orderCtor: Constructor[Any]   = null
  var instance: ext.Target          = null
  var i7: Any                       = null
  var i1: Any                       = null
  var i2: Any                       = null
  var i3: Any                       = null
  var i4: Any                       = null
  var str: String                   = null
  var row: Array[Any]               = null
  var seed: Int                     = 7
  // the backend itself, called through the SPI as the runtime calls it (no validation, no message building)
  var target: ext.app.SpiAccess     = null
  var order: ext.app.SpiAccess      = null
  var ctorIndex, getIndex, setIndex, zeroIndex, oneIndex, fourIndex, orderIndex = 0
  var noArgs: Array[Any]            = null
  var ctorArgs: Array[Any]          = null
  var oneArgs: Array[Any]           = null
  var fourArgs: Array[Any]          = null

  @Setup
  def setupSpi(): Unit =
    target = ext.app.SpiAccess.of("ext.Target")
    order = ext.app.SpiAccess.of("ext.Order")
    ctorIndex = target.constructor; getIndex = target.getter("name"); setIndex = target.setter("name")
    zeroIndex = target.method("zero"); oneIndex = target.method("one"); fourIndex = target.method("four")
    orderIndex = order.constructor
    noArgs = new Array[Any](0)
    ctorArgs = Array[Any](Integer.valueOf(7), "value")
    oneArgs = Array[Any](Integer.valueOf(7))
    fourArgs = Array[Any](Integer.valueOf(1), Integer.valueOf(2), Integer.valueOf(3), Integer.valueOf(4))

  @Setup
  def setup(): Unit =
    val registry = Reflection.registry
    val target   = registry.find("ext.Target").get.asInstanceOf[ClassDescriptor[Any]]
    ctor = target.primaryConstructor.get
    name = target.property("name").get.asInstanceOf[Property[Any, Any]]
    zero = target.methodsNamed("zero").head
    one = target.methodsNamed("one").head
    four = target.methodsNamed("four").head
    orderCtor = registry.find("ext.Order").get.asInstanceOf[ClassDescriptor[Any]].primaryConstructor.get
    instance = new ext.Target(1, "t")
    i7 = Integer.valueOf(7); i1 = Integer.valueOf(1); i2 = Integer.valueOf(2); i3 = Integer.valueOf(3); i4 = Integer.valueOf(4)
    str = "value"
    row = Array[Any](java.lang.Long.valueOf(42L), "customer-42", java.lang.Double.valueOf(21.0), java.lang.Boolean.TRUE)
    if registry.modules.isEmpty then throw new IllegalStateException("no metadata module on the classpath")
    System.err.println("# backend " + registry.modules.map(_.backend).distinct.mkString("+"))

  @Benchmark def construct_direct(): AnyRef     = new ext.Target(seed, str)
  @Benchmark def construct_descriptor(): Any    = ctor.newInstance(i7, str)
  @Benchmark def get_direct(): String           = instance.name
  @Benchmark def get_descriptor(): Any          = name.get(instance)
  @Benchmark def set_direct(): Unit             = instance.name = str
  @Benchmark def set_descriptor(): Unit         = name.setAny(instance, str)
  @Benchmark def invoke0_direct(): Int          = instance.zero()
  @Benchmark def invoke0_descriptor(): Any      = zero.invoke(instance)
  @Benchmark def invoke1_direct(): Int          = instance.one(seed)
  @Benchmark def invoke1_descriptor(): Any      = one.invoke(instance, i7)
  @Benchmark def invoke4_direct(): Int          = instance.four(1, 2, seed, 4)
  @Benchmark def invoke4_descriptor(): Any      = four.invoke(instance, i1, i2, i3, i4)
  @Benchmark def hydrate_direct(): AnyRef =
    new ext.Order(row(0).asInstanceOf[Long], row(1).asInstanceOf[String], row(2).asInstanceOf[Double], row(3).asInstanceOf[Boolean])
  @Benchmark def hydrate_descriptor(): Any = orderCtor.newInstance(row(0), row(1), row(2), row(3))

  @Benchmark def construct_spi(): Any = target.metadata.construct(ctorIndex, ctorArgs)
  @Benchmark def get_spi(): Any       = target.metadata.get(getIndex, instance)
  @Benchmark def set_spi(): Unit      = target.metadata.set(setIndex, instance, str)
  @Benchmark def invoke0_spi(): Any   = target.metadata.invoke(zeroIndex, instance, noArgs)
  @Benchmark def invoke1_spi(): Any   = target.metadata.invoke(oneIndex, instance, oneArgs)
  @Benchmark def invoke4_spi(): Any   = target.metadata.invoke(fourIndex, instance, fourArgs)
  @Benchmark def hydrate_spi(): Any   = order.metadata.construct(orderIndex, row)
