package negannot

/** Must not compile (question 2): using the macro annotation without -experimental. */
@spike.annot.privateAccessible
final class Ledger private (private var balance: Long)
object Ledger
