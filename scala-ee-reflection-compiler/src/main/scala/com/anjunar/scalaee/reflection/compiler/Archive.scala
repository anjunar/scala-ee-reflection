package com.anjunar.scalaee.reflection.compiler

import java.io.{BufferedOutputStream, ByteArrayOutputStream}
import java.nio.file.{Files, Path, StandardCopyOption}
import java.time.LocalDateTime
import java.util.zip.{ZipEntry, ZipOutputStream}

/** Every file of one generator run in one archive (phase 3, Q-22; architecture document 12.1).
  *
  * The sbt plugin declares this archive, and nothing else, as the output of its cached generator task. sbt then stores
  * one file in its action cache instead of packing and hashing every generated source synchronously (9.7 s for the
  * 1,014 sources of the synthetic module on Windows, `docs/phase1/abi2.md`, 7.2), and on a cache hit it restores the
  * archive, which the plugin extracts into the output directories.
  *
  * Entries are named `sources/<path>`, `resources/<path>` and `diagnostics/<file>` with `/` as separator, sorted by name,
  * with a fixed time stamp and no extra fields, so that the archive of the same output is the same on every run. The
  * entries are deflated: the bytes of the archive may differ between zlib implementations, the extracted files never.
  */
object Archive:

  val Sources     = "sources/"
  val Resources   = "resources/"
  val Diagnostics = "diagnostics/"

  /** A fixed local date and time: `ZipEntry.setTimeLocal` stores it as it is, independent of the time zone. */
  private val Stamp = LocalDateTime.of(2000, 1, 1, 0, 0)

  /** Writes `entries` (name, bytes) to `file` unless it already holds exactly that archive. Like every output of the
    * generator, the file is deleted before it is written, because a file restored from sbt's action cache can be a
    * link into the cache. Returns whether the file was written.
    */
  def write(file: Path, entries: Seq[(String, Array[Byte])]): Boolean =
    val bytes = render(entries)
    if Files.isRegularFile(file) && java.util.Arrays.equals(Files.readAllBytes(file), bytes) then false
    else
      Files.createDirectories(file.toAbsolutePath.getParent)
      val tmp = Files.createTempFile(file.toAbsolutePath.getParent, ".archive", ".tmp")
      try
        Files.write(tmp, bytes)
        Files.deleteIfExists(file)
        Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE)
      finally Files.deleteIfExists(tmp)
      true

  def render(entries: Seq[(String, Array[Byte])]): Array[Byte] =
    val names = entries.map(_._1)
    if names.distinct.size != names.size then throw new GeneratorException("duplicate archive entries: " + names.diff(names.distinct).mkString(", "))
    val out = new ByteArrayOutputStream(64 * 1024 + entries.map(_._2.length).sum / 3)
    val zip = new ZipOutputStream(new BufferedOutputStream(out))
    try
      zip.setLevel(java.util.zip.Deflater.BEST_SPEED)
      entries.sortBy(_._1).foreach { (name, bytes) =>
        val e = new ZipEntry(name)
        e.setTimeLocal(Stamp)
        zip.putNextEntry(e)
        zip.write(bytes)
        zip.closeEntry()
      }
    finally zip.close()
    out.toByteArray
