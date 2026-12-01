package spike.jmh

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

/** HotSpot cost per operation, JMH, settings of the AP0-R prototype (docs/ap0r/prototype.md 5.1: one fork, 5 x 1 s
  * warm-up, 5 x 1 s measurement, `-prof gc`), so that the rows compare with its 5.5 `SPI` rows.
  *
  * `a_*`: scenario (a), the public constructor of `Order` from a row of boxed values. `b_*`: scenario (b), a private
  * constructor and four private `var`s of `OrderRecord`. Levels: `direct` (hand-written in the companion),
  * `accessor` (the companion's PrivateAccess), `spi` (the generated class, delegating to the accessor), `reflect`
  * (cached `Constructor`/`Field` with `setAccessible(true)`: the dynamic backend's mechanism).
  */
@State(Scope.Thread)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(1)
class HydrateBenchmark:

  var row: Array[Any]                                   = null
  var noArgs: Array[Any]                                = null
  var order: spike.spi.ClassMetadata[ext.Order]         = null
  var record: spike.spi.ClassMetadata[ext.OrderRecord]  = null
  var cached: spike.spi.ClassMetadata[ext.OrderRecord]  = null
  var access: spike.pa.PrivateAccess[ext.OrderRecord]   = null
  var existing: ext.OrderRecord                         = null
  var amount: Any                                       = null
  var ctor: java.lang.reflect.Constructor[ext.OrderRecord] = null
  var fields: Array[java.lang.reflect.Field]            = null
  var version: java.lang.reflect.Field                  = null

  @Setup
  def setup(): Unit =
    row = Array[Any](java.lang.Long.valueOf(42L), "customer-42", java.lang.Double.valueOf(21.0), java.lang.Boolean.TRUE)
    noArgs = new Array[Any](0)
    order = new ext.`Order$$Reflection`
    record = new ext.`OrderRecord$$Reflection`
    record.verifyPrivateAccess()
    cached = new ext.`OrderRecordCached$$Reflection`
    access = ext.OrderRecord.derived$PrivateAccess
    existing = ext.OrderRecord.hydrateDirect(row)
    amount = java.lang.Double.valueOf(9.5)
    ctor = classOf[ext.OrderRecord].getDeclaredConstructor()
    ctor.setAccessible(true)
    fields = Array("id", "customer", "amount", "paid").map { n =>
      val f = classOf[ext.OrderRecord].getDeclaredField(n); f.setAccessible(true); f
    }
    version = classOf[ext.OrderRecord].getDeclaredField("version")
    version.setAccessible(true)

  @Benchmark def a_direct(): ext.Order =
    new ext.Order(row(0).asInstanceOf[Long], row(1).asInstanceOf[String], row(2).asInstanceOf[Double], row(3).asInstanceOf[Boolean])

  @Benchmark def a_spi(): ext.Order = order.construct(0, row)

  @Benchmark def b_direct(): ext.OrderRecord = ext.OrderRecord.hydrateDirect(row)

  @Benchmark def b_accessor(): ext.OrderRecord =
    val r = access.construct(0, noArgs)
    access.set(0, r, row(0)); access.set(1, r, row(1)); access.set(2, r, row(2)); access.set(3, r, row(3))
    r

  @Benchmark def b_spi(): ext.OrderRecord =
    val r = record.construct(0, noArgs)
    record.set(1, r, row(0)); record.set(2, r, row(1)); record.set(3, r, row(2)); record.set(4, r, row(3))
    r

  @Benchmark def b_spi_field(): ext.OrderRecord =
    val r = cached.construct(0, noArgs)
    cached.set(1, r, row(0)); cached.set(2, r, row(1)); cached.set(3, r, row(2)); cached.set(4, r, row(3))
    r

  @Benchmark def b_reflect(): ext.OrderRecord =
    val r = ctor.newInstance()
    fields(0).set(r, row(0)); fields(1).set(r, row(1)); fields(2).set(r, row(2)); fields(3).set(r, row(3))
    r

  @Benchmark def get_version_spi(): Any     = record.get(5, existing)
  @Benchmark def get_version_spi_field(): Any = cached.get(5, existing)
  @Benchmark def get_version_reflect(): Any = version.get(existing)
  @Benchmark def set_amount_spi(): Unit     = record.set(3, existing, amount)
  @Benchmark def set_amount_reflect(): Unit = fields(2).set(existing, amount)
