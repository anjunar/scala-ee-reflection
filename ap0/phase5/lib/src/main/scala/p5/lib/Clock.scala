package p5.lib

/** A trait of another module than the fixture's: shapes that combine it with the fixture's traits are registered by the
  * fixture's and the application's modules (19, phase 5: a shape that combines traits of two modules).
  */
trait Clock:
  def now(): Long
  def zone: String
