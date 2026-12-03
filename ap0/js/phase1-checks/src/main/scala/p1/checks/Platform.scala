package p1.checks

/** What the fixture holds on Scala.js (docs/platforms/scalajs-core.md, milestone 3): the Scala.js build of the fixture
  * leaves p1/Statics.scala out. Scala 3's Scala.js back end emits a class initializer for a `@static` field, which the IR
  * checker of `fullLinkJS` refuses ("The non JS class p1.Counters cannot have a class initializer").
  */
private[checks] object Platform:

  /** Whether the fixture has p1.Counters with its `@static` field. */
  val staticFields: Boolean = false

  /** Whether an array of references knows its element class (`getClass.getComponentType`): on Scala.js it does. */
  val arrayComponentTypes: Boolean = true
