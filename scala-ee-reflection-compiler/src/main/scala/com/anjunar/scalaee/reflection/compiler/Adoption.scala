package com.anjunar.scalaee.reflection.compiler

import java.nio.file.{Files, Path, Paths}
import java.util.zip.ZipFile

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** Adopted types (architecture document 9.1; 12.2 `reflectionAdopt`; phase 3): classes of the dependency classpath that
  * carry no metadata of their own and that a module describes on request.
  *
  * The TASTy files of the matching top-level classes are copied out of the dependency JARs and class directories into a
  * directory of their own, keeping their paths, and inspected together with the module's own TASTy files; the
  * dependency stays on the inspector's class path. A class that a build manifest on the classpath already lists is not
  * adopted: its own module describes it (9.6, the owning module wins), and the run is told so (R123).
  */
object Adoption:

  final case class Adopted(files: List[Path], skipped: List[(String, String)])

  /** Copies the TASTy files of the classes of `classpath` whose full name matches one of `globs` into `root`. */
  def collect(globs: List[String], classpath: List[String], described: String => Boolean, root: Path): Adopted =
    if globs.isEmpty then Adopted(Nil, Nil)
    else
      val patterns = globs.map(Selection.glob)
      val files    = List.newBuilder[Path]
      val skipped  = List.newBuilder[(String, String)]
      val seen     = scala.collection.mutable.HashSet.empty[String]
      def consider(rel: String, bytes: => Array[Byte], source: String): Unit =
        val name = rel.stripSuffix(".tasty").replace('/', '.')
        // Generated metadata classes are never adopted: a module's JAR carries their TASTy next to its own (Q-18).
        val generated = name.endsWith("$$Reflection") || name.startsWith("com.anjunar.scalaee.reflection.generated.")
        if !seen(rel) && !generated && patterns.exists(_.matcher(name).matches) then
          seen += rel
          if described(name) then skipped += name -> source
          else
            val target = rel.split('/').foldLeft(root)(_.resolve(_))
            Files.createDirectories(target.getParent)
            Files.write(target, bytes)
            files += target
      classpath.foreach { entry =>
        val p = Paths.get(entry)
        if Files.isDirectory(p) then
          Using.resource(Files.walk(p))(_.iterator.asScala.toVector)
            .filter(f => Files.isRegularFile(f) && f.toString.endsWith(".tasty"))
            .map(f => p.relativize(f).toString.replace('\\', '/') -> f)
            .sortBy(_._1)
            .foreach((rel, f) => consider(rel, Files.readAllBytes(f), entry))
        else if Files.isRegularFile(p) && entry.endsWith(".jar") then
          Using.resource(new ZipFile(p.toFile)) { zip =>
            zip.entries.asScala.filter(e => !e.isDirectory && e.getName.endsWith(".tasty")).toVector.sortBy(_.getName).foreach { e =>
              consider(e.getName, zip.getInputStream(e).readAllBytes(), entry)
            }
          }
      }
      Adopted(files.result().sortBy(f => root.relativize(f).toString.replace('\\', '/')), skipped.result())
