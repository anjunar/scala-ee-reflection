package spike.app

/** Rows as a JDBC driver delivers them: boxed column values. Same data as the AP0-R prototype's `Checks.table`. */
object Rows:
  def table(rows: Int): Array[Array[Any]] =
    Array.tabulate(rows)(i =>
      Array[Any](java.lang.Long.valueOf(i.toLong), "customer-" + (i % 97), java.lang.Double.valueOf(i * 0.5), java.lang.Boolean.valueOf(i % 3 == 0))
    )

  /** The single row of the prototype's benchmark workload (a). */
  val one: Array[Any] = Array(java.lang.Long.valueOf(42L), "customer-42", java.lang.Double.valueOf(21.0), java.lang.Boolean.TRUE)
