package negtrait

import spike.pa.PrivateAccess

/** Must not compile (question 7): an accessor for a trait. */
trait Named derives PrivateAccess:
  private val secret: String = "x"
