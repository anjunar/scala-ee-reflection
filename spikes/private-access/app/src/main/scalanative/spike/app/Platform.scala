package spike.app

/** Scala Native. */
object Platform:
  val name: String = "Scala Native"

  def arguments(args: Array[String]): Array[String] = args

  def allocated(): Long = -1L

  def reflectiveWorkloads(row: Array[Any], existing: ext.OrderRecord, sink: Any => Unit): Vector[(String, () => Unit)] =
    Vector.empty
