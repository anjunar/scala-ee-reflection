import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.util.Logger

/** AP0 golden test of the generator (architecture document 14.1, layer L1; runtime-half.md section 8).
  *
  * The hand-written metadata in `ap0/domain-metadata` and `ap0/app-metadata` is the oracle. For each fixture module the
  * generator is run twice through its command line (12.4) in a forked JVM, into two fresh directories; both runs must
  * be byte-identical to each other (determinism, 12.3) and to the oracle. The output the build itself generated and
  * compiled (`Reflect / sourceManaged`, `Reflect / resourceManaged`) must be byte-identical to the oracle as well.
  */
object Ap0Golden {

  final case class Module(label: String, moduleId: String, classDirectory: Path, classpath: Seq[Path], oracle: Path, buildSources: Path, buildResources: Path)

  @transient val goldenTest = taskKey[Unit]("AP0: generated metadata equals the hand-written oracle byte for byte; two runs are identical")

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
          Some(s"differs  $k at line ${i + 1}:\n    expected: ${la.lift(i).getOrElse("<eof>")}\n    actual:   ${lb.lift(i).getOrElse("<eof>")}")
        case _ => None
      }
    }
  }

  def run(modules: Seq[Module], generatorClasspath: Seq[Path], out: File, log: Logger): Unit = {
    val report = Seq.newBuilder[String]
    var failed = false
    report += "AP0 golden test of the generator (oracle: ap0/*-metadata/src/main)"
    for (m <- modules) {
      val oracle = tree(m.oracle.resolve("scala")) ++ tree(m.oracle.resolve("resources"))
      val runs = (1 to 2).map { i =>
        val dir = out.toPath.resolve(m.moduleId).resolve("run" + i)
        IO.delete(dir.toFile)
        val args = Seq(
          "--classes", m.classDirectory.toString,
          "--classpath", m.classpath.map(_.toString).mkString(java.io.File.pathSeparator),
          "--sources-out", dir.resolve("scala").toString,
          "--resources-out", dir.resolve("resources").toString,
          "--module-id", m.moduleId,
          "--diagnostics", dir.resolve("diagnostics.txt").toString
        )
        val t0     = System.nanoTime()
        val output = GeneratorRunner.runForked(generatorClasspath, args)
        val ms     = (System.nanoTime() - t0) / 1000000
        if (output.startsWith("error")) sys.error(s"generator failed for ${m.label}: $output")
        report += s"${m.label}: command-line run $i: ${output.linesIterator.next()} (forked JVM, $ms ms)"
        val diagnostics = Files.readAllLines(dir.resolve("diagnostics.txt"), UTF_8).asScala
        report += s"${m.label}: diagnostics: ${if (diagnostics.isEmpty) "none" else diagnostics.mkString("; ")}"
        tree(dir.resolve("scala")) ++ tree(dir.resolve("resources"))
      }
      val determinism = diff(runs(0), runs(1))
      val cli         = diff(oracle, runs(0))
      val build       = diff(oracle, tree(m.buildSources) ++ tree(m.buildResources))
      report += s"${m.label}: ${oracle.size} oracle files"
      report += s"${m.label}: run 1 vs run 2: ${if (determinism.isEmpty) "byte-identical" else "DIFFERENT"}"
      determinism.foreach(d => report += "  " + d)
      report += s"${m.label}: command-line output vs oracle: ${if (cli.isEmpty) "byte-identical" else "DIFFERENT"}"
      cli.foreach(d => report += "  " + d)
      report += s"${m.label}: build output (Reflect / sourceManaged, resourceManaged) vs oracle: ${if (build.isEmpty) "byte-identical" else "DIFFERENT"}"
      build.foreach(d => report += "  " + d)
      if (determinism.nonEmpty || cli.nonEmpty || build.nonEmpty) failed = true
    }
    report += s"result: ${if (failed) "FAIL" else "PASS"}"
    val text = report.result()
    IO.write(out / "golden-test.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[golden] " + l))
    if (failed) sys.error("golden test failed; see " + (out / "golden-test.txt"))
  }
}
