package pshape

/** Constant types (6.3; A-20 of docs/ARCHITECTURE.md): on Scala.js `1`, `1.0f` and `1.0` are one JavaScript number, so a
  * constant type must take its kind from the constant's type, not from the run-time class of the boxed value. Every
  * `final val` of the first seven has a constant type of its own kind, the three numeric ones the same number; check 09
  * of `PropertyShapeChecks` and the registry dumps of `ap0JsCore/jsConformance` compare them between the JVM and
  * Node.js. The values are chosen so that their texts are the same on both platforms (13.7).
  *
  * `Byte` and `Short` have no literal syntax: `final val byte = 1.toByte` has the type `Byte`, not a constant type
  * (checked by check 09 as well), so their constant kinds are checked through `Type.constant` alone.
  */
object Constants:
  final val flag   = true
  final val char   = 'a'
  final val int    = 1
  final val long   = 1L
  final val float  = 1.0f
  final val double = 1.0
  final val text   = "1"
  final val byte   = 1.toByte
  final val short  = 1.toShort
