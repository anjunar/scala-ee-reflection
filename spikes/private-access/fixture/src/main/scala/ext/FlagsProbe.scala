package ext

/** Question 1: the flags of the fixture's declarations where a macro expands, in a different object and file. */
object FlagsProbe:
  val orderRecord: String            = spike.pa.Probe.flags[OrderRecord]
  val orderRecordTransparent: String = spike.pa.Probe.flagsTransparent[OrderRecord]
  val vault: String                  = spike.pa.Probe.flags[Vault]
  val vaultTransparent: String       = spike.pa.Probe.flagsTransparent[Vault]
