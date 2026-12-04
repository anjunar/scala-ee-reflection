import java.io.File
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import scala.collection.immutable.{SortedMap, SortedSet}
import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

/** Static fitness check for risk R7 and the rule "Runtime code is paid per class" of section 14.4 of the architecture
  * document (docs/phase6/platforms.md, work item 5; proposed in docs/phase4/report.md, 11.3 item 5).
  *
  * A collection type that the runtime newly instantiates becomes, in a native image, one more receiver of the collection
  * calls in application code that the generated dispatchers make reachable, and is paid once per described class
  * (phase 1b: one `Vector.range`; phase 4: `indices`, `lift`, `distinct`, `Seq(...)`). Until phase 6 only a native size
  * measurement showed it. This check shows it when the class files are written: it lists what the code of
  * scala-ee-reflection-api and scala-ee-reflection-runtime instantiates and calls among the collection classes, and
  * compares the list with a pinned one, `project/collection-usage.txt`. A use that is not pinned fails the check, and so
  * does a pinned use that no longer occurs, so that the list stays exact.
  *
  * What is listed, per artifact, from the instructions of every method (read with the JDK Class-File API,
  * `ClassFileReferences.uses`): `new C`, `call C.method`, `module C` (a read of `C$.MODULE$`, for example a companion
  * passed as a factory) and `lambda C` (the functional interface of an `invokedynamic` call site), where `C` is a
  * collection class as `counts` defines it. Calls are listed by method name, not only by class, because the types a call
  * instantiates inside the library (`View.DistinctBy` behind `distinct`, `Range` behind `indices`) are not in these class
  * files; the method is.
  *
  * Not scanned: the classes that run only inside the compiler (`ForbiddenApiScan.CompileTimeOnly`, the TypeToken macro).
  */
object CollectionUsageScan {

  @transient val collectionUsageCheck  = taskKey[Unit]("R7, 14.4: what api and runtime instantiate and call among the collection classes, against the pinned list project/collection-usage.txt")
  @transient val collectionUsageUpdate = taskKey[Unit]("Rewrites project/collection-usage.txt from the class files of api and runtime; only after a native size measurement (14.4)")

  final case class Target(label: String, classDirectory: File)

  /** Packages whose classes count (internal names). */
  val Packages: Seq[String] = Seq("java/util/", "scala/collection/", "scala/jdk/", "scala/runtime/java8/")

  /** Classes outside those packages that create or wrap collections: arrays and their factories, the conversions and
    * wrappers of `Predef` (`wrapRefArray`, `intWrapper`, `refArrayOps`), `until` and `to` (`Range`), varargs wrapping.
    */
  val Classes: Set[String] = Set(
    "scala/Array", "scala/Array$", "scala/Predef$", "scala/runtime/Arrays$", "scala/runtime/RichInt", "scala/runtime/RichInt$",
    "scala/runtime/ScalaRunTime$"
  )

  /** The Scala version whose class files the pinned list describes: the version of the published artifacts. */
  val PinnedScala = "3.9.0"

  def counts(cls: String): Boolean = Classes(cls) || Packages.exists(cls.startsWith)

  private final case class Scan(label: String, files: Int, compileTimeOnly: Int, uses: Int, entries: SortedMap[String, SortedSet[String]])

  private def scan(t: Target): Scan = {
    if (!t.classDirectory.isDirectory) sys.error(s"collectionUsageCheck: no class directory ${t.classDirectory}")
    val stream = Files.walk(t.classDirectory.toPath)
    val files =
      try stream.iterator().asScala.filter(_.toString.endsWith(".class")).map(_.toFile).toList.sortBy(_.getPath)
      finally stream.close()
    if (files.isEmpty) sys.error(s"collectionUsageCheck: no class files in ${t.classDirectory}")
    var skipped = 0
    var uses    = 0
    var entries = SortedMap.empty[String, SortedSet[String]]
    for (f <- files) {
      val bytes = Files.readAllBytes(f.toPath)
      val name  = ClassFileReferences.read(bytes).className()
      if (ForbiddenApiScan.CompileTimeOnly.exists(name.startsWith)) skipped += 1
      else
        for (u <- ClassFileReferences.uses(bytes).asScala) {
          val cls = u.reference().takeWhile(_ != '.')
          if (!cls.startsWith("[") && counts(cls)) {
            uses += 1
            val key = s"${t.label} ${u.kind()} ${u.reference()}"
            entries = entries.updated(key, entries.getOrElse(key, SortedSet.empty[String]) + name)
          }
        }
    }
    Scan(t.label, files.size, skipped, uses, entries)
  }

  private val Header = Seq(
    "# Pinned by collectionUsageCheck (project/CollectionUsageScan.scala; docs/phase6/platforms.md, work item 5): what the",
    "# code of scala-ee-reflection-api and scala-ee-reflection-runtime instantiates and calls among the collection classes.",
    "# One line per use: <artifact> <new|call|module|lambda> <class or class.method>, sorted.",
    "#",
    "# A new line here is a new collection type or method on the runtime path. In a native image it is paid once per",
    "# described class (architecture document 14.4 \"Runtime code is paid per class\", risk R7). Before adding one: write",
    "# the code as a loop over the types already listed, or measure ap0Synthetic/measureNative against master, and only",
    "# then run `sbt collectionUsageUpdate`."
  )

  /** `scalaVersion`: the version api and runtime were compiled with. The list pins the class files of `PinnedScala`, the
    * version the artifacts are published with (3.9 LTS); compiled with another version, the class files differ in what the
    * compiler inlines (3.10.1: `Predef.ArrowAssoc`, `Predef.charWrapper`), so the check reports and does not fail, and
    * `collectionUsageUpdate` refuses to write.
    */
  def run(targets: Seq[Target], pinnedFile: File, reportFile: File, update: Boolean, scalaVersion: String, log: Logger): Unit = {
    val enforced = scalaVersion == PinnedScala
    if (update && !enforced) sys.error(s"collectionUsageUpdate: the list pins the class files of Scala $PinnedScala, this build compiles with $scalaVersion")
    val scans   = targets.map(scan)
    val found   = scans.map(_.entries).foldLeft(SortedMap.empty[String, SortedSet[String]])(_ ++ _)
    val pinned  =
      if (pinnedFile.isFile) Files.readAllLines(pinnedFile.toPath, UTF_8).asScala.map(_.trim).filter(l => l.nonEmpty && !l.startsWith("#")).to(SortedSet)
      else SortedSet.empty[String]
    if (update) {
      // Always \n, whatever the system: the file is compared line by line and kept LF by .gitattributes.
      Files.write(pinnedFile.toPath, (Header ++ found.keys).mkString("", "\n", "\n").getBytes(UTF_8))
      log.info(s"[collection-usage] wrote ${found.size} entries to $pinnedFile (${(found.keySet -- pinned).size} added, ${(pinned -- found.keySet).size} removed)")
    }
    val list    = if (update) found.keySet else pinned
    val added   = found.keySet -- list
    val removed = list -- found.keySet
    def short(users: SortedSet[String]) = {
      val names = users.toSeq.map(_.stripPrefix("com/anjunar/scalaee/reflection/"))
      if (names.size <= 4) names.mkString(", ") else names.take(4).mkString(", ") + s", and ${names.size - 4} more"
    }
    def kinds(s: Scan) = Seq("new", "call", "module", "lambda").map(k => s"$k ${s.entries.keys.count(_.startsWith(s"${s.label} $k "))}").mkString(", ")
    val report = Seq("Collection-usage scan (R7; architecture section 14.4, \"Runtime code is paid per class\")") ++
      scans.map(s => f"${s.label}%-28s ${s.files}%4d class files (${s.compileTimeOnly} compile time only, not scanned), ${s.uses}%5d uses of collection classes, ${s.entries.size}%4d distinct: ${kinds(s)}") ++
      Seq(s"collection classes: the packages ${Packages.map(_.stripSuffix("/").replace('/', '.')).mkString(", ")}; the classes ${Classes.toSeq.sorted.map(_.replace('/', '.')).mkString(", ")}") ++
      Seq(s"pinned list: ${pinnedFile.getName}, ${list.size} entries") ++
      added.toSeq.map(a => s"NOT PINNED: $a  (in ${short(found(a))})") ++
      removed.toSeq.map(r => s"NO LONGER USED: $r") ++
      Seq(s"result: ${if (added.isEmpty && removed.isEmpty) "PASS" else if (enforced) "FAIL" else s"REPORTED, not failed (Scala $scalaVersion; the list pins $PinnedScala)"} (${added.size} uses not pinned, ${removed.size} pinned uses that no longer occur)", "uses:") ++
      found.toSeq.map { case (k, users) => s"  $k  (in ${short(users)})" }
    IO.write(reportFile, report.mkString("", "\n", "\n"), UTF_8)
    report.takeWhile(_ != "uses:").foreach(l => if (enforced && (l.startsWith("NOT PINNED") || l.startsWith("NO LONGER USED"))) log.error("[collection-usage] " + l) else log.info("[collection-usage] " + l))
    if (enforced && (added.nonEmpty || removed.nonEmpty))
      sys.error(
        s"collectionUsageCheck failed: ${added.size} uses of collection classes are not pinned, ${removed.size} pinned uses no longer occur; see $reportFile. " +
          "A new collection type or method on the runtime path is paid per described class in a native image (14.4, R7): write it as a loop over the types " +
          s"already listed in ${pinnedFile.getName}, or measure ap0Synthetic/measureNative against master and then run collectionUsageUpdate."
      )
  }

  /** The root's `collectionUsageCheck` and `collectionUsageUpdate` (R7, 14.4; docs/phase6/platforms.md, work item 5):
    * what api and runtime instantiate and call among the collection classes, against the pinned list
    * project/collection-usage.txt.
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    collectionUsageCheck  := collectionUsage(update = false).value,
    collectionUsageUpdate := collectionUsage(update = true).value
  )

  /** The collection-usage scan of api and runtime (JVM rows; the Scala.js and Scala Native rows compile the same shared
    * sources, and their platform seams hold no collection code of their own).
    */
  def collectionUsage(update: Boolean) = Def.task {
    val _ = (LocalProject("scalaEeReflectionApi") / Compile / compile).value
    val _ = (LocalProject("scalaEeReflectionRuntime") / Compile / compile).value
    CollectionUsageScan.run(
      Seq(
        CollectionUsageScan.Target("scala-ee-reflection-api", (LocalProject("scalaEeReflectionApi") / Compile / classDirectory).value),
        CollectionUsageScan.Target("scala-ee-reflection-runtime", (LocalProject("scalaEeReflectionRuntime") / Compile / classDirectory).value)
      ),
      (ThisBuild / baseDirectory).value / "project" / "collection-usage.txt",
      target.value / "ap0" / "collection-usage.txt",
      update,
      (LocalProject("scalaEeReflectionApi") / scalaVersion).value,
      streams.value.log
    )
  }
}
