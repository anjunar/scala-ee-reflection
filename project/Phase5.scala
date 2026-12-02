import java.io.{File, FileOutputStream}
import java.util.zip.{ZipEntry, ZipFile, ZipOutputStream}

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.util.Logger

/** Phase 5 (docs/phase5/report.md): the native-image checks of JDK proxies (architecture document 13.2, 17.9 check 9)
  * and the agent trace (13.5) with generated metadata.
  *
  * Check 9 builds three images of the phase-5 conformance suite, all with `--exact-reachability-metadata` and no
  * hand-written metadata:
  *
  *  - image A, the production main (`p5.checks.Phase5Checks`), on a class path without any `META-INF/native-image`
  *    entry: only the generated call sites with constant interface arrays register the shapes;
  *  - image B, the dynamic main (`p5.checks.Phase5DynamicMain`), on the full class path: interface arrays built at run
  *    time, so only the generated `reachability-metadata.json` registers the shapes;
  *  - image C, the dynamic main without the JSON: the negative control, which must fail with
  *    `MissingReflectionRegistrationError`.
  *
  * The JVM runs of both mains and images A and B must print identical result lines.
  */
object Phase5 {

  @transient val phase5Native = taskKey[Unit]("Phase 5, check 9: images A (call sites only), B (JSON only), C (neither); JVM and native lines compared")
  @transient val phase5Agent  = taskKey[Unit]("Phase 5, 13.5: the conformance suite under native-image-agent records only proxy shapes and ServiceLoader resources")
  @transient val callOverhead = taskKey[Unit]("Phase 5, 14.4 'Proxy overhead': the loop harness CallOverhead on HotSpot (Graal JIT, C2) and in a native image")

  val Main        = "p5.checks.Phase5Checks"
  val DynamicMain = "p5.checks.Phase5DynamicMain"

  private val NativeImageDir = "META-INF/native-image/"

  /** The class path with every `META-INF/native-image` entry removed: JARs and directories that hold one are copied
    * without it into `dir`; the others are used as they are. Returns the new class path and the removed entries.
    */
  def withoutNativeImageMetadata(cp: Seq[File], dir: File): (Seq[File], Seq[String]) = {
    IO.delete(dir)
    IO.createDirectory(dir)
    val removed = Seq.newBuilder[String]
    val out = cp.zipWithIndex.map { case (entry, i) =>
      if (entry.isFile && entry.getName.endsWith(".jar")) {
        val zip = new ZipFile(entry)
        try {
          val names = zip.entries().asScala.map(_.getName).toVector
          val drop  = names.filter(_.startsWith(NativeImageDir))
          if (drop.forall(_.endsWith("/"))) entry
          else {
            drop.filterNot(_.endsWith("/")).foreach(n => removed += entry.getName + "!/" + n)
            val copy = dir / (i + "-" + entry.getName)
            val zos  = new ZipOutputStream(new FileOutputStream(copy))
            try
              zip.entries().asScala.filterNot(_.getName.startsWith(NativeImageDir)).foreach { e =>
                zos.putNextEntry(new ZipEntry(e.getName))
                if (!e.isDirectory) {
                  val in = zip.getInputStream(e)
                  try zos.write(in.readAllBytes())
                  finally in.close()
                }
                zos.closeEntry()
              }
            finally zos.close()
            copy
          }
        } finally zip.close()
      } else if (entry.isDirectory && (entry / NativeImageDir).isDirectory) {
        val copy = dir / (i + "-" + entry.getName)
        IO.copyDirectory(entry, copy)
        (copy / NativeImageDir ** "*").get().filter(_.isFile).foreach(f => removed += entry.getName + "/" + IO.relativize(copy, f).getOrElse(f.getName))
        IO.delete(copy / NativeImageDir)
        copy
      } else entry
    }
    (out, removed.result())
  }

  def check9(cp: Seq[File], out: File, log: Logger): Unit = {
    IO.createDirectory(out)
    val (stripped, removed) = withoutNativeImageMetadata(cp, out / "stripped-classpath")
    if (removed.isEmpty) sys.error("no generated reachability-metadata.json found on the class path")
    val jvmCallSites = Ap0.runJvm(cp, out, log, Main, "jvm-callsites")
    val jvmDynamic   = Ap0.runJvm(cp, out, log, DynamicMain, "jvm-dynamic")
    val imageA       = Ap0.buildNative(stripped, out, log, Main, "image-a-callsites")
    val imageB       = Ap0.buildNative(cp, out, log, DynamicMain, "image-b-json")
    val imageC       = Ap0.buildNative(stripped, out, log, DynamicMain, "image-c-negative")
    val runA         = Ap0.runNative(imageA, out, log, "image-a-callsites")
    val runB         = Ap0.runNative(imageB, out, log, "image-b-json")
    val runC         = Ap0.runNative(imageC, out, log, "image-c-negative")
    val runs         = Seq(jvmCallSites, jvmDynamic, runA, runB)
    def summary(r: Ap0.RunResult): String =
      f"${r.label}%-18s exit ${r.exitCode}, wall ${r.wallMillis} ms, ${r.stdout.count(_.startsWith("[PASS]"))} PASS, ${r.stdout.count(_.startsWith("[FAIL]"))} FAIL"
    val identical      = runs.forall(_.stdout == jvmCallSites.stdout)
    val negativeFailed = runC.exitCode != 0 && (runC.stdout ++ runC.stderr).exists(_.contains("MissingReflectionRegistrationError"))
    val report = Seq(
      "Check 9 of 17.9 with generated metadata (phase 5): native registration of proxy shapes",
      "classpath entries: " + cp.size + "; generated META-INF/native-image entries removed for images A and C: " + removed.size
    ) ++ removed.map("  removed: " + _) ++ (runs :+ runC).map(summary) ++ Seq(
      f"image-a-callsites  build ${imageA.buildMillis / 1000.0}%.1f s, executable ${imageA.sizeBytes} bytes",
      f"image-b-json       build ${imageB.buildMillis / 1000.0}%.1f s, executable ${imageB.sizeBytes} bytes",
      f"image-c-negative   build ${imageC.buildMillis / 1000.0}%.1f s, executable ${imageC.sizeBytes} bytes",
      "result lines identical (jvm-callsites, jvm-dynamic, image-a-callsites, image-b-json): " + identical,
      "negative control image-c-negative failed with MissingReflectionRegistrationError: " + negativeFailed
    ) ++ runC.stdout.filter(_.startsWith("[FAIL]")).take(3).map(l => "  " + l.take(260)) ++
      Seq("result lines:") ++ jvmCallSites.stdout.map("  " + _)
    IO.write(out / "check9.txt", report.mkString("", "\n", "\n"))
    runs.foreach(r => IO.write(out / (r.label + ".txt"), (r.stdout ++ r.stderr.map("# " + _)).mkString("", "\n", "\n")))
    IO.write(out / "image-c-negative.txt", (runC.stdout ++ runC.stderr.map("# " + _)).mkString("", "\n", "\n"))
    report.foreach(l => log.info("[check9] " + l))
    if (runs.exists(_.exitCode != 0)) sys.error("a conformance run failed; see " + (out / "check9.txt"))
    if (!identical) sys.error("result lines differ between the JVM runs and images A and B; see " + (out / "check9.txt"))
    if (!negativeFailed) sys.error("the negative control did not fail with MissingReflectionRegistrationError; see " + (out / "check9.txt"))
  }

  /** 13.5, JVM row: the conformance suite under `native-image-agent`, restricted to framework and application callers,
    * records only the proxy shapes the modules register and the `ServiceLoader` resources of the framework's three
    * provider types: no method, field, JNI or serialization entry.
    */
  def agentTrace(cp: Seq[File], out: File, expectedShapes: Seq[Seq[String]], log: Logger): Unit = {
    val dir = out / "agent"
    IO.delete(dir)
    IO.createDirectory(dir)
    val filter = dir / "caller-filter.json"
    IO.write(
      filter,
      """{"rules":[{"excludeClasses":"**"},{"includeClasses":"com.anjunar.scalaee.reflection.**"},{"includeClasses":"com.acme.**"},{"includeClasses":"p5.**"}]}"""
    )
    def slashes(f: File) = f.getAbsolutePath.replace('\\', '/')
    val args  = Ap0.argFile(dir / "jvm.args", Seq("-cp", Ap0.classpathString(cp), Main))
    val java  = new File(Ap0.javaHome, if (Ap0.isWindows) "bin/java.exe" else "bin/java")
    val agent = s"-agentlib:native-image-agent=config-output-dir=${slashes(dir / "recorded")},caller-filter-file=${slashes(filter)}"
    val (exit, _) = Ap0.exec(Seq(java.getAbsolutePath, agent, "@" + args.getAbsolutePath), dir / "stdout.txt", dir / "stderr.txt")
    val json      = IO.read(dir / "recorded" / "reachability-metadata.json")
    val globs     = "\"glob\"\\s*:\\s*\"([^\"]+)\"".r.findAllMatchIn(json).map(_.group(1)).toSeq.sorted
    val expectedGlobs = Seq(
      "META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule",
      "META-INF/services/com.anjunar.scalaee.reflection.spi.ProxyModule",
      "META-INF/services/com.anjunar.scalaee.reflection.spi.ReflectionProvider"
    )
    val proxies = "\"proxy\"\\s*:\\s*\\[([^\\]]*)\\]".r.findAllMatchIn(json).map(m => "\"([^\"]+)\"".r.findAllMatchIn(m.group(1)).map(_.group(1)).toSeq).toSeq.sortBy(_.mkString(","))
    // Every entry of the reflection section is a proxy entry.
    val reflectionEntries = "\\{\\s*\"type\"".r.findAllMatchIn(json).size
    val other             = Seq("jni", "serialization", "bundles", "foreign").filter(k => json.contains("\"" + k + "\""))
    val expected          = expectedShapes.sortBy(_.mkString(","))
    val ok = exit == 0 && globs == expectedGlobs && other.isEmpty && proxies == expected && reflectionEntries == proxies.size
    val report = Seq(
      "Agent trace of the phase-5 conformance suite (13.5, JVM row): caller filter com.anjunar.scalaee.reflection.**, com.acme.**, p5.**",
      "exit code " + exit,
      "resources recorded: " + globs.mkString(", "),
      "proxy shapes recorded: " + proxies.map(_.mkString("[", ", ", "]")).mkString(" "),
      "proxy shapes the modules register: " + expected.map(_.mkString("[", ", ", "]")).mkString(" "),
      "reflection entries: " + reflectionEntries + " (all proxy entries: " + (reflectionEntries == proxies.size) + "); other sections: " + other.mkString(", "),
      "result: " + (if (ok) "PASS" else "FAIL"),
      "recorded reachability-metadata.json:"
    ) ++ json.linesIterator.map("  " + _)
    IO.write(dir / "agent-check.txt", report.mkString("", "\n", "\n"))
    report.foreach(l => log.info("[agent] " + l))
    if (!ok) sys.error("agent trace of the phase-5 suite recorded more than the proxy shapes and ServiceLoader resources; see " + (dir / "agent-check.txt"))
  }

  /** 14.4 "Proxy overhead", 11.8: `p5.checks.CallOverhead` in a fresh JVM with the Graal JIT (Oracle GraalVM's default),
    * in one with C2 (`-XX:-UseJVMCICompiler`), and in a native image built with the generated registrations only. The
    * program's lines of each, in `call-overhead.txt`. A measurement, not a check: run it with nothing else building.
    */
  def callOverheadRun(cp: Seq[File], out: File, log: Logger): Unit = {
    val main   = "p5.checks.CallOverhead"
    val graal  = Ap0.runJvm(cp, out, log, main, "call-overhead-graal")
    val c2     = Ap0.runJvm(cp, out, log, main, "call-overhead-c2", jvmOptions = Seq("-XX:-UseJVMCICompiler"))
    val image  = Ap0.buildNative(cp, out, log, main, "call-overhead")
    val native = Ap0.runNative(image, out, log, "call-overhead-native")
    val runs   = Seq("HotSpot, Graal JIT" -> graal, "HotSpot, C2" -> c2, "native image" -> native)
    val text   = runs.flatMap { case (what, r) => ("# " + what + ", exit code " + r.exitCode) +: r.stdout }
    IO.write(out / "call-overhead.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[call-overhead] " + l))
    if (runs.exists(_._2.exitCode != 0)) sys.error("CallOverhead failed; see " + out)
  }
}
