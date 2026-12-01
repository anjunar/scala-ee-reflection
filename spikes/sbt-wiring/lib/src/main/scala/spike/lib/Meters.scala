package spike.lib

/** A value class. Scenario 5 turns it into an ordinary class (see the spike's README). */
final class Meters(val value: Double) extends AnyVal:
  override def toString: String = s"${value}m"
