package spike.app

/** Scala Native. */
object Platform:
  val name: String = "Scala Native"

  def arguments(args: Array[String]): Array[String] = args

  def allocated(): Long = -1L

  def probeReflection(className: String): String = "no java.lang.reflect on this platform"
