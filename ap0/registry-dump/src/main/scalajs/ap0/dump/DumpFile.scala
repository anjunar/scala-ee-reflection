package ap0.dump

import scala.scalajs.js

/** Writes a dump file on Scala.js under Node.js, through Node's `fs` module: Scala.js has no `java.nio.file` (one file
  * per platform; docs/platforms/scalajs-core.md, milestone 3).
  */
private[dump] object DumpFile:
  def write(file: String, text: String): Unit =
    val fs   = js.Dynamic.global.require("fs")
    val path = js.Dynamic.global.require("path")
    fs.mkdirSync(path.dirname(file), js.Dynamic.literal(recursive = true))
    fs.writeFileSync(file, text, "utf8")
