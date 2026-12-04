import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.util.Logger

import com.anjunar.scalaee.reflection.sbt.internal.GeneratorRunner

/** Golden test of the generator (architecture document 14.1, layer L1, and 10.9 "Inspection"; docs/phase1/abi2.md).
  *
  * The oracle of a module is a directory with the generated sources and resources (`src/main/scala`,
  * `src/main/resources`) and the decoded model in readable form (`model.txt`, the generator's `--report`). For each
  * module the generator is run twice through its command line (12.4) in a forked JVM, into two fresh directories; both
  * runs must be byte-identical to each other (determinism, 12.3) and to the oracle. The output the build itself
  * generated and compiled (`Reflect / sourceManaged`, `Reflect / resourceManaged`) must be byte-identical to the
  * oracle as well.
  *
  * A module can be compared in part (`subset`): only the sources under that package path and only the model blocks of
  * classes whose `SymbolId` starts with it. The edge cases of the synthetic module are checked this way.
  *
  * Since ABI 2 the oracle is generated, reviewed and committed (`goldenUpdate`); the hand-written ABI 1 oracle of AP0
  * is in the history. Equivalence with ABI 1 is proved separately by the registry dumps (docs/phase1/abi2.md).
  */
object Ap0Golden {

  final case class Module(
      label: String,
      moduleId: String,
      classDirectory: Path,
      classpath: Seq[Path],
      oracle: Path,
      buildSources: Path,
      buildResources: Path,
      subset: Option[String] = None,
      // Phase 5: the generator options the plugin derives from the module's settings (reflectionProxyShapes, the
      // native-image directory), so that the command-line runs generate what the build generated.
      options: Seq[String] = Nil
  )

  @transient val goldenTest   = taskKey[Unit]("Generated sources and the decoded model equal the committed oracle byte for byte; two runs are identical")
  @transient val goldenUpdate = taskKey[Unit]("Rewrites the committed oracle from a command-line run of the generator (review the diff)")

  /** Relative path (with '/') to content, for every regular file below `root`. */
  def tree(root: Path): Map[String, Array[Byte]] =
    if (!Files.isDirectory(root)) Map.empty
    else {
      val s = Files.walk(root)
      try
        s.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(p => root.relativize(p).toString.replace('\\', '/') -> Files.readAllBytes(p))
          .toMap
      finally s.close()
    }

  /** Differences between two trees: one line per file that is missing, extra or different (with the first line). */
  def diff(expected: Map[String, Array[Byte]], actual: Map[String, Array[Byte]]): Seq[String] = {
    val keys = (expected.keySet ++ actual.keySet).toSeq.sorted
    keys.flatMap { k =>
      (expected.get(k), actual.get(k)) match {
        case (Some(_), None) => Some(s"missing  $k")
        case (None, Some(_)) => Some(s"extra    $k")
        case (Some(a), Some(b)) if !java.util.Arrays.equals(a, b) =>
          val la = new String(a, UTF_8).split("\n", -1)
          val lb = new String(b, UTF_8).split("\n", -1)
          val i  = la.indices.find(i => i >= lb.length || la(i) != lb(i)).getOrElse(la.length)
          def cut(s: String) = if (s.length > 300) s.take(300) + "..." else s
          Some(s"differs  $k at line ${i + 1}:\n    expected: ${cut(la.lift(i).getOrElse("<eof>"))}\n    actual:   ${cut(lb.lift(i).getOrElse("<eof>"))}")
        case _ => None
      }
    }
  }

  /** The generated files of a run or a build, restricted to the subset. */
  private def generated(m: Module, scala: Path, resources: Path): Map[String, Array[Byte]] = {
    val all = tree(scala).map { case (k, v) => ("src/main/scala/" + k) -> v } ++ tree(resources).map { case (k, v) => ("src/main/resources/" + k) -> v }
    m.subset match {
      case Some(prefix) => all.filter { case (k, _) => k.startsWith("src/main/scala/" + prefix) }
      case None         => all
    }
  }

  /** The model report, restricted to the subset: index slots and class blocks of matching ids, without the header. */
  private def model(m: Module, report: Array[Byte]): Array[Byte] = m.subset match {
    case None => report
    case Some(prefix) =>
      val lines = new String(report, UTF_8).split("\n", -1).toVector.dropRight(1)
      val out   = Vector.newBuilder[String]
      var keep  = false
      lines.foreach { l =>
        if (l.startsWith("  slot ")) keep = l.split(' ')(4).startsWith(prefix)
        else if (l.startsWith("class ")) keep = l.split(' ')(1).startsWith(prefix)
        else if (!l.startsWith("    ") && !l.startsWith("  ")) keep = false
        if (keep) out += l
      }
      out.result().mkString("", "\n", "\n").getBytes(UTF_8)
  }

  private def oracleOf(m: Module): Map[String, Array[Byte]] =
    tree(m.oracle).filter { case (k, _) => k.startsWith("src/main/") || k == "model.txt" }

  /** Runs the generator's command line into `dir` and returns its files plus `model.txt`. */
  private def runOnce(m: Module, generatorClasspath: Seq[Path], dir: Path, report: scala.collection.mutable.Builder[String, Seq[String]], i: Int, expectUnreadable: Boolean = false): Map[String, Array[Byte]] = {
    IO.delete(dir.toFile)
    val args = Seq(
      "--classes", m.classDirectory.toString,
      "--classpath", m.classpath.map(_.toString).mkString(java.io.File.pathSeparator),
      "--sources-out", dir.resolve("scala").toString,
      "--resources-out", dir.resolve("resources").toString,
      "--module-id", m.moduleId,
      "--diagnostics", dir.resolve("diagnostics.txt").toString,
      "--report", dir.resolve("model.txt").toString
    ) ++ m.options
    val t0     = System.nanoTime()
    val output = GeneratorRunner.runForked(generatorClasspath, args)
    val ms     = (System.nanoTime() - t0) / 1000000
    // Q-17 (decided 2026-12-02): an unreadable TASTy file of the module fails the run after its output is written.
    if (expectUnreadable) {
      if (!(output.startsWith("error") && output.contains("TASTy file(s) of the module cannot be read")))
        sys.error(s"generator for ${m.label} did not fail on the unreadable TASTy file (Q-17): $output")
    } else if (output.startsWith("error")) sys.error(s"generator failed for ${m.label}: $output")
    report += s"${m.label}: command-line run $i: ${output.linesIterator.next()} (forked JVM, $ms ms)"
    val diagnostics = Files.readAllLines(dir.resolve("diagnostics.txt"), UTF_8).asScala
    report += s"${m.label}: diagnostics: ${if (diagnostics.isEmpty) "none" else diagnostics.mkString("; ")}"
    generated(m, dir.resolve("scala"), dir.resolve("resources")) + ("model.txt" -> model(m, Files.readAllBytes(dir.resolve("model.txt"))))
  }

  def run(modules: Seq[Module], generatorClasspath: Seq[Path], out: File, log: Logger): Unit = {
    val report = Seq.newBuilder[String]
    var failed = false
    report += "Golden test of the generator, ABI 2 (oracle: generated sources and decoded model, committed)"
    for (m <- modules) {
      val oracle = oracleOf(m)
      val runs   = (1 to 2).map(i => runOnce(m, generatorClasspath, out.toPath.resolve(m.moduleId).resolve("run" + i), report, i))
      val determinism = diff(runs(0), runs(1))
      val cli         = diff(oracle, runs(0))
      val build       = diff(oracle.filter(_._1 != "model.txt"), generated(m, m.buildSources, m.buildResources))
      report += s"${m.label}: ${oracle.size} oracle files${m.subset.fold("")(p => s" (subset $p)")}"
      report += s"${m.label}: run 1 vs run 2: ${if (determinism.isEmpty) "byte-identical" else "DIFFERENT"}"
      determinism.foreach(d => report += "  " + d)
      report += s"${m.label}: command-line output and decoded model vs oracle: ${if (cli.isEmpty) "byte-identical" else "DIFFERENT"}"
      cli.foreach(d => report += "  " + d)
      report += s"${m.label}: build output (Reflect / sourceManaged, resourceManaged) vs oracle: ${if (build.isEmpty) "byte-identical" else "DIFFERENT"}"
      build.foreach(d => report += "  " + d)
      if (determinism.nonEmpty || cli.nonEmpty || build.nonEmpty || oracle.isEmpty) failed = true
    }
    report += s"result: ${if (failed) "FAIL" else "PASS"}"
    val text = report.result()
    IO.write(out / "golden-test.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[golden] " + l))
    if (failed) sys.error("golden test failed; see " + (out / "golden-test.txt"))
  }

  @transient val isolationCheck = taskKey[Unit]("R4: a class the generator cannot read is reported with its position and the rest of the module is described")

  /** Error isolation per class (R4; docs/phase1/completion.md, milestone 7). A copy of the module's class directory is
    * broken in two ways: `brokenTasty` gets bytes that are no TASTy, and the class files and TASTy of `removed` are
    * deleted, so that classes referring to it meet a missing symbol. The generator must report the broken file as an
    * R111 error and fail (Q-17, decided 2026-12-02), after describing every other class exactly as the oracle does and
    * writing its output; classes it cannot read for other reasons are R111 warnings.
    */
  def isolation(m: Module, generatorClasspath: Seq[Path], brokenTasty: String, removed: String, out: File, log: Logger): Unit = {
    val root    = out.toPath
    val classes = root.resolve("classes")
    IO.delete(out)
    IO.copyDirectory(m.classDirectory.toFile, classes.toFile)
    Files.write(classes.resolve(brokenTasty), "this is not a TASTy file".getBytes(UTF_8))
    val removedFiles = tree(classes).keys.filter(k => k.startsWith(removed + ".") || k.startsWith(removed + "$")).toSeq.sorted
    removedFiles.foreach(k => Files.delete(classes.resolve(k)))
    val broken = m.copy(classDirectory = classes)
    val report = Seq.newBuilder[String]
    report += s"Error isolation (R4): ${m.label} with $brokenTasty overwritten and ${removedFiles.mkString(", ")} deleted"
    val files = runOnce(broken, generatorClasspath, root.resolve("run"), report, 1, expectUnreadable = true)
    val diagnostics = Files.readAllLines(root.resolve("run").resolve("diagnostics.txt"), UTF_8).asScala.toVector
    val r111        = diagnostics.filter(_.contains(" R111 "))
    r111.foreach(d => report += "  " + d)
    // Every metadata class of the oracle that is neither broken nor removed nor refers to the removed class must be
    // generated byte for byte as in the oracle.
    val brokenStem  = brokenTasty.stripSuffix(".tasty")
    val oracle      = oracleOf(m).filter { case (k, _) => k.startsWith("src/main/scala/") && k.endsWith("$$Reflection.scala") }
    val expected    = oracle.filter { case (k, _) => !k.contains("/" + brokenStem.split('/').last + "$$") && !k.contains("/" + removed.split('/').last + "$$") }
    val same        = expected.count { case (k, v) => files.get(k).exists(java.util.Arrays.equals(_, v)) }
    val differing   = expected.keys.filter(k => !files.get(k).exists(java.util.Arrays.equals(_, expected(k)))).toSeq.sorted
    report += s"  metadata classes as in the oracle: $same of ${expected.size}${if (differing.isEmpty) "" else "; differing: " + differing.mkString(", ")}"
    report += s"  ${brokenTasty} described: ${files.keys.exists(_.endsWith("/" + brokenStem.split('/').last + "$$Reflection.scala"))}"
    val brokenReported = r111.exists(d => d.startsWith("error R111") && d.contains(brokenTasty))
    val ok = brokenReported && !files.keys.exists(_.endsWith("/" + brokenStem.split('/').last + "$$Reflection.scala"))
    // Classes that refer to the removed class may be described (without what they cannot resolve) or reported; both are
    // isolation. What matters: no other class is lost.
    val lostOthers = differing.filterNot(k => r111.exists(d => d.contains(k.split('/').last.stripSuffix("$$Reflection.scala"))))
    report += s"result: ${if (ok && lostOthers.isEmpty) "PASS" else "FAIL"} (broken file reported: $brokenReported; other classes lost or changed without a report: ${if (lostOthers.isEmpty) "none" else lostOthers.mkString(", ")})"
    val text = report.result()
    IO.write(out / "isolation.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[isolation] " + l))
    if (!(ok && lostOthers.isEmpty)) sys.error("error isolation check failed; see " + (out / "isolation.txt"))
  }

  def update(modules: Seq[Module], generatorClasspath: Seq[Path], out: File, log: Logger): Unit =
    for (m <- modules) {
      val report = Seq.newBuilder[String]
      val files  = runOnce(m, generatorClasspath, out.toPath.resolve(m.moduleId).resolve("update"), report, 1)
      IO.delete(m.oracle.resolve("src").resolve("main").toFile)
      IO.delete(m.oracle.resolve("model.txt").toFile)
      files.foreach { case (k, v) =>
        val target = m.oracle.resolve(k)
        Files.createDirectories(target.getParent)
        Files.write(target, v)
      }
      log.info(s"[golden] ${m.label}: wrote ${files.size} oracle files to ${m.oracle}")
    }
}
