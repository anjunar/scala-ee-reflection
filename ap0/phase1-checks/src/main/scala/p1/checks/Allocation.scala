package p1.checks

import scala.collection.immutable.ArraySeq

import com.anjunar.scalaee.reflection.*
import p1.Counter

/** The descriptor layer allocates nothing of its own per call (docs/phase1/spi-finalisation.md section 8, budget
  * "allocation by the descriptor layer: none"; docs/phase1/completion.md, milestone 9). Deterministic, for CI: no
  * timing, only allocated bytes of the current thread (`com.sun.management.ThreadMXBean`, HotSpot).
  *
  * Every call's arguments are prepared once, outside the measured loop, as the immutable array sequences a varargs call
  * passes, so that the caller allocates nothing; the results are `Int`s from the `Integer` cache, a `String` field, or
  * `()`. What the measured loop allocates is therefore the descriptor layer's own allocation plus that of the generated
  * dispatcher. Each operation is warmed up (200,000 calls, so that the JIT compiles the path), then measured over
  * 100,000 calls; the bytes per call must be 0 (below 0.5 on average, which tolerates one stray object in the whole
  * loop). `newInstance` allocates the new instance by definition: it must allocate per call exactly what a direct
  * `new Counter(...)` allocates, measured the same way.
  *
  * JVM only: the native image has no `ThreadMXBean` allocation counter. One result line per operation; exit code 1 if
  * one fails.
  */
object Allocation:

  private val bean = java.lang.management.ManagementFactory.getThreadMXBean.asInstanceOf[com.sun.management.ThreadMXBean]

  @volatile private var sink: Any = null

  private final val Warmup   = 200000
  private final val Measured = 100000

  /** Bytes allocated per call of `op`, after warming it up. */
  private def perCall(op: () => Any): Double =
    var i = 0
    while i < Warmup do
      sink = op()
      i += 1
    val before = bean.getCurrentThreadAllocatedBytes
    i = 0
    while i < Measured do
      sink = op()
      i += 1
    (bean.getCurrentThreadAllocatedBytes - before).toDouble / Measured

  def main(args: Array[String]): Unit =
    val d       = Reflection.of[Counter]
    val target  = new Counter(1, "c")
    val count   = d.property("count").get.asInstanceOf[Property[Counter, Any]]
    val label   = d.property("label").get.asInstanceOf[Property[Counter, Any]]
    val zero    = d.methodsNamed("zero").head
    val one     = d.methodsNamed("one").head
    val four    = d.methodsNamed("four").head
    val k       = d.primaryConstructor.get
    val none    = ArraySeq.unsafeWrapArray(new Array[Any](0))
    val args1   = ArraySeq.unsafeWrapArray(Array[Any](Integer.valueOf(3)))
    val args4   = ArraySeq.unsafeWrapArray(Array[Any](Integer.valueOf(1), Integer.valueOf(2), Integer.valueOf(3), Integer.valueOf(4)))
    val kArgs   = ArraySeq.unsafeWrapArray(Array[Any](Integer.valueOf(5), "k"))
    val seven   = Integer.valueOf(7)

    val direct  = perCall(() => new Counter(5, "k"))
    val results = Vector(
      ("Property.get (Int)", perCall(() => count.get(target)), 0.0),
      ("Property.get (String)", perCall(() => label.get(target)), 0.0),
      ("Property.setAny", perCall(() => count.setAny(target, seven)), 0.0),
      ("Method.invoke, 0 arguments", perCall(() => zero.invoke(target, none*)), 0.0),
      ("Method.invoke, 1 argument", perCall(() => one.invoke(target, args1*)), 0.0),
      ("Method.invoke, 4 arguments", perCall(() => four.invoke(target, args4*)), 0.0),
      ("Constructor.newInstance (the instance itself, as a direct new)", perCall(() => k.newInstance(kArgs*)), direct)
    )
    var failed = 0
    println("Allocation per call through the descriptor layer (bytes; warm-up " + Warmup + ", measured " + Measured + " calls)")
    results.foreach { (what, bytes, allowed) =>
      val ok = math.abs(bytes - allowed) < 0.5
      if !ok then failed += 1
      // Whole bytes only: the lines must not depend on a stray object's share in the average.
      println(s"${if ok then "[PASS]" else "[FAIL]"} $what: ${math.round(bytes)} bytes per call (expected ${math.round(allowed)})")
    }
    println(s"Summary: ${results.size - failed} passed, $failed failed")
    if failed > 0 then System.exit(1)
