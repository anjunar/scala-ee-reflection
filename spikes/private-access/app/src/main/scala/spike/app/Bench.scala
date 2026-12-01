package spike.app

/** Warm cost per operation, the AP0-R prototype's method (`ap0/dynamic-ext-app/.../Bench.scala`, docs/ap0r/prototype.md
  * 5.1): every workload runs in rounds of at least 100 ms; 5 warm-up rounds, then 9 measured rounds; the median ns per
  * operation is reported with the range. Results go into a volatile sink; arguments are boxed once, outside the loop.
  * Each workload is called through a `Function0`, as in the prototype, so the `direct` rows show the loop's own cost.
  *
  * Levels: `direct` (hand-written code), `accessor` (the companion's PrivateAccess alone), `SPI` (the generated
  * class's dispatch method, which delegates private members to the accessor; the level of the prototype's `SPI`
  * rows), and on the JVM `java.lang.reflect` (cached, `setAccessible(true)`: what the dynamic backend does underneath).
  */
object Bench:

  @volatile private var sink: Any = null

  final case class Row(label: String, medianNs: Double, minNs: Double, maxNs: Double, bytesPerOp: Double)

  def run(quick: Boolean, extra: Vector[(String, () => Unit)] = Vector.empty): Unit =
    val roundNs  = if quick then 10_000_000L else 100_000_000L
    val warmups  = if quick then 1 else 5
    val measured = if quick then 3 else 9
    println("Q-10 bench, " + Platform.name + ", rounds of " + roundNs / 1000000 + " ms, " + warmups + " warm-up and " + measured + " measured")

    val row      = Rows.one
    val noArgs   = new Array[Any](0)
    val order    = Registry.metadata[ext.Order]("ext.Order")
    val record   = Registry.metadata[ext.OrderRecord]("ext.OrderRecord")
    val cached   = Registry.metadata[ext.OrderRecord]("ext.OrderRecord/cached")
    record.verifyPrivateAccess()
    val access   = ext.OrderRecord.derived$PrivateAccess
    val existing = ext.OrderRecord.hydrateDirect(row)
    val amount   = java.lang.Double.valueOf(9.5)

    val workloads: Vector[(String, () => Unit)] = Vector(
      "(a) hydrate Order: direct" -> (() =>
        sink = new ext.Order(row(0).asInstanceOf[Long], row(1).asInstanceOf[String], row(2).asInstanceOf[Double], row(3).asInstanceOf[Boolean])
      ),
      "(a) hydrate Order: SPI (public constructor)"      -> (() => sink = order.construct(0, row)),
      "(b) hydrate OrderRecord: direct (companion code)" -> (() => sink = ext.OrderRecord.hydrateDirect(row)),
      "(b) hydrate OrderRecord: accessor" -> (() => {
        val r = access.construct(0, noArgs)
        access.set(0, r, row(0)); access.set(1, r, row(1)); access.set(2, r, row(2)); access.set(3, r, row(3))
        sink = r
      }),
      "(b) hydrate OrderRecord: SPI (delegating)" -> (() => {
        val r = record.construct(0, noArgs)
        record.set(1, r, row(0)); record.set(2, r, row(1)); record.set(3, r, row(2)); record.set(4, r, row(3))
        sink = r
      }),
      "(b) hydrate OrderRecord: SPI (accessor in a field)" -> (() => {
        val r = cached.construct(0, noArgs)
        cached.set(1, r, row(0)); cached.set(2, r, row(1)); cached.set(3, r, row(2)); cached.set(4, r, row(3))
        sink = r
      }),
      "construct OrderRecord(): SPI"     -> (() => sink = record.construct(0, noArgs)),
      "set private var amount: SPI"      -> (() => record.set(3, existing, amount)),
      "get private var amount: SPI"      -> (() => sink = record.get(3, existing)),
      "get private val version: SPI"     -> (() => sink = record.get(5, existing)),
      "get private val version: SPI (field)" -> (() => sink = cached.get(5, existing)),
      "get public def total: SPI"        -> (() => sink = record.get(0, existing))
    ) ++ extra

    val rows = workloads.map((label, body) => measure(label, body, roundNs, warmups, measured))
    rows.foreach { r =>
      val bytes = if r.bytesPerOp.isNaN then "n/a" else fmt1(r.bytesPerOp)
      println(pad(r.label, 52) + " " + fmt2(r.medianNs) + " ns/op (range " + fmt2(r.minNs) + " to " + fmt2(r.maxNs) + "), " + bytes + " bytes/op")
    }

  private def pad(s: String, n: Int): String = if s.length >= n then s else s + " " * (n - s.length)

  /** Fixed-point formatting without `String.format`, which Scala Native and Scala.js implement differently. */
  private def fmt2(d: Double): String =
    val c = math.round(d * 100)
    "" + c / 100 + "." + (if c % 100 < 10 then "0" else "") + c % 100

  private def fmt1(d: Double): String =
    val c = math.round(d * 10)
    "" + c / 10 + "." + c % 10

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
      val a0  = Platform.allocated()
      // -1: no allocation counter on this platform
      val s   = System.nanoTime()
      var ops = 0L
      while System.nanoTime() - s < roundNs do
        var i = 0L
        while i < batch do { body(); i += 1 }
        ops += batch
      val ns = System.nanoTime() - s
      (ns.toDouble / ops, ops, if a0 < 0 then -1L else Platform.allocated() - a0)
    (1 to warmups).foreach(_ => round())
    val results = (1 to measured).map(_ => round())
    val perOp   = results.map(_._1).sorted
    val bytes =
      if results.exists(_._3 < 0) then Double.NaN
      else results.map(_._3).sum.toDouble / results.map(_._2).sum
    Row(label, perOp(perOp.size / 2), perOp.head, perOp.last, bytes)
