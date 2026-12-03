package ap0.dump

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Paths}

/** Writes a dump file on Scala Native, whose javalib has `java.nio.file` (one file per platform;
  * docs/platforms/scalajs-core.md).
  */
private[dump] object DumpFile:
  def write(file: String, text: String): Unit =
    val path = Paths.get(file)
    if path.getParent != null then Files.createDirectories(path.getParent)
    Files.write(path, text.getBytes(UTF_8))
