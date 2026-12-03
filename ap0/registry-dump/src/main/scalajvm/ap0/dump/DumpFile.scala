package ap0.dump

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

/** Writes a dump file on the JVM and in a native image (one file per platform; docs/platforms/scalajs-core.md). */
private[dump] object DumpFile:
  def write(file: String, text: String): Unit =
    val path = Path.of(file)
    if path.getParent != null then Files.createDirectories(path.getParent)
    Files.write(path, text.getBytes(UTF_8))
