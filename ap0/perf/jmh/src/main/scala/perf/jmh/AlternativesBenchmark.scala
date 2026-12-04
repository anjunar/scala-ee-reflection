package perf.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.spi.ClassMetadata

/** Phase 6b, the alternatives of 10.8 against measurements, without building them: each variant calls what the
  * alternative would call, so that its gain over the descriptor is the most the alternative can bring.
  *
  *  - `*_unchecked` (item 4, `invokeUnchecked`): the generated dispatcher of the member, called with the member's
  *    dispatch index and a fresh argument array, as an unchecked entry point would call it after skipping the target and
  *    argument checks. Index and dispatcher are read once from the descriptor's private fields (a benchmark only);
  *    `*_uncheckedHandle` the same through an [[UncheckedHandle]], a method the JIT compiles on its own as it would an
  *    unchecked entry point of the descriptor (C2 does not inline a callee whose own compiled code is large, and a
  *    descriptor's `invoke` holds the inlined dispatcher);
  *  - `getLongBoxed_*` (item 1, primitive-specialised entry points): a `Long` outside the box cache through `get`, which
  *    boxes it, against the direct read; a specialised `getLong` could at most remove the box;
  *  - item 2 (call-site handles by macro) is bounded by the direct call and the `MethodHandle` of [[BaselineBenchmark]];
  *    item 3 (function views) by `get` itself, because `property.get` eta-expands to a function (`getter_function`).
  *
  * Workloads as [[BaselineBenchmark]]. Run with `-prof gc`.
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
class AlternativesBenchmark:

  var one: Method[Any]           = null
  var four: Method[Any]          = null
  var name: Property[Any, Any]   = null
  var total: Property[Any, Any]  = null
  var instance: ext.Target       = null
  var counter: perf.Counter      = null
  var seed: Int                  = 7
  var i7, i1, i2, i3, i4: AnyRef = null

  var targetMetadata: ClassMetadata  = null
  var counterMetadata: ClassMetadata = null
  var oneIndex, fourIndex, nameGetter, totalGetter: Int = 0
  var nameFunction: Any => Any = null
  var oneHandle, fourHandle, nameHandle: UncheckedHandle = null

  @Setup
  def setup(): Unit =
    val registry = Reflection.registry
    val target   = registry.find("ext.Target").get.asInstanceOf[ClassDescriptor[Any]]
    one = target.methodsNamed("one").head
    four = target.methodsNamed("four").head
    name = target.property("name").get.asInstanceOf[Property[Any, Any]]
    total = registry.find("perf.Counter").get.asInstanceOf[ClassDescriptor[Any]].property("total").get.asInstanceOf[Property[Any, Any]]
    instance = new ext.Target(1, "t")
    counter = new perf.Counter(1, 2L, "c")
    i7 = Integer.valueOf(7); i1 = Integer.valueOf(1); i2 = Integer.valueOf(2); i3 = Integer.valueOf(3); i4 = Integer.valueOf(4)
    targetMetadata = AlternativesBenchmark.field(four, "metadata").asInstanceOf[ClassMetadata]
    counterMetadata = AlternativesBenchmark.field(total, "metadata").asInstanceOf[ClassMetadata]
    oneIndex = AlternativesBenchmark.field(one, "index").asInstanceOf[Int]
    fourIndex = AlternativesBenchmark.field(four, "index").asInstanceOf[Int]
    nameGetter = AlternativesBenchmark.field(name, "getter").asInstanceOf[Int]
    totalGetter = AlternativesBenchmark.field(total, "getter").asInstanceOf[Int]
    nameFunction = name.get
    oneHandle = new UncheckedHandle(targetMetadata, oneIndex)
    fourHandle = new UncheckedHandle(targetMetadata, fourIndex)
    nameHandle = new UncheckedHandle(targetMetadata, nameGetter)
    // The unchecked calls must reach the same members as the descriptors.
    require(targetMetadata.invoke(fourIndex, instance, Array[Any](i1, i2, i3, i4)) == four.invoke(instance, i1, i2, i3, i4))
    require(targetMetadata.invoke(oneIndex, instance, Array[Any](i7)) == one.invoke(instance, i7))
    require(targetMetadata.get(nameGetter, instance) == name.get(instance))
    require(counterMetadata.get(totalGetter, counter) == total.get(counter))

  // ---- item 4: invokeUnchecked
  @Benchmark def invoke1_descriptor(): Any = one.invoke(instance, i7)
  @Benchmark def invoke1_unchecked(): Any  = targetMetadata.invoke(oneIndex, instance, Array[Any](i7))
  @Benchmark def invoke4_descriptor(): Any = four.invoke(instance, i1, i2, i3, i4)
  @Benchmark def invoke4_unchecked(): Any  = targetMetadata.invoke(fourIndex, instance, Array[Any](i1, i2, i3, i4))
  @Benchmark def getRef_descriptor(): Any  = name.get(instance)
  @Benchmark def getRef_unchecked(): Any   = targetMetadata.get(nameGetter, instance)
  @Benchmark def invoke1_uncheckedHandle(): Any = oneHandle.invoke(instance, Array[Any](i7))
  @Benchmark def invoke4_uncheckedHandle(): Any = fourHandle.invoke(instance, Array[Any](i1, i2, i3, i4))
  @Benchmark def getRef_uncheckedHandle(): Any  = nameHandle.get(instance)

  // ---- item 1: primitive-specialised entry points
  @Benchmark def getLongBoxed_descriptor(): Long = { counter.total = seed.toLong << 20; total.get(counter).asInstanceOf[Long] }
  @Benchmark def getLongBoxed_unchecked(): Long  = { counter.total = seed.toLong << 20; counterMetadata.get(totalGetter, counter).asInstanceOf[Long] }
  @Benchmark def getLongBoxed_direct(): Long     = { counter.total = seed.toLong << 20; counter.total }

  // ---- item 3: function views
  @Benchmark def getter_function(): Any = nameFunction(instance)

/** What an unchecked entry point of a descriptor would be: an object holding the dispatcher and the member's index, whose
  * method the JIT compiles on its own, as it compiles a descriptor's `invoke`.
  */
final class UncheckedHandle(metadata: ClassMetadata, index: Int):
  def invoke(target: AnyRef, args: Array[Any]): Any = metadata.invoke(index, target, args)
  def get(target: AnyRef): Any                      = metadata.get(index, target)

object AlternativesBenchmark:

  /** A private field of a runtime descriptor, by name (Scala may prefix a field with its class's name). */
  def field(owner: AnyRef, name: String): Any =
    var c: Class[?] = owner.getClass
    while c ne null do
      val f = c.getDeclaredFields.find(f => f.getName == name || f.getName.endsWith("$$" + name))
      if f.isDefined then
        f.get.setAccessible(true)
        return f.get.get(owner)
      c = c.getSuperclass
    throw new NoSuchFieldException(owner.getClass.getName + "." + name)
