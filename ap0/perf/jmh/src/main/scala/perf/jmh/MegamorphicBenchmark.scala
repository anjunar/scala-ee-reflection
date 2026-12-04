package perf.jmh

import java.lang.invoke.MethodHandle
import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.*
import perf.mega.Shape

/** Phase 6b, 14.4 "Method invocation", megamorphic call sites (the rest of phase 1, 18): one call site that sees
  * `receivers` classes (1, 2, 8 or 64 of `perf.mega.S00` to `S63`), one call per operation, the receivers in turn.
  *
  *  - `direct`: the interface call `Shape.area`;
  *  - `traitDescriptor`: the method descriptor of `Shape.area`: one descriptor and one generated dispatcher (the trait's),
  *    with the interface call inside the dispatcher;
  *  - `classDescriptor`: each class's own descriptor of its `area`: one descriptor call site, `receivers` descriptors and
  *    generated dispatchers behind it, as a framework that iterates over many described classes calls them;
  *  - `classProperty`: the same for the property `side` (`get`);
  *  - `reflect`: `java.lang.reflect.Method.invoke` with each class's `Method`;
  *  - `methodHandle`: each class's `MethodHandle`, adapted to `(Shape, int)int`, through one `invokeExact` call site.
  *  - `classUnchecked` (10.8 item 4): each class's dispatcher with the member's index and a fresh argument array, through
  *    an [[UncheckedHandle]], as an unchecked entry point of `classDescriptor` would call it.
  *
  * The receiver index, the array loads and the loop's increment are in every variant. Run with `-prof gc`.
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class MegamorphicBenchmark:

  @Param(Array("1", "2", "8", "64"))
  var receivers: Int = 0

  var shapes: Array[Shape]                         = null
  var traitMethod: Method[Any]                     = null
  var classMethods: Array[Method[Any]]             = null
  var classProperties: Array[Property[Any, Any]]   = null
  var jdkMethods: Array[java.lang.reflect.Method]  = null
  var handles: Array[MethodHandle]                 = null
  var unchecked: Array[UncheckedHandle]            = null
  var scale: Int                                   = 3
  var boxedScale: AnyRef                           = null
  var next: Int                                    = 0

  @Setup
  def setup(): Unit =
    val registry = Reflection.registry
    shapes = new Array[Shape](receivers)
    classMethods = new Array[Method[Any]](receivers)
    classProperties = new Array[Property[Any, Any]](receivers)
    jdkMethods = new Array[java.lang.reflect.Method](receivers)
    handles = new Array[MethodHandle](receivers)
    unchecked = new Array[UncheckedHandle](receivers)
    var i = 0
    while i < receivers do
      val name = f"perf.mega.S$i%02d"
      val d    = registry.find(name).getOrElse(throw new IllegalStateException(name + " is not described")).asInstanceOf[ClassDescriptor[Any]]
      shapes(i) = d.primaryConstructor.get.newInstance(Integer.valueOf(i + 1)).asInstanceOf[Shape]
      classMethods(i) = d.methodsNamed("area").head
      classProperties(i) = d.property("side").get.asInstanceOf[Property[Any, Any]]
      jdkMethods(i) = shapes(i).getClass.getMethod("area", classOf[Int])
      handles(i) = Handles.area(shapes(i).getClass)
      unchecked(i) = new UncheckedHandle(
        AlternativesBenchmark.field(classMethods(i), "metadata").asInstanceOf[com.anjunar.scalaee.reflection.spi.ClassMetadata],
        AlternativesBenchmark.field(classMethods(i), "index").asInstanceOf[Int]
      )
      i += 1
    traitMethod = registry.find("perf.mega.Shape").get.asInstanceOf[ClassDescriptor[Any]].methodsNamed("area").head
    boxedScale = Integer.valueOf(scale)

  private inline def turn(): Int =
    val i = next
    next = if i + 1 == receivers then 0 else i + 1
    i

  @Benchmark def direct(): Int            = { val i = turn(); shapes(i).area(scale) }
  @Benchmark def traitDescriptor(): Any   = { val i = turn(); traitMethod.invoke(shapes(i), boxedScale) }
  @Benchmark def classDescriptor(): Any   = { val i = turn(); classMethods(i).invoke(shapes(i), boxedScale) }
  @Benchmark def classProperty(): Any     = { val i = turn(); classProperties(i).get(shapes(i)) }
  @Benchmark def classUnchecked(): Any    = { val i = turn(); unchecked(i).invoke(shapes(i), Array[Any](boxedScale)) }
  @Benchmark def reflect(): AnyRef        = { val i = turn(); jdkMethods(i).invoke(shapes(i), boxedScale) }
  @Benchmark def methodHandle(): Int      = { val i = turn(); Handles.invokeArea(handles(i), shapes(i), scale) }
