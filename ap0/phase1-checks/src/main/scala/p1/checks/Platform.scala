package p1.checks

/** What the fixture holds on the platform the checks run on: the JVM and a native image here. The Scala.js runner of
  * these checks compiles its own variant instead (ap0/js/phase1-checks; docs/platforms/scalajs-core.md, milestone 3), and
  * so does the Scala Native runner (ap0/scala-native/phase1-checks; docs/phase6/platforms.md, work item 1).
  */
private[checks] object Platform:

  /** Whether the fixture has p1.Counters with its `@static` field (p1/Statics.scala). */
  val staticFields: Boolean = true

  /** Whether an array of references knows its element class (`getClass.getComponentType`). */
  val arrayComponentTypes: Boolean = true
