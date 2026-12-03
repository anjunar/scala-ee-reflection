import java.io.File
import java.util.zip.ZipFile

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.util.Logger

/** Phase 5 (docs/phase5/report.md), with generated proxy classes (docs/proxies/generated-proxies.md, milestone 2): the
  * native-image check of proxies (architecture document 13.2, 17.9 check 9) and the agent trace (13.5).
  *
  * Check 9 builds one image of the phase-5 conformance suite with `--exact-reachability-metadata` on a class path that
  * holds no `META-INF/native-image` entry at all: a proxy is an instance of a class the generator wrote, so nothing is
  * registered. Until milestone 2 it built three images (constant interface arrays, the generated JSON, and a negative
  * control without either), because JDK proxy classes are defined at run time and need a registration.
  *
  * The JVM run and the image must print identical result lines.
  */
object Phase5 {

  @transient val phase5Native = taskKey[Unit]("Phase 5, check 9: an image without any reachability metadata; JVM and native lines compared")
  @transient val phase5Agent  = taskKey[Unit]("Phase 5, 13.5: the conformance suite under native-image-agent records only ServiceLoader resources")
  @transient val callOverhead = taskKey[Unit]("Phase 5, 14.4 'Proxy overhead': the loop harness CallOverhead on HotSpot (Graal JIT, C2) and in a native image")
  @transient val phase5Platforms = taskKey[Unit]("Generated proxies, milestone 5: the phase-5 suite on Scala.js (Node.js) and Scala Native, its lines compared with the JVM's")

  val Main = "p5.checks.Phase5Checks"

  private val NativeImageDir = "META-INF/native-image/"

  /** Every `META-INF/native-image` file on the class path, as `<entry>!/<path>` or `<entry>/<path>`. */
  def nativeImageMetadata(cp: Seq[File]): Seq[String] =
    cp.flatMap { entry =>
      if (entry.isFile && entry.getName.endsWith(".jar")) {
        val zip = new ZipFile(entry)
        try zip.entries().asScala.map(_.getName).filter(n => n.startsWith(NativeImageDir) && !n.endsWith("/")).map(entry.getName + "!/" + _).toVector
        finally zip.close()
      } else if (entry.isDirectory && (entry / NativeImageDir).isDirectory)
        (entry / NativeImageDir ** "*").get().filter(_.isFile).map(f => entry.getName + "/" + IO.relativize(entry, f).getOrElse(f.getName))
      else Nil
    }

  def check9(cp: Seq[File], out: File, log: Logger): Unit = {
    IO.delete(out)
    IO.createDirectory(out)
    val metadata = nativeImageMetadata(cp)
    val jvm      = Ap0.runJvm(cp, out, log, Main, "jvm")
    val image    = Ap0.buildNative(cp, out, log, Main, "image")
    val native   = Ap0.runNative(image, out, log, "image")
    val runs     = Seq(jvm, native)
    def summary(r: Ap0.RunResult): String =
      f"${r.label}%-6s exit ${r.exitCode}, wall ${r.wallMillis} ms, ${r.stdout.count(_.startsWith("[PASS]"))} PASS, ${r.stdout.count(_.startsWith("[FAIL]"))} FAIL"
    val identical = native.stdout == jvm.stdout
    val report = Seq(
      "Check 9 of 17.9 with generated proxy classes: proxies in a native image without any reachability metadata",
      "classpath entries: " + cp.size + "; META-INF/native-image files on the class path: " + metadata.size + " (none expected)"
    ) ++ metadata.map("  found: " + _) ++ runs.map(summary) ++ Seq(
      f"image  build ${image.buildMillis / 1000.0}%.1f s, executable ${image.sizeBytes} bytes",
      "result lines identical (jvm, image): " + identical
    ) ++ Seq("result lines:") ++ jvm.stdout.map("  " + _)
    IO.write(out / "check9.txt", report.mkString("", "\n", "\n"))
    runs.foreach(r => IO.write(out / (r.label + ".txt"), (r.stdout ++ r.stderr.map("# " + _)).mkString("", "\n", "\n")))
    report.foreach(l => log.info("[check9] " + l))
    if (metadata.nonEmpty) sys.error("the class path holds reachability metadata; see " + (out / "check9.txt"))
    if (runs.exists(_.exitCode != 0)) sys.error("a conformance run failed; see " + (out / "check9.txt"))
    if (!identical) sys.error("result lines differ between the JVM and the image; see " + (out / "check9.txt"))
  }

  /** 13.5, JVM row: the conformance suite under `native-image-agent`, restricted to framework and application callers,
    * records only the `ServiceLoader` resources of the framework's two provider types: no proxy, method, field, JNI or
    * serialization entry (until milestone 2 of the generated proxies it recorded one proxy entry per registered shape
    * and a third provider type, `ProxyModule`). The run sets `p5.checks.agent`, so check 26 (phase 6a), which serialises
    * on purpose, is skipped here.
    */
  def agentTrace(cp: Seq[File], out: File, log: Logger): Unit = {
    val dir = out / "agent"
    IO.delete(dir)
    IO.createDirectory(dir)
    val filter = dir / "caller-filter.json"
    IO.write(
      filter,
      """{"rules":[{"excludeClasses":"**"},{"includeClasses":"com.anjunar.scalaee.reflection.**"},{"includeClasses":"com.acme.**"},{"includeClasses":"p5.**"}]}"""
    )
    def slashes(f: File) = f.getAbsolutePath.replace('\\', '/')
    val args  = Ap0.argFile(dir / "jvm.args", Seq("-Dp5.checks.agent=true", "-cp", Ap0.classpathString(cp), Main))
    val java  = new File(Ap0.javaHome, if (Ap0.isWindows) "bin/java.exe" else "bin/java")
    val agent = s"-agentlib:native-image-agent=config-output-dir=${slashes(dir / "recorded")},caller-filter-file=${slashes(filter)}"
    val (exit, _) = Ap0.exec(Seq(java.getAbsolutePath, agent, "@" + args.getAbsolutePath), dir / "stdout.txt", dir / "stderr.txt")
    val json      = IO.read(dir / "recorded" / "reachability-metadata.json")
    val globs     = "\"glob\"\\s*:\\s*\"([^\"]+)\"".r.findAllMatchIn(json).map(_.group(1)).toSeq.sorted
    val expectedGlobs = Seq(
      "META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule",
      "META-INF/services/com.anjunar.scalaee.reflection.spi.ReflectionProvider"
    )
    val proxies           = "\"proxy\"".r.findAllMatchIn(json).size
    val reflectionEntries = "\\{\\s*\"type\"".r.findAllMatchIn(json).size
    val other             = Seq("jni", "serialization", "bundles", "foreign").filter(k => json.contains("\"" + k + "\""))
    val ok                = exit == 0 && globs == expectedGlobs && other.isEmpty && proxies == 0 && reflectionEntries == 0
    val report = Seq(
      "Agent trace of the phase-5 conformance suite (13.5, JVM row): caller filter com.anjunar.scalaee.reflection.**, com.acme.**, p5.**",
      "exit code " + exit,
      "resources recorded: " + globs.mkString(", "),
      "proxy entries: " + proxies + " (none expected: every proxy class is generated)",
      "reflection entries: " + reflectionEntries + " (none expected); other sections: " + other.mkString(", "),
      "result: " + (if (ok) "PASS" else "FAIL"),
      "recorded reachability-metadata.json:"
    ) ++ json.linesIterator.map("  " + _)
    IO.write(dir / "agent-check.txt", report.mkString("", "\n", "\n"))
    report.foreach(l => log.info("[agent] " + l))
    if (!ok) sys.error("agent trace of the phase-5 suite recorded more than the ServiceLoader resources; see " + (dir / "agent-check.txt"))
  }

  /** 14.4 "Proxy overhead", 11.8: `p5.checks.CallOverhead` in a fresh JVM with the Graal JIT (Oracle GraalVM's default),
    * in one with C2 (`-XX:-UseJVMCICompiler`), and in a native image with only the JDK-proxy baseline registered. The
    * program's lines of each, in `call-overhead.txt`. A measurement, not a check: run it with nothing else building.
    */
  def callOverheadRun(cp: Seq[File], out: File, log: Logger): Unit = {
    val main   = "p5.checks.CallOverhead"
    val graal  = Ap0.runJvm(cp, out, log, main, "call-overhead-graal")
    val c2     = Ap0.runJvm(cp, out, log, main, "call-overhead-c2", jvmOptions = Seq("-XX:-UseJVMCICompiler"))
    // The JDK-proxy baseline needs a registration in the image. Generated proxies need none (milestone 2) and the
    // generator writes none (milestone 4), so the harness supplies the baseline's in a directory of its own.
    val baseline = out / "jdk-proxy-baseline"
    IO.write(baseline / "META-INF" / "native-image" / "p5" / "call-overhead" / "reachability-metadata.json",
      """{ "reflection": [ { "type": { "proxy": ["com.acme.proxy.Exotic"] } } ] }""" + "\n")
    val image  = Ap0.buildNative(cp :+ baseline, out, log, main, "call-overhead")
    val native = Ap0.runNative(image, out, log, "call-overhead-native")
    val runs   = Seq("HotSpot, Graal JIT" -> graal, "HotSpot, C2" -> c2, "native image" -> native)
    val text   = runs.flatMap { case (what, r) => ("# " + what + ", exit code " + r.exitCode) +: r.stdout }
    IO.write(out / "call-overhead.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[call-overhead] " + l))
    if (runs.exists(_._2.exitCode != 0)) sys.error("CallOverhead failed; see " + out)
  }

  /** Generated proxies, milestone 5: the suite on Scala.js (fastLinkJS, Node.js) and as a Scala Native executable, its
    * lines compared with the JVM's (the native image is compared by `phase5Checks`). Every line must equal the JVM's,
    * but for the differences the platforms declare, each of which this method writes out exactly:
    *
    *  - check 12 (a Java interface in a shape) is skipped: Java sources compile for neither platform, so the shape
    *    [Counter, JNamed] does not exist there; check 9 lists one registered shape fewer, without it; the RESULT line
    *    counts the checks skipped there;
    *  - check 26 (serialisation of generated proxies, phase 6a) is skipped: neither platform has Java serialisation;
    *  - on Scala.js, check 3 does not proceed on another thread: there are no threads.
    */
  def platforms(jvmClasspath: Seq[File], jsMain: File, nativeExecutable: File, out: File, log: Logger): Unit = {
    import scala.sys.process.*
    IO.delete(out)
    IO.createDirectory(out)
    def run(label: String, command: Seq[String]): (Int, Seq[String]) = {
      val stdout = new StringBuilder
      val stderr = new StringBuilder
      val t0     = System.nanoTime()
      val code   = Process(command).!(ProcessLogger(l => stdout ++= l ++= "\n", l => stderr ++= l ++= "\n"))
      IO.write(out / s"$label.txt", stdout.toString)
      IO.write(out / s"$label-stderr.txt", stderr.toString)
      log.info(s"[phase5-platforms] $label: exit $code, ${(System.nanoTime() - t0) / 1000000} ms")
      (code, stdout.toString.linesIterator.toVector)
    }
    val jvm    = Ap0.runJvm(jvmClasspath, out, log, Main, "jvm")
    val (jsCode, js)         = run("js", Seq("node", jsMain.getAbsolutePath))
    val (nativeCode, native) = run("native", Seq(nativeExecutable.getAbsolutePath))
    val JavaShape = " [Counter, JNamed]"
    val Shapes    = """^\[PASS\] 09 (.*?): (\d+) registered shapes instantiated: (.*)$""".r
    val Result    = """^RESULT: (\d+) passed, 0 failed$""".r
    val Threaded  = "proceed on another thread ran the method there (A-15)"
    def expected(platform: String, line: String): Either[String, String] = line match {
      case Shapes(title, n, rest) if rest.contains(JavaShape) => Right(s"[PASS] 09 $title: ${n.toInt - 1} registered shapes instantiated: ${rest.replace(JavaShape, "")}")
      case l if l.startsWith("[PASS] 12 ")                    => Left("[SKIP] 12 Java interfaces as members of shapes: ")
      case l if l.startsWith("[PASS] 26 ")                    => Left("[SKIP] 26 serialisation of generated proxies: ")
      case Result(n)                                          => Right(s"RESULT: ${n.toInt - 2} passed, 0 failed, 2 skipped (12, 26)")
      case l if platform == "js" && l.startsWith("[PASS] 03 ") && l.contains(Threaded) =>
        Right(l.replace(Threaded, "proceed on another thread not tried: no threads on Scala.js (A-15)"))
      case l => Right(l)
    }
    def compare(platform: String, lines: Seq[String]): (Seq[String], Int) = {
      var declared = 0
      val problems = (0 until math.max(jvm.stdout.size, lines.size)).flatMap { i =>
        (jvm.stdout.lift(i), lines.lift(i)) match {
          case (Some(j), Some(p)) =>
            val ok = expected(platform, j) match {
              case Right(e)     => p == e
              case Left(prefix) => p.startsWith(prefix)
            }
            if (ok && p != j) declared += 1
            if (ok) None else Some(s"$platform line ${i + 1}: jvm $j | $platform $p")
          case (j, p) => Some(s"$platform line ${i + 1}: jvm ${j.getOrElse("<none>")} | $platform ${p.getOrElse("<none>")}")
        }
      }
      (problems, declared)
    }
    val (jsProblems, jsDeclared)         = compare("js", js)
    val (nativeProblems, nativeDeclared) = compare("native", native)
    def counts(lines: Seq[String]) =
      s"${lines.count(_.startsWith("[PASS]"))} PASS, ${lines.count(_.startsWith("[SKIP]"))} SKIP, ${lines.count(_.startsWith("[FAIL]"))} FAIL"
    val pass = jvm.exitCode == 0 && jsCode == 0 && nativeCode == 0 && jsProblems.isEmpty && nativeProblems.isEmpty
    val summary = Seq(
      "Phase-5 suite on four platforms (generated proxies, milestone 5): JVM, Scala.js (Node.js), Scala Native here; the native image in phase5Checks",
      s"jvm    exit ${jvm.exitCode}, ${counts(jvm.stdout)}",
      s"js     exit $jsCode, ${counts(js)}; lines differing from the JVM's as declared: $jsDeclared",
      s"native exit $nativeCode, ${counts(native)}; lines differing from the JVM's as declared: $nativeDeclared",
      if (pass) "result: PASS, every other line identical to the JVM's" else s"result: FAIL, ${jsProblems.size + nativeProblems.size} undeclared differences"
    ) ++ jsProblems ++ nativeProblems ++ Seq("declared differences:") ++
      Seq("js" -> js, "native" -> native).flatMap { case (p, lines) =>
        lines.zip(jvm.stdout).collect { case (l, j) if l != j => s"  $p: $l" }
      }
    IO.write(out / "summary.txt", summary.mkString("", "\n", "\n"))
    summary.foreach(l => log.info("[phase5-platforms] " + l))
    if (!pass) sys.error("phase-5 suite: the platforms differ beyond the declared differences, or a run failed; see " + (out / "summary.txt"))
  }
}
