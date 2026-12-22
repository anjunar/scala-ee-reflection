package com.anjunar.scalaee.reflection.sbt.internal

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*

import xsbti.{FileConverter, HashedVirtualFileRef}

/** A reference to a class directory whose hash is that of the files' content at this moment (architecture document 12.1).
  *
  * The file converter of sbt 2.1 remembers the hash of a file in a directory by the file's time and size. sbt gives
  * every class file it restores from the action cache the same time (2010-01-01), so of two states of a class with
  * class files of the same length, both restored, the second got the hash of the first: the key of `reflectionGenerate`
  * was that of the other state, and the metadata too. That is an edit, its undo and the edit again.
  *
  * Internal to the plugin and its build, as [[OutputArchive]] is.
  */
object ClassDirectoryRef:

  def of(directory: Path, converter: FileConverter): HashedVirtualFileRef =
    val digest = MessageDigest.getInstance("SHA-256")
    var size   = 0L
    files(directory).foreach { (name, file) =>
      val content = Files.readAllBytes(file)
      digest.update(s"$name\n${content.length}\n".getBytes(UTF_8))
      digest.update(content)
      size += content.length
    }
    val hash = java.util.HexFormat.of.formatHex(digest.digest())
    HashedVirtualFileRef.of(converter.toVirtualFileRef(directory).id, "sha256-" + hash, size)

  /** The regular files below `directory` (also behind links, as sbt restores them), by their path in it with `/`. */
  private def files(directory: Path): Vector[(String, Path)] =
    if !Files.isDirectory(directory) then Vector.empty
    else
      val walk = Files.walk(directory)
      try
        walk.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(file => (directory.relativize(file).toString.replace('\\', '/'), file))
          .toVector
          .sortBy(_._1)
      finally walk.close()
