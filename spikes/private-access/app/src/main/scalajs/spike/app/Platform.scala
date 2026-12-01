package spike.app

import scala.scalajs.js

/** Scala.js on Node.js. */
object Platform:
  val name: String = "Scala.js on Node.js " + js.Dynamic.global.process.version.asInstanceOf[String]

  /** A module initializer's main receives no arguments; read them from Node's `process.argv`. */
  def arguments(args: Array[String]): Array[String] =
    js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].toArray.drop(2)

  def allocated(): Long = -1L

  def probeReflection(className: String): String = "no java.lang.reflect on this platform"
