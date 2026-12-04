package com.anjunar.scalaee.reflection.sbt.internal

import java.nio.file.{Files, Path}
import java.nio.file.attribute.FileTime

import scala.jdk.CollectionConverters.*

/** The first read of freshly written generated files, in parallel (phase 6b, Q-39; architecture document 12.1).
  *
  * On Windows the first read of a file just written costs about 6 to 7 ms and every later read about 0.1 ms, with the
  * on-access scan of the virus scanner as the likely cause (E-42). Whichever task reads a generated source first pays
  * it: since phase 3 that is sbt's `managedSources`, which stamps every file by content, one file after the other. Reading
  * the files the generator has just written in parallel first, while nothing else waits for them, takes most of that
  * time off a clean build. Only files modified since the generator started are read, so an edit that rewrites one file
  * reads one file. Elsewhere the read hits the page cache and costs next to nothing.
  */
object FirstRead:

  final case class Warmed(files: Int, bytes: Long, millis: Long)

  /** Reads every regular file under `roots` modified at or after `since`, in parallel, and discards the bytes. */
  def warm(roots: Seq[Path], since: FileTime): Warmed =
    val t0 = System.nanoTime()
    val files = roots.filter(Files.isDirectory(_)).flatMap { root =>
      val s = Files.walk(root)
      try s.iterator.asScala.filter(p => Files.isRegularFile(p) && Files.getLastModifiedTime(p).compareTo(since) >= 0).toVector
      finally s.close()
    }
    val bytes = new java.util.concurrent.atomic.AtomicLong
    files.asJava.parallelStream().forEach(p => bytes.addAndGet(Files.readAllBytes(p).length.toLong))
    Warmed(files.size, bytes.get, (System.nanoTime() - t0) / 1000000)
end FirstRead
