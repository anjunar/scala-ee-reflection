package spike.app

/** JVM and native image. */
object Platform:

  val isNativeImage: Boolean = System.getProperty("org.graalvm.nativeimage.imagecode") != null

  val name: String =
    if isNativeImage then "native image"
    else "JVM (" + System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version") + ")"

  def arguments(args: Array[String]): Array[String] = args

  def allocated(): Long =
    if isNativeImage then -1L
    else
      try
        java.lang.management.ManagementFactory.getThreadMXBean match
          case t: com.sun.management.ThreadMXBean => t.getThreadAllocatedBytes(Thread.currentThread.threadId)
          case _                                   => -1L
      catch case _: Throwable => -1L

  /** What the dynamic backend does underneath, measured in the same process and machine state: cached `Constructor`
    * and `Field` objects with `setAccessible(true)`. HotSpot only: the native image of this spike is built without
    * any reflection registration, where these lookups would fail.
    */
  def reflectiveWorkloads(row: Array[Any], existing: ext.OrderRecord, sink: Any => Unit): Vector[(String, () => Unit)] =
    if isNativeImage then Vector.empty
    else
      val cls  = classOf[ext.OrderRecord]
      val ctor = cls.getDeclaredConstructor()
      ctor.setAccessible(true)
      val fields = Array("id", "customer", "amount", "paid").map { n =>
        val f = cls.getDeclaredField(n); f.setAccessible(true); f
      }
      val version = cls.getDeclaredField("version")
      version.setAccessible(true)
      val amount = java.lang.Double.valueOf(9.5)
      Vector(
        "(b) hydrate OrderRecord: java.lang.reflect" -> (() => {
          val r = ctor.newInstance()
          fields(0).set(r, row(0)); fields(1).set(r, row(1)); fields(2).set(r, row(2)); fields(3).set(r, row(3))
          sink(r)
        }),
        "set private var amount: java.lang.reflect"  -> (() => fields(2).set(existing, amount)),
        "get private val version: java.lang.reflect" -> (() => sink(version.get(existing)))
      )
