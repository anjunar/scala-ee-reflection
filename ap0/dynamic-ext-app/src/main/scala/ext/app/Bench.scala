package ext.app

import anjunar.reflection.*

/** AP0-R prototype (docs/ap0r/prototype.md): warm cost per operation through the public descriptor API, with argument
  * validation, for whichever backend the program was built with; plus direct calls as the baseline.
  *
  * Method as in the pre-study (`spikes/java-reflection/bench/Bench.java`, 7.1): every workload runs in rounds of at
  * least 100 ms; 5 warm-up rounds, then 9 measured rounds; the median ns per operation is reported with the range.
  * Results go into a volatile sink, so nothing is eliminated; arguments are boxed once, outside the loop. On HotSpot
  * the allocation per operation is read from `com.sun.management.ThreadMXBean.getThreadAllocatedBytes` over the
  * measured rounds (the counter does not exist in a native image; there it is reported as n/a).
  *
  * Workloads: construct `Target(Int, String)`; get and set the `var name`; invoke with 0, 1 and 4 arguments; the
  * persistence-like workload (a): construct `Order(Long, String, Double, Boolean)` from a row of boxed values.
  * `--quick` shortens the rounds (smoke test).
  */
object Bench:

  @volatile private var sink: Any = null

  private final case class Row(label: String, medianNs: Double, minNs: Double, maxNs: Double, bytesPerOp: Double)

  def main(args: Array[String]): Unit =
    val quick    = args.contains("--quick")
    val roundNs  = if quick then 10_000_000L else 100_000_000L
    val warmups  = if quick then 1 else 5
    val measured = if quick then 3 else 9
    val registry = Reflection.registry
    val backend  = registry.modules.map(_.backend).distinct.mkString("+")
    val target   = registry.find("ext.Target").get.asInstanceOf[ClassDescriptor[Any]]
    val order    = registry.find("ext.Order").get.asInstanceOf[ClassDescriptor[Any]]
    val ctor     = target.primaryConstructor.get
    val name     = target.property("name").get.asInstanceOf[Property[Any, Any]]
    val zero     = target.methodsNamed("zero").head
    val one      = target.methodsNamed("one").head
    val four     = target.methodsNamed("four").head
    val orderCtor = order.primaryConstructor.get

    val instance = new ext.Target(1, "t")
    val i7       = Integer.valueOf(7)
    val i1       = Integer.valueOf(1); val i2 = Integer.valueOf(2); val i3 = Integer.valueOf(3); val i4 = Integer.valueOf(4)
    val str      = "value"
    val row: Array[Any] = Array(java.lang.Long.valueOf(42L), "customer-42", java.lang.Double.valueOf(21.0), java.lang.Boolean.TRUE)

    val vm      = System.getProperty("java.vm.name", "?") + " " + System.getProperty("java.vm.version", "")
    val runtime = if System.getProperty("org.graalvm.nativeimage.imagecode") != null then "native image" else "HotSpot (" + System.getProperty("java.vm.name") + ")"
    println("AP0-R bench, backend " + backend + ", " + runtime + ", rounds of " + roundNs / 1000000 + " ms, " + warmups + " warm-up and " + measured + " measured")

    // the backend itself, through the SPI as the runtime calls it (no validation, no message building)
    val t        = SpiAccess.of("ext.Target")
    val o        = SpiAccess.of("ext.Order")
    val (ci, gi, si, zi, oi, fi, hi) = (t.constructor, t.getter("name"), t.setter("name"), t.method("zero"), t.method("one"), t.method("four"), o.constructor)
    val noArgs   = new Array[Any](0)
    val ctorArgs = Array[Any](i7, str)
    val oneArgs  = Array[Any](i7)
    val fourArgs = Array[Any](i1, i2, i3, i4)

    val workloads: Vector[(String, () => Unit)] = Vector(
      "construct Target(Int, String): direct"            -> (() => sink = new ext.Target(7, str)),
      "construct Target(Int, String): descriptor"        -> (() => sink = ctor.newInstance(i7, str)),
      "property get name: direct"                        -> (() => sink = instance.name),
      "property get name: descriptor"                    -> (() => sink = name.get(instance)),
      "property set name: direct"                        -> (() => instance.name = str),
      "property set name: descriptor (setAny)"           -> (() => name.setAny(instance, str)),
      "invoke zero(): direct"                            -> (() => sink = instance.zero()),
      "invoke zero(): descriptor"                        -> (() => sink = zero.invoke(instance)),
      "invoke one(Int): direct"                          -> (() => sink = instance.one(7)),
      "invoke one(Int): descriptor"                      -> (() => sink = one.invoke(instance, i7)),
      "invoke four(Int, Int, Int, Int): direct"          -> (() => sink = instance.four(1, 2, 3, 4)),
      "invoke four(Int, Int, Int, Int): descriptor"      -> (() => sink = four.invoke(instance, i1, i2, i3, i4)),
      "(a) hydrate Order from a row: direct"             -> (() => sink = new ext.Order(row(0).asInstanceOf[Long], row(1).asInstanceOf[String], row(2).asInstanceOf[Double], row(3).asInstanceOf[Boolean])),
      "(a) hydrate Order from a row: descriptor"         -> (() => sink = orderCtor.newInstance(row(0), row(1), row(2), row(3))),
      "construct Target(Int, String): SPI"               -> (() => sink = t.metadata.construct(ci, ctorArgs)),
      "property get name: SPI"                           -> (() => sink = t.metadata.get(gi, instance)),
      "property set name: SPI"                           -> (() => t.metadata.set(si, instance, str)),
      "invoke zero(): SPI"                               -> (() => sink = t.metadata.invoke(zi, instance, noArgs)),
      "invoke one(Int): SPI"                             -> (() => sink = t.metadata.invoke(oi, instance, oneArgs)),
      "invoke four(Int, Int, Int, Int): SPI"             -> (() => sink = t.metadata.invoke(fi, instance, fourArgs)),
      "(a) hydrate Order from a row: SPI"                -> (() => sink = o.metadata.construct(hi, row))
    )
    val rows = workloads.map((label, body) => measure(label, body, roundNs, warmups, measured))
    rows.foreach { r =>
      val bytes = if r.bytesPerOp.isNaN then "n/a" else f"${r.bytesPerOp}%.1f"
      println(f"${r.label}%-52s ${r.medianNs}%9.2f ns/op (range ${r.minNs}%.2f to ${r.maxNs}%.2f), $bytes bytes/op")
    }

  private def allocated(): Long =
    try
      java.lang.management.ManagementFactory.getThreadMXBean match
        case t: com.sun.management.ThreadMXBean => t.getThreadAllocatedBytes(Thread.currentThread.threadId)
        case _                                   => -1L
    catch case _: Throwable => -1L

  private def measure(label: String, body: () => Unit, roundNs: Long, warmups: Int, measured: Int): Row =
    // calibrate the batch size so that one batch takes about a tenth of a round
    var batch = 1000L
    var t     = 0L
    while
      val s = System.nanoTime()
      var i = 0L
      while i < batch do { body(); i += 1 }
      t = System.nanoTime() - s
      t < roundNs / 10 && batch < (1L << 40)
    do batch *= 2
    def round(): (Double, Long, Long) =
      val a0   = allocated()
      val s    = System.nanoTime()
      var ops  = 0L
      while System.nanoTime() - s < roundNs do
        var i = 0L
        while i < batch do { body(); i += 1 }
        ops += batch
      val ns = System.nanoTime() - s
      (ns.toDouble / ops, ops, allocated() - a0)
    (1 to warmups).foreach(_ => round())
    val results = (1 to measured).map(_ => round())
    val perOp   = results.map(_._1).sorted
    val bytes =
      if results.exists(_._3 < 0) then Double.NaN
      else results.map(_._3).sum.toDouble / results.map(_._2).sum
    Row(label, perOp(perOp.size / 2), perOp.head, perOp.last, bytes)
