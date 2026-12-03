package scala.scalajs.js

// Phase 6a (11.7): a stand-in for Scala.js's JavaScript types on the JVM, so that the negative check, which runs on the
// JVM, sees a trait and a class that extend `scala.scalajs.js.Any`. The generator recognises JavaScript types by that
// name only.

/** Stands in for `scala.scalajs.js.Any`. */
trait Any extends scala.AnyRef

/** Stands in for `scala.scalajs.js.Object`. */
class Object extends Any
