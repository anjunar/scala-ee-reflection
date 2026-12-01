package negstale

/** Must not compile (question 6): generated code whose recorded layout no longer matches the class, as after renaming
  * the private field `customer` to `client` without running the generator. `checkedLayout` recomputes the layout from
  * the class as compiled in the first pass and compares.
  */
object StaleMetadata:
  def privateLayout: String =
    spike.pa.PrivateAccess.checkedLayout[ext.OrderRecord](
      "c0 private <init>(): ext.OrderRecord; p0 private id: scala.Long rw; p1 private client: scala.Predef.String rw; p2 private amount: scala.Double rw; p3 private paid: scala.Boolean rw; p4 private version: scala.Int r"
    )
