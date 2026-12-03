package p1.checks

/** What the fixture holds on Scala Native (docs/phase6/platforms.md, work item 1). */
private[checks] object Platform:

  /** Whether the fixture has p1.Counters with its `@static` field: the Scala Native build keeps p1/Statics.scala. */
  val staticFields: Boolean = true

  /** Whether an array of references knows its element class: on Scala Native it does not. Every array of references is
    * a `scala.scalanative.runtime.ObjectArray`, whatever its element type (13.7: array classes are not compared across
    * platforms); `newArray` creates one of the requested length.
    */
  val arrayComponentTypes: Boolean = false
