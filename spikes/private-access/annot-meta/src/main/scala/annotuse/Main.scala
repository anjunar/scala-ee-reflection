package annotuse

/** Second pass (another project): does the member the annotation added exist for code compiled against the first
  * pass's TASTy, as the generated C$$Reflection would be?
  */
object Main:
  def main(args: Array[String]): Unit =
    val a = Ledger.privateAccessor
    println("layout from the second pass: " + a.layout)
    val l = a.construct(0, Array[Any](java.lang.Long.valueOf(10L), "ann"))
    a.set(0, l, java.lang.Long.valueOf(25L))
    println("constructed and updated: " + l.summary)
