import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.util.Logger

/** AP0-P build code: JVM runs, native images and the comparisons of architecture section 17.9, checks 9 and 10.
  *
  * Images (all with `--exact-reachability-metadata`, `-J-Xmx8g`, no `-H:` configuration directory):
  *
  *  - A, call sites only: main `ConformanceMain`; the classpath has no `reachability-metadata.json`; proxies are
  *    created through the generated module switch with constant interface arrays.
  *  - B, JSON only: main `ConformanceDynamicMain`, which builds interface arrays at run time (the module call sites are
  *    unreachable); the generated `reachability-metadata.json` is on the classpath.
  *  - C, negative control: like B without the JSON. Must fail with `MissingReflectionRegistrationError`.
  */
object ProxyPoc {

  val MainCallSites = "com.acme.proxy.app.ConformanceMain"
  val MainDynamic   = "com.acme.proxy.app.ConformanceDynamicMain"

  // Side-effecting tasks: never served from sbt 2's task cache.
  @transient val pocClasspath  = taskKey[Seq[File]]("Run-time classpath of the AP0-P conformance main")
  @transient val jsonDirectory = settingKey[File]("Directory holding META-INF/native-image/.../reachability-metadata.json")
  @transient val check9        = taskKey[Unit]("JVM runs, native images A (call sites), B (JSON) and C (negative control), comparison")
  @transient val jvmOnly       = taskKey[Unit]("Runs both conformance mains on the JVM and compares their result lines")
  @transient val agentTrace    = taskKey[Unit]("13.5: conformance main under native-image-agent, framework and fixture callers only")
  @transient val proxyScan     = taskKey[Unit]("ADR-007 forbidden-API scan with the proxy-boundary allowances")

  final case class RunResult(label: String, stdout: Seq[String], stderr: Seq[String], exitCode: Int, wallMillis: Long)
  final case class NativeBuild(label: String, executable: File, buildMillis: Long, sizeBytes: Long, log: Seq[String])

  def isWindows: Boolean = sys.props("os.name").toLowerCase.contains("windows")

  def javaHome: File =
    sys.env.get("JAVA_HOME").map(new File(_)).filter(_.isDirectory).getOrElse(new File(sys.props("java.home")))

  def tool(name: String): File = {
    val candidates =
      if (isWindows) Seq(new File(javaHome, s"bin/$name.cmd"), new File(javaHome, s"bin/$name.exe"))
      else Seq(new File(javaHome, s"bin/$name"))
    candidates.find(_.isFile).getOrElse(sys.error(s"$name not found under $javaHome (JAVA_HOME must point to a GraalVM)"))
  }

  def javaExe: File = new File(javaHome, if (isWindows) "bin/java.exe" else "bin/java")

  def classpathString(cp: Seq[File]): String = cp.map(_.getAbsolutePath).mkString(File.pathSeparator)

  def argFile(file: File, args: Seq[String]): File = {
    def quote(a: String): String = "\"" + a.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    IO.createDirectory(file.getParentFile)
    Files.write(file.toPath, args.map(quote).mkString("\n").getBytes(StandardCharsets.UTF_8))
    file
  }

  def exec(command: Seq[String], out: File, err: File): (Int, Long) = {
    val pb = new java.lang.ProcessBuilder(command.asJava)
    pb.redirectOutput(out)
    pb.redirectError(err)
    pb.redirectInput(java.lang.ProcessBuilder.Redirect.from(new File(if (isWindows) "NUL" else "/dev/null")))
    val start = System.nanoTime()
    val exit  = pb.start().waitFor()
    (exit, (System.nanoTime() - start) / 1000000L)
  }

  def lines(file: File): Seq[String] =
    if (file.isFile) Files.readAllLines(file.toPath, StandardCharsets.UTF_8).asScala.toSeq else Seq.empty

  /** Every `META-INF/native-image/` entry on the classpath: the call-site image must have none. */
  def nativeImageEntries(cp: Seq[File]): Seq[String] =
    cp.flatMap { f =>
      if (f.isFile && f.getName.endsWith(".jar")) {
        val zip = new java.util.zip.ZipFile(f)
        try zip.entries().asScala.map(_.getName).filter(_.startsWith("META-INF/native-image/")).map(e => f.getName + "!" + e).toList
        finally zip.close()
      } else if (f.isDirectory) {
        val d = new File(f, "META-INF/native-image")
        if (d.isDirectory) {
          val s = Files.walk(d.toPath)
          try s.iterator().asScala.filter(Files.isRegularFile(_)).map(p => f.getName + ":" + f.toPath.relativize(p).toString.replace('\\', '/')).toList
          finally s.close()
        } else Nil
      } else Nil
    }

  def runJvm(label: String, cp: Seq[File], main: String, jvmOptions: Seq[String], out: File, log: Logger): RunResult = {
    IO.createDirectory(out)
    val args         = argFile(out / s"$label.args", Seq("-cp", classpathString(cp), main))
    val (exit, wall) = exec(Seq(javaExe.getAbsolutePath) ++ jvmOptions ++ Seq("@" + args.getAbsolutePath), out / s"$label-stdout.txt", out / s"$label-stderr.txt")
    val result       = RunResult(label, lines(out / s"$label-stdout.txt"), lines(out / s"$label-stderr.txt"), exit, wall)
    show(result, log)
    result
  }

  def buildNative(label: String, cp: Seq[File], main: String, extra: Seq[String], out: File, log: Logger): NativeBuild = {
    IO.createDirectory(out)
    val exeBase = out / label
    val options = Seq("-cp", classpathString(cp), "-J-Xmx8g", "--exact-reachability-metadata", "-H:+ReportExceptionStackTraces") ++
      extra ++ Seq("-o", exeBase.getAbsolutePath, main)
    val args = argFile(out / s"$label-native-image.args", options)
    log.info(s"[$label] native-image ${options.filterNot(_ == classpathString(cp)).mkString(" ")} (classpath: ${cp.size} entries)")
    val (exit, wall) = exec(Seq(tool("native-image").getAbsolutePath, "@" + args.getAbsolutePath), out / s"$label-build.log", out / s"$label-build.err")
    val buildLog     = lines(out / s"$label-build.log") ++ lines(out / s"$label-build.err")
    if (exit != 0) {
      buildLog.takeRight(60).foreach(l => log.error(s"[$label native-image] $l"))
      sys.error(s"native-image $label failed with exit code $exit; see ${out / s"$label-build.log"}")
    }
    buildLog.filter(l => l.contains("Finished generating") || l.contains("executable") || l.contains("Warning") || l.contains("warning")).foreach(l => log.info(s"[$label native-image] ${l.trim}"))
    val exe = if (isWindows) new File(exeBase.getPath + ".exe") else exeBase
    log.info(f"[$label] native build: ${wall / 1000.0}%.1f s, executable ${exe.length() / (1024.0 * 1024.0)}%.2f MiB")
    NativeBuild(label, exe, wall, exe.length(), buildLog)
  }

  def runNative(build: NativeBuild, args: Seq[String], out: File, log: Logger): RunResult = {
    val (exit, wall) = exec(Seq(build.executable.getAbsolutePath) ++ args, out / s"${build.label}-stdout.txt", out / s"${build.label}-stderr.txt")
    val result       = RunResult(build.label, lines(out / s"${build.label}-stdout.txt"), lines(out / s"${build.label}-stderr.txt"), exit, wall)
    show(result, log)
    result
  }

  def show(r: RunResult, log: Logger): Unit = {
    r.stdout.foreach(l => log.info(s"[${r.label}] $l"))
    r.stderr.filterNot(_.startsWith("# mapped")).take(40).foreach(l => log.info(s"[${r.label} stderr] $l"))
    log.info(s"[${r.label}] exit code ${r.exitCode}, process wall time ${r.wallMillis} ms")
  }

  private def diff(a: RunResult, b: RunResult): Seq[String] = {
    val n = math.max(a.stdout.size, b.stdout.size)
    (0 until n).flatMap { i =>
      val x = a.stdout.lift(i).getOrElse("<missing>")
      val y = b.stdout.lift(i).getOrElse("<missing>")
      if (x != y) Seq(s"line ${i + 1}:", s"  ${a.label}: $x", s"  ${b.label}: $y") else Nil
    }
  }

  def jvmCompare(cp: Seq[File], out: File, log: Logger): Unit = {
    val a = runJvm("jvm-callsites", cp, MainCallSites, Nil, out, log)
    val b = runJvm("jvm-dynamic", cp, MainDynamic, Nil, out, log)
    val d = diff(a, b)
    d.foreach(l => log.error(l))
    if (d.nonEmpty || a.exitCode != 0 || b.exitCode != 0) sys.error("JVM conformance failed or the two mains differ")
    log.success("JVM: both conformance mains pass with identical result lines")
  }

  /** Check 9 end to end. Writes `check9.txt` into `out`. */
  def check9Run(cp: Seq[File], json: File, out: File, log: Logger): Unit = {
    val report = new StringBuilder
    def note(s: String): Unit = { report.append(s).append('\n'); log.info("[check9] " + s) }

    val entries = nativeImageEntries(cp)
    note(s"classpath entries: ${cp.size}; META-INF/native-image entries on the classpath of image A: ${if (entries.isEmpty) "none" else entries.mkString(", ")}")
    if (entries.nonEmpty) sys.error("image A must be built without any reachability metadata on the classpath")
    val jsonEntries = nativeImageEntries(cp :+ json).diff(entries)
    note(s"image B adds: ${jsonEntries.mkString(", ")}")

    val jvmA = runJvm("jvm-callsites", cp, MainCallSites, Nil, out, log)
    val jvmB = runJvm("jvm-dynamic", cp, MainDynamic, Nil, out, log)

    val imgA = buildNative("image-a-callsites", cp, MainCallSites, Nil, out, log)
    val runA = runNative(imgA, Nil, out, log)
    val imgB = buildNative("image-b-json", cp :+ json, MainDynamic, Nil, out, log)
    val runB = runNative(imgB, Nil, out, log)
    val imgC = buildNative("image-c-negative", cp, MainDynamic, Nil, out, log)
    val runC = runNative(imgC, Nil, out, log)

    for (r <- Seq(jvmA, jvmB, runA, runB, runC)) note(f"${r.label}%-18s exit ${r.exitCode}, wall ${r.wallMillis} ms, ${r.stdout.count(_.startsWith("[PASS]"))} PASS, ${r.stdout.count(_.startsWith("[FAIL]"))} FAIL")
    for (b <- Seq(imgA, imgB, imgC)) note(f"${b.label}%-18s build ${b.buildMillis / 1000.0}%.1f s, executable ${b.sizeBytes} bytes")

    val d = diff(jvmA, jvmB) ++ diff(jvmA, runA) ++ diff(jvmA, runB)
    note(s"result lines identical (jvm-callsites, jvm-dynamic, image-a-callsites, image-b-json): ${d.isEmpty}")
    d.foreach(note)
    val missing = runC.stderr.exists(_.contains("MissingReflectionRegistrationError")) || runC.stdout.exists(_.contains("MissingReflectionRegistrationError"))
    note(s"negative control image-c-negative failed with MissingReflectionRegistrationError: $missing")
    runC.stdout.filter(_.startsWith("[FAIL]")).foreach(l => note("  " + l.take(300)))
    runC.stderr.filter(_.contains("MissingReflectionRegistrationError")).take(3).foreach(l => note("  " + l.take(400)))
    IO.write(out / "check9.txt", report.toString)
    val ok = d.isEmpty && Seq(jvmA, jvmB, runA, runB).forall(_.exitCode == 0) && runC.exitCode != 0 && missing
    if (!ok) sys.error("check 9 failed; see " + (out / "check9.txt"))
    log.success("check 9: call-site image and JSON image pass with the JVM's result lines; the negative control fails as expected")
  }

  // ------------------------------------------------------------------------------------------------ check 11

  @transient val sizeMeasure  = taskKey[Unit]("Check 11: native executable size with 1, 10 and 100 shapes (proxies vs. descriptors only)")
  @transient val firstCall    = taskKey[Unit]("Check 11: first call per shape on HotSpot (5 fresh JVMs) and in a native image")
  @transient val overhead     = taskKey[Unit]("Check 11: per-call overhead, loop harness, native image and JVM")

  private def sizeLines(b: NativeBuild): Seq[String] =
    b.log.map(_.trim).filter(l => l.contains("for code area") || l.contains("for image heap") || l.contains("in total") || l.contains("Produced artifacts") || l.contains("Finished generating"))

  def sizeRun(classpaths: Seq[(Int, Seq[File])], out: File, log: Logger): Unit = {
    val report = new StringBuilder
    def note(s: String): Unit = { report.append(s).append('\n'); log.info("[size] " + s) }
    val rows = for ((n, cp) <- classpaths) yield {
      val bp = buildNative(s"size$n-proxies", cp, "sz.ProxyMain", Nil, out, log)
      val rp = runNative(bp, Nil, out, log)
      val bm = buildNative(s"size$n-metadata", cp, "sz.MetadataMain", Nil, out, log)
      val rm = runNative(bm, Nil, out, log)
      note(s"n=$n proxies:  ${bp.sizeBytes} bytes, build ${bp.buildMillis / 1000} s, exit ${rp.exitCode}: ${rp.stdout.mkString(" ")}")
      sizeLines(bp).foreach(l => note("    " + l))
      note(s"n=$n metadata: ${bm.sizeBytes} bytes, build ${bm.buildMillis / 1000} s, exit ${rm.exitCode}: ${rm.stdout.mkString(" ")}")
      sizeLines(bm).foreach(l => note("    " + l))
      if (rp.exitCode != 0 || rm.exitCode != 0) sys.error(s"size run for n=$n failed")
      (n, bp.sizeBytes, bm.sizeBytes)
    }
    note("")
    note("n      proxies [bytes]  descriptors only [bytes]  difference [bytes]")
    for ((n, p, m) <- rows) note(f"$n%-6d $p%15d  $m%24d  ${p - m}%18d")
    if (rows.size >= 2) {
      val (n1, p1, m1) = rows.head
      val (n2, p2, m2) = rows.last
      note(f"marginal per shape between n=$n1 and n=$n2: proxies ${(p2 - p1).toDouble / (n2 - n1)}%.0f bytes, descriptors only ${(m2 - m1).toDouble / (n2 - n1)}%.0f bytes, proxy share ${((p2 - m2) - (p1 - m1)).toDouble / (n2 - n1)}%.0f bytes")
    }
    IO.write(out / "size.txt", report.toString)
  }

  def firstCallRun(cp: Seq[File], out: File, log: Logger): Unit = {
    val report = new StringBuilder
    def note(s: String): Unit = { report.append(s).append('\n'); log.info("[first-call] " + s) }
    for (k <- 1 to 5) {
      val r = runJvm(s"firstcall-jvm-$k", cp, "sz.FirstCallMain", Nil, out, log)
      note(s"HotSpot run $k (fresh JVM, wall ${r.wallMillis} ms):")
      r.stdout.foreach(l => note("  " + l))
    }
    val b = buildNative("firstcall-native", cp, "sz.FirstCallMain", Nil, out, log)
    val r = runNative(b, Nil, out, log)
    note(s"native image (wall ${r.wallMillis} ms):")
    r.stdout.foreach(l => note("  " + l))
    IO.write(out / "first-call.txt", report.toString)
  }

  def overheadRun(cp: Seq[File], out: File, log: Logger): Unit = {
    val report = new StringBuilder
    def note(s: String): Unit = { report.append(s).append('\n'); log.info("[overhead] " + s) }
    val j = runJvm("overhead-jvm", cp, "com.acme.proxy.app.CallOverhead", Nil, out, log)
    j.stdout.foreach(note)
    val b = buildNative("overhead-native", cp, "com.acme.proxy.app.CallOverhead", Nil, out, log)
    val r = runNative(b, Nil, out, log)
    r.stdout.foreach(note)
    if (j.exitCode != 0 || r.exitCode != 0) sys.error("overhead run failed")
    IO.write(out / "overhead.txt", report.toString)
  }

  /** 13.5, JVM row, with a caller filter for framework, generated and fixture classes. */
  def agentTraceRun(cp: Seq[File], out: File, log: Logger): Unit = {
    val dir = out / "agent"
    IO.delete(dir)
    IO.createDirectory(dir)
    val filter = dir / "caller-filter.json"
    IO.write(filter, """{"rules":[{"excludeClasses":"**"},{"includeClasses":"anjunar.reflection.**"},{"includeClasses":"com.acme.**"}]}""")
    def slashes(f: File) = f.getAbsolutePath.replace('\\', '/')
    val agent = s"-agentlib:native-image-agent=config-output-dir=${slashes(dir / "recorded")},caller-filter-file=${slashes(filter)}"
    val r     = runJvm("agent", cp, MainCallSites, Seq(agent), dir, log)
    val json  = IO.read(dir / "recorded" / "reachability-metadata.json")
    json.linesIterator.foreach(l => log.info("[agent] " + l))
    if (r.exitCode != 0) sys.error("conformance main failed under the agent")
    // Expected (13.5): the two ServiceLoader resources and exactly the generated proxy shapes; nothing else.
    val flat     = json.replaceAll("\\s+", "")
    val globs    = "\"glob\":\"([^\"]+)\"".r.findAllMatchIn(flat).map(_.group(1)).toSeq.sorted
    val proxies  = "\"proxy\":\\[([^\\]]*)\\]".r.findAllMatchIn(flat).map(_.group(1).replace("\"", "")).toSeq.sorted
    val expected = Seq("com.acme.proxy.Auditable,com.acme.proxy.UserRepo", "com.acme.proxy.Exotic", "com.acme.proxy.Greeter", "com.acme.proxy.RemoteCatalog")
    val members  = Seq("\"methods\"", "\"fields\"", "\"allDeclared", "\"allPublic", "\"jni\"", "\"serialization\"").filter(flat.contains)
    val ok = globs == Seq("META-INF/services/anjunar.reflection.spi.MetadataModule", "META-INF/services/anjunar.reflection.spi.ReflectionProvider") &&
      proxies == expected && members.isEmpty
    IO.write(dir / "agent-check.txt", s"resources: $globs\nproxy shapes: $proxies\nmember or other entries: $members\nresult: ${if (ok) "PASS" else "FAIL"}\n")
    if (!ok) sys.error(s"agent recorded more than expected: resources $globs, proxies $proxies, other $members")
    log.success("agent trace: only the two ServiceLoader resources and the four generated proxy shapes were recorded")
  }
}
