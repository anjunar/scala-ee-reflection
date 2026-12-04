package com.anjunar.scalaee.reflection.compiler

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import java.util.zip.{CRC32, ZipFile}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** The build manifest of a module (architecture document 5.4, 9.1, 9.2, 8.7; phase 3): what downstream generators and
  * the build need to know about a module's generated metadata, read at build time only, never at run time.
  *
  * {{{
  * scala-ee-reflection-manifest 1
  * m com_acme_domain 3                      module id, ABI version
  * d com.acme.domain.User                   one per described class: JVM binary name, sorted
  * h lib.Audited 3f1c0a9be2d47c10           one per ancestor without descriptor whose annotations the module copied:
  *                                          Scala full name and the hash of its inheritable annotations (Q-24), sorted
  * p com.acme.domain.Repository             one per described trait or Java interface that is proxyable (11.4; phase 5)
  * q com.acme.domain.Event reason           one per described trait or Java interface that is not, with the reason
  * r com.acme.domain.Repository owner kind member symbol
  *                                          one per member of the own shape of a proxyable trait (generated proxies), in
  *                                          index order: the described trait whose specification lists it, the kind (0
  *                                          a method, 1 a property read, 2 a property write), the member's id there, and
  *                                          the SymbolId of the declaration its override overrides
  * c com.acme.Base owner kind member symbol problem
  *                                          one per member of a described class that a generated class of another
  *                                          module can extend (phase 6a, CDI RR-29), in specification order: as `r`;
  *                                          `=` for a symbol equal to the member id, `-` for no problem, else why
  *                                          generated code cannot call it
  * z 1A2B3C4D                               CRC-32 of everything before this line
  * }}}
  *
  * The `p` and `q` records came with phase 5 (CDI requirement RR-4): a downstream generator that builds a proxy shape
  * from traits of this module knows whether they are proxyable without reading their index; a reader of phase 3 skips
  * them. The `r` records came with generated proxies: a downstream generator writes the proxy class of a shape with
  * this module's traits and needs their members, which the specifications in this module's index hold.
  * The `c` records came with phase 6a: a downstream module generates the class proxies of a subclass of this module's
  * class and needs the class's members; a reader of before skips them.
  *
  * Lies at `META-INF/com/anjunar/scalaee/reflection/<module id>.manifest` among the module's resources (9.2). Fields are
  * separated by one space; a field escapes `%`, space and every character outside `!` to `~` as `%XX` or `%uXXXX`. A
  * reader rejects a manifest with another header or a wrong end record. An unknown record tag is skipped, so that later
  * versions can add records without raising the format version.
  *
  * Replaces the test for a generated `<binary name>$$Reflection.class` next to a dependency class (E-31): a class is
  * described by a dependency exactly when a manifest on the dependency classpath lists it.
  */
final case class BuildManifest(
    moduleId: String,
    abiVersion: Int,
    described: Vector[String],
    annotationHashes: Vector[(String, String)],
    proxyable: Vector[String] = Vector.empty,
    notProxyable: Vector[(String, String)] = Vector.empty,
    proxyMembers: Vector[(String, ProxyMemberRecord)] = Vector.empty,
    classMembers: Vector[(String, ClassMemberRecord)] = Vector.empty
):

  def render: String =
    val sb = new StringBuilder
    sb ++= BuildManifest.Header ++= "\n"
    sb ++= "m " ++= BuildManifest.escape(moduleId) ++= " " ++= abiVersion.toString ++= "\n"
    described.sorted.foreach(d => sb ++= "d " ++= BuildManifest.escape(d) ++= "\n")
    annotationHashes.sortBy(_._1).foreach((n, h) => sb ++= "h " ++= BuildManifest.escape(n) ++= " " ++= h ++= "\n")
    proxyable.sorted.foreach(p => sb ++= "p " ++= BuildManifest.escape(p) ++= "\n")
    notProxyable.sortBy(_._1).foreach((n, r) => sb ++= "q " ++= BuildManifest.escape(n) ++= " " ++= BuildManifest.escape(r) ++= "\n")
    // Sorted by trait, each trait's members in index order (a stable sort).
    proxyMembers.sortBy(_._1).foreach { (n, m) =>
      sb ++= "r " ++= BuildManifest.escape(n) ++= " " ++= BuildManifest.escape(m.owner) ++= " " ++= m.kind.toString ++= " " ++=
        BuildManifest.escape(m.member) ++= " " ++= BuildManifest.escape(m.symbol) ++= "\n"
    }
    // Phase 6a: sorted by class, each class's members in specification order (a stable sort).
    classMembers.sortBy(_._1).foreach { (n, m) =>
      sb ++= "c " ++= BuildManifest.escape(n) ++= " " ++= BuildManifest.escape(m.owner) ++= " " ++= m.kind.toString ++= " " ++=
        BuildManifest.escape(m.member) ++= " " ++= (if m.symbol == m.member then "=" else BuildManifest.escape(m.symbol)) ++= " " ++=
        m.problem.fold("-")(BuildManifest.escape) ++= "\n"
    }
    val checksum = BuildManifest.crc(sb.toString)
    sb ++= "z " ++= checksum ++= "\n"
    sb.toString

object BuildManifest:

  val Header = "scala-ee-reflection-manifest 1"

  /** The directory of manifests in a class directory or JAR. */
  val Directory = "META-INF/com/anjunar/scalaee/reflection/"

  def path(moduleId: String): String = Directory + moduleId + ".manifest"

  /** A manifest found on a class path, with where it was found. */
  final case class Found(manifest: BuildManifest, source: String)

  /** A manifest or class-path entry that could not be read, and why. */
  final case class Problem(source: String, reason: String):
    def diagnostic: Diagnostic = Diagnostic(Diagnostic.ManifestUnreadable, "warning", source, "build manifest not read: " + reason + "; its classes count as undescribed")

  /** The result of reading a class path: the manifests and the files that could not be read. */
  final case class Read(manifests: Vector[Found], problems: Vector[Problem])

  /** Every manifest in the directories and JARs of `classpath`, in class-path order. */
  def readAll(classpath: Seq[String]): Read =
    val found    = Vector.newBuilder[Found]
    val problems = Vector.newBuilder[Problem]
    def add(text: String, source: String): Unit =
      parse(text) match
        case Right(m) => found += Found(m, source)
        case Left(e)  => problems += Problem(source, e)
    classpath.foreach { entry =>
      val p = Paths.get(entry)
      if Files.isDirectory(p) then
        val dir = p.resolve(Directory)
        if Files.isDirectory(dir) then
          Using.resource(Files.list(dir))(_.iterator.asScala.toVector)
            .filter(_.getFileName.toString.endsWith(".manifest"))
            .sortBy(_.getFileName.toString)
            .foreach(f => add(new String(Files.readAllBytes(f), UTF_8), f.toString))
      else if Files.isRegularFile(p) && entry.endsWith(".jar") then
        try
          Using.resource(new ZipFile(p.toFile)) { zip =>
            zip.entries.asScala
              .filter(e => !e.isDirectory && e.getName.startsWith(Directory) && e.getName.endsWith(".manifest"))
              .toVector
              .sortBy(_.getName)
              .foreach(e => add(new String(zip.getInputStream(e).readAllBytes(), UTF_8), entry + "!/" + e.getName))
          }
        catch case e: java.io.IOException => problems += Problem(entry, e.getMessage)
    }
    Read(found.result(), problems.result())

  def parse(text: String): Either[String, BuildManifest] =
    val lines = text.split("\n", -1).toVector
    if lines.isEmpty || lines.head != Header then Left("not a manifest of format " + Header)
    else
      val endAt = lines.indexWhere(_.startsWith("z "))
      if endAt < 0 then Left("no end record")
      else
        val body = lines.take(endAt).map(_ + "\n").mkString
        if lines(endAt).drop(2) != crc(body) then Left("end record does not match the content")
        else
          var moduleId: Option[(String, Int)] = None
          val described = Vector.newBuilder[String]
          val hashes    = Vector.newBuilder[(String, String)]
          val proxyable = Vector.newBuilder[String]
          val notProxy  = Vector.newBuilder[(String, String)]
          val members   = Vector.newBuilder[(String, ProxyMemberRecord)]
          val classes   = Vector.newBuilder[(String, ClassMemberRecord)]
          val errors    = Vector.newBuilder[String]
          lines.slice(1, endAt).foreach { l =>
            val f = l.split(' ').toVector
            f.headOption match
              case Some("m") if f.size == 3 && f(2).toIntOption.isDefined => moduleId = Some((unescape(f(1)), f(2).toInt))
              case Some("d") if f.size == 2                               => described += unescape(f(1))
              case Some("h") if f.size == 3                               => hashes += unescape(f(1)) -> f(2)
              case Some("p") if f.size == 2                               => proxyable += unescape(f(1))
              case Some("q") if f.size == 3                               => notProxy += unescape(f(1)) -> unescape(f(2))
              case Some("r") if f.size == 6 && f(3).toIntOption.exists(k => k >= 0 && k <= 2) =>
                members += unescape(f(1)) -> ProxyMemberRecord(unescape(f(2)), f(3).toInt, unescape(f(4)), unescape(f(5)))
              case Some("c") if f.size == 7 && f(3).toIntOption.exists(k => k >= 0 && k <= 2) && f(6).nonEmpty =>
                val cls = unescape(f(1))
                val member = unescape(f(4))
                classes += cls -> ClassMemberRecord(unescape(f(2)), f(3).toInt, member,
                  if f(5) == "=" then member else unescape(f(5)), if f(6) == "-" then None else Some(unescape(f(6))))
              case Some("m" | "d" | "h" | "p" | "q" | "r" | "c")          => errors += "bad record: " + l
              case _                                                      => () // a record of a later version
          }
          (moduleId, errors.result()) match
            case (_, e) if e.nonEmpty => Left(e.mkString("; "))
            case (None, _)            => Left("no module record")
            case (Some((id, abi)), _) => Right(BuildManifest(id, abi, described.result(), hashes.result(), proxyable.result(), notProxy.result(), members.result(), classes.result()))

  private[compiler] def crc(text: String): String =
    val c = new CRC32
    c.update(text.getBytes(UTF_8))
    f"${c.getValue}%08X"

  private[compiler] def escape(s: String): String =
    val sb = new StringBuilder
    s.foreach { ch =>
      if ch > ' ' && ch <= '~' && ch != '%' then sb += ch
      else if ch < 0x100 then sb ++= f"%%${ch.toInt}%02X"
      else sb ++= f"%%u${ch.toInt}%04X"
    }
    sb.toString

  private[compiler] def unescape(s: String): String =
    val sb = new StringBuilder
    var i  = 0
    while i < s.length do
      if s(i) == '%' && i + 1 < s.length && s(i + 1) == 'u' && i + 5 < s.length then
        sb += Integer.parseInt(s.substring(i + 2, i + 6), 16).toChar
        i += 6
      else if s(i) == '%' && i + 2 < s.length then
        sb += Integer.parseInt(s.substring(i + 1, i + 3), 16).toChar
        i += 3
      else
        sb += s(i)
        i += 1
    sb.toString
end BuildManifest
