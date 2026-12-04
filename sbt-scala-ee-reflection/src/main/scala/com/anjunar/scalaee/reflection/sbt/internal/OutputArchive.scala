package com.anjunar.scalaee.reflection.sbt.internal

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.zip.ZipFile

import scala.jdk.CollectionConverters.*

/** The output directories of one generator task restored from its archive (phase 3, Q-22; architecture document 12.1).
  *
  * The cached task `reflectionGenerate` declares one file, the archive the generator writes with `--archive`, instead
  * of its three output directories. On a cache hit sbt restores that file and nothing else; [[sync]] then brings the
  * directories to the archive's content with the semantics sbt itself used for a declared directory: missing files
  * are written, changed files replaced, files the archive does not hold deleted. Files that are already right are not
  * touched, so that Zinc sees no change.
  *
  * A marker file next to the archive records the content hash of the archive the directories were last brought to,
  * and how: `generated` when the generator wrote them itself, `restored` when [[sync]] extracted them. While it names
  * the current archive, [[sync]] only lists the archive's entries. The marker is no output of the cached task.
  *
  * Internal to the plugin and its build (review finding F11 of docs/phase6/freeze.md): not part of the public contract
  * of docs/guide/framework-authors.md, may change in any release.
  */
object OutputArchive:

  final case class Synced(sources: Vector[Path], resources: Vector[Path], written: Int, deleted: Int, restored: Boolean)

  /** The marker of an archive: next to it, `<archive>.extracted`. */
  def markerOf(archive: Path): Path = archive.resolveSibling(archive.getFileName.toString + ".extracted")

  /** Records that the directories hold the content of the archive with `hash`. */
  def mark(marker: Path, hash: String, how: String): Unit =
    Files.createDirectories(marker.toAbsolutePath.getParent)
    Files.deleteIfExists(marker)
    Files.write(marker, (hash + "\n" + how + "\n").getBytes(UTF_8))

  /** The first line of the marker, if there is one. */
  def markedHash(marker: Path): Option[String] =
    if !Files.isRegularFile(marker) then None
    else new String(Files.readAllBytes(marker), UTF_8).linesIterator.nextOption()

  /** Brings `sourcesDir`, `resourcesDir` and `diagnosticsDir` to the content of `archive` (entries `sources/`,
    * `resources/`, `diagnostics/`), unless the marker already names `hash`. Returns the source and resource files.
    */
  def sync(archive: Path, hash: String, sourcesDir: Path, resourcesDir: Path, diagnosticsDir: Path, marker: Path): Synced =
    val zip = new ZipFile(archive.toFile)
    try
      val entries = zip.entries.asScala.filterNot(_.isDirectory).toVector
      val roots   = Vector("sources/" -> sourcesDir, "resources/" -> resourcesDir, "diagnostics/" -> diagnosticsDir)
      def target(name: String): Option[Path] =
        roots.collectFirst { case (prefix, dir) if name.startsWith(prefix) => dir.resolve(name.substring(prefix.length)) }
      val files = entries.flatMap(e => target(e.getName).map(_ -> e))
      def under(dir: Path) = files.map(_._1).filter(_.startsWith(dir)).sortBy(_.toString)
      if markedHash(marker).contains(hash) && files.forall((p, _) => Files.isRegularFile(p)) then
        Synced(under(sourcesDir), under(resourcesDir), 0, 0, restored = false)
      else
        var written = 0
        files.foreach { (path, entry) =>
          val bytes = zip.getInputStream(entry).readAllBytes()
          if !(Files.isRegularFile(path) && java.util.Arrays.equals(Files.readAllBytes(path), bytes)) then
            // Delete first: a file restored by sbt can be a link into its cache.
            Files.deleteIfExists(path)
            Files.createDirectories(path.getParent)
            Files.write(path, bytes)
            written += 1
        }
        val keep    = files.map(_._1.toAbsolutePath.normalize).toSet
        val deleted = roots.map((_, dir) => prune(dir, keep)).sum
        mark(marker, hash, "restored")
        Synced(under(sourcesDir), under(resourcesDir), written, deleted, restored = true)
    finally zip.close()

  /** Deletes the files below `root` that are not in `keep`, then empty directories. Returns the number of files. */
  private def prune(root: Path, keep: Set[Path]): Int =
    if !Files.isDirectory(root) then 0
    else
      val all   = { val s = Files.walk(root); try s.iterator.asScala.toVector finally s.close() }
      val stale = all.filter(p => !Files.isDirectory(p) && !keep(p.toAbsolutePath.normalize))
      stale.foreach(Files.deleteIfExists)
      all.filter(p => Files.isDirectory(p) && p != root).sortBy(-_.getNameCount).foreach { d =>
        val empty = { val s = Files.list(d); try !s.iterator.hasNext finally s.close() }
        if empty then Files.deleteIfExists(d)
      }
      stale.size
end OutputArchive
