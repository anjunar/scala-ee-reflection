package negmissing

/** Must not compile (question 7): generated code that delegates to an accessor the class does not have. The generator
  * would not emit this (it delegates only where it found the accessor in TASTy); the file shows that a mismatch
  * between generator and class fails at compile time, not at run time.
  */
final class Plain private (private var n: Int)
object Plain

object GeneratedForPlain:
  def get(target: Plain): Any = Plain.derived$PrivateAccess.get(0, target)
