package annotuse

import spike.annot.privateAccessible

@privateAccessible
final class Ledger private (private var balance: Long, private val owner: String):
  def summary: String = owner + ":" + balance

object Ledger
