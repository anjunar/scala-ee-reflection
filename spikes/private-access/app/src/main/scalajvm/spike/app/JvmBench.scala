package spike.app

/** HotSpot only: the benchmark of `Bench` plus reference workloads through `java.lang.reflect` (cached `Constructor` and
  * `Field` objects with `setAccessible(true)`, what the dynamic backend does underneath), measured in the same process
  * and machine state. A separate main, so that the native image of `spike.app.Main` contains no reflection.
  *
  *   sbt "app/runMain spike.app.JvmBench"
  */
object JvmBench:
  def main(args: Array[String]): Unit =
    val row      = Rows.one
    val existing = ext.OrderRecord.hydrateDirect(row)
    val cls      = classOf[ext.OrderRecord]
    val ctor     = cls.getDeclaredConstructor()
    ctor.setAccessible(true)
    val fields = Array("id", "customer", "amount", "paid").map { n =>
      val f = cls.getDeclaredField(n); f.setAccessible(true); f
    }
    val version = cls.getDeclaredField("version")
    version.setAccessible(true)
    val amount = java.lang.Double.valueOf(9.5)
    @volatile var sink: Any = null
    val reflective: Vector[(String, () => Unit)] = Vector(
      "(b) hydrate OrderRecord: java.lang.reflect" -> (() => {
        val r = ctor.newInstance()
        fields(0).set(r, row(0)); fields(1).set(r, row(1)); fields(2).set(r, row(2)); fields(3).set(r, row(3))
        sink = r
      }),
      "set private var amount: java.lang.reflect"  -> (() => fields(2).set(existing, amount)),
      "get private val version: java.lang.reflect" -> (() => sink = version.get(existing))
    )
    Bench.run(args.contains("--quick"), reflective)
