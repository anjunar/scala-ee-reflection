package spike.app

/** JVM and native image. Nothing reachable from `spike.app.Main` uses reflection on application classes: the
  * java.lang.reflect reference workloads live in `JvmBench`, a separate main that the native image does not contain.
  */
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

  /** Control: a reflective lookup of a class named at run time. On HotSpot it succeeds; in a native image built
    * without registrations and with exact reachability metadata it must fail, which shows that the private access
    * of the checks did not go through reflection.
    */
  def probeReflection(className: String): String =
    try
      val c = Class.forName(className)
      val k = c.getDeclaredConstructor()
      k.setAccessible(true)
      "reflective construction of " + className + " succeeded: " + k.newInstance()
    catch case e: Throwable => "reflective construction of " + className + " failed: " + e.getClass.getName + ": " + e.getMessage
