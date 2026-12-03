package p1

import scala.annotation.static

/** A static field (`@scala.annotation.static`, in an object with a companion class) and an instance field of an object.
  * In a file of its own (docs/platforms/scalajs-core.md, milestone 3): the Scala.js build of this fixture leaves it out,
  * because Scala 3's Scala.js back end emits a class initializer for the static field that `fullLinkJS` refuses.
  */
class Counters

object Counters:
  @static val instances: Int = 7
  val created: Long          = 1L
