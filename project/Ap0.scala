import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

import scala.jdk.CollectionConverters.*

import sbt.*
import sbt.util.Logger

/** AP0 build code: runs the conformance main on the JVM and as a native executable and compares the result lines.
  *
  * The native executable is built from the run-time classpath only, with `--exact-reachability-metadata` and without
  * any reachability metadata file (architecture document, sections 13.2, 13.3 and 17.4 requirement 9).
  */
object Ap0 {

  val ConformanceMain = "com.acme.app.Conformance"

  /** 13.4 (phase 6b, docs/phase6/performance.md section 5): the options under which the registry is assembled while the
    * image is built and stored in the image heap. The registry is made of Scala collections, so the Scala library is
    * initialised at build time with the framework's packages (the API, the runtime and the generated `Module` classes);
    * the framework's packages alone are rejected by the image builder. An opt-in of the application, not a default.
    */
  val BuildTimeInit: Seq[String] = Seq("--initialize-at-build-time=com.anjunar.scalaee.reflection,scala")

  /** Review finding F9 of docs/phase6/freeze.md: a registry that fails to assemble while the image is built (here a
    * conflict of 9.6, `dup.conflict.Main` of ap0-dup-conflict) fails the image build, naming the error, unless the image
    * build sets the strict property to `false`; then the image builds, starts, and its registry keeps the warning.
    * Writes `build-time-init-conflict.txt` with one PASS or FAIL line per check, and fails on a FAIL.
    */
  def buildTimeInitConflict(cp: Seq[File], out: File, log: Logger): Unit = {
    IO.delete(out)
    IO.createDirectory(out)
    val main     = "dup.conflict.Main"
    val failing  = "conflict-strict"
    val attempt  = scala.util.Try(buildNative(cp, out, log, main, failing, BuildTimeInit))
    val failLog  = (lines(out / (failing + ".native-image-build.log")) ++ lines(out / (failing + ".native-image-build.err"))).mkString("\n")
    val lenient  = "conflict-lenient"
    val build    = buildNative(cp, out, log, main, lenient, BuildTimeInit :+ "-Dcom.anjunar.scalaee.reflection.strict=false")
    val buildLog = (lines(out / (lenient + ".native-image-build.log")) ++ lines(out / (lenient + ".native-image-build.err"))).mkString("\n")
    val native   = runNative(build, out, log, "conflict-lenient-native")
    val jvm      = runJvm(cp, out, log, main, "conflict-jvm")
    val warning  = "warning RegistryConflict: dup/lib/Common# is adopted by modules 'com_anjunar_ap0_dup_a' (fingerprint "
    val checks = Seq(
      "without the property the image build fails" -> attempt.isFailure,
      "... naming the RegistryConflictException and the class" -> (failLog.contains("RegistryConflictException") && failLog.contains("dup/lib/Common# is adopted by modules")),
      "... and that strict mode applies while the image is built" -> failLog.contains("assembled while the native image is built"),
      "with -Dcom.anjunar.scalaee.reflection.strict=false the image builds, the warning in the build output" -> buildLog.contains(warning),
      "the image starts with exit code 0" -> (native.exitCode == 0),
      "its lines are the JVM's (registry started, a describes dup.lib.Common, one warning kept)" -> (native.stdout == jvm.stdout && jvm.stdout.contains("conflict warnings in the registry: 1")),
      "no warning on standard error when the image runs (it was the build's)" -> !native.stderr.exists(_.contains("RegistryConflict"))
    )
    val report = Seq("Registry initialised at image build time with a registry conflict (13.4, 9.6; review finding F9)") ++
      checks.map { case (what, ok) => (if (ok) "PASS  " else "FAIL  ") + what } ++
      Seq("JVM:") ++ jvm.stdout.map("  " + _) ++ Seq("native (lenient build):") ++ native.stdout.map("  " + _) ++
      Seq("failing build, lines naming the error:") ++ failLog.linesIterator.filter(l => l.contains("RegistryConflict") || l.contains("Error:")).take(12).map("  " + _).toSeq
    IO.writeLines(out / "build-time-init-conflict.txt", report)
    report.foreach(l => log.info(l))
    if (checks.exists(!_._2)) sys.error(s"build-time initialisation with a registry conflict: a check failed; see ${out / "build-time-init-conflict.txt"}")
    log.success("build-time initialisation with a registry conflict: all checks passed")
  }

  // All AP0 tasks have side effects (processes, files); they must never be served from sbt 2's task cache.
  @transient val conformanceClasspath = taskKey[Seq[File]]("Run-time classpath of the AP0 conformance main")
  @transient val jvmConformance       = taskKey[RunResult]("Runs the AP0 conformance main on the JVM (separate process)")
  @transient val nativeImage          = taskKey[NativeBuild]("Builds the AP0 conformance main as a native executable")
  @transient val nativeConformance    = taskKey[RunResult]("Runs the native AP0 conformance executable")
  @transient val nativeCompare        = taskKey[Unit]("Runs the conformance main on the JVM and natively and compares the result lines")
  @transient val nativeCompareBuildTimeInit = taskKey[Unit]("13.4 (phase 6b): the conformance main in a native image whose registry is initialised at image build time, result lines compared with the JVM's")
  @transient val forbiddenApiCheck    = taskKey[Unit]("ADR-007: scans api, runtime and metadata class files for forbidden APIs")
  @transient val agentTrace           = taskKey[Unit]("13.5: runs the conformance main under native-image-agent, restricted to framework and application callers")
  @transient val measureNative        = taskKey[Unit]("17.5: native build time and size with and without metadata; time to first descriptor on JVM and native")
  @transient val noModuleCheck        = taskKey[Unit]("F10: runtime without any metadata module behaves the same on the JVM and in a native image")
  @transient val noModuleLookup       = taskKey[Unit]("Phase 3: without any metadata module the registry is empty and a failed lookup names the plugin, JVM and native image")
  @transient val registryDump         = taskKey[Seq[File]]("Equivalence oracle: full registry dump through the public API (docs/phase1/abi2.md)")
  @transient val largeCheck           = taskKey[Unit]("10.7: a class with 1,000 members or a module with 10,000 classes builds and its registry loads on the JVM")

  // First written for the AP0-R prototype (docs/ap0r/prototype.md); static checks and measurements since ADR-026
  @transient val registryDumpNative   = taskKey[Seq[File]]("Registry dump of the synthetic module on the JVM and in a native image")
  @transient val differentialCalls    = taskKey[Seq[File]]("Calls every member of the registry on the JVM and in a native image; result lines per call")
  @transient val extChecks            = taskKey[Unit]("Extension checks (categories the dispatchers refuse, persistence scenario) on the JVM and in a native image")
  @transient val benchRun             = taskKey[Unit]("Warm cost per operation: HotSpot with the Graal JIT, HotSpot with C2, native image")
  @transient val memoryRun            = taskKey[Unit]("Heap and metaspace retained by the registry of the synthetic module")

  // docs/phase1/annotations-and-private-access.md
  @transient val annotationChecks     = taskKey[Unit]("8.7: effective annotations on the JVM and in a native image, result lines compared")
  @transient val annotationViews      = taskKey[Unit]("8.7, Q-20: the effective views the incremental scenario compares, JVM only")
  @transient val extChecksJvm         = taskKey[Unit]("ADR-027: the corpus checks on the JVM only (incremental scenario of private access)")
  @transient val phase1Checks         = taskKey[Unit]("Phase 1: update, defaults, arrays, by-name parameters, member categories and errors on the JVM and in a native image")
  @transient val phase1ChecksJvm      = taskKey[Unit]("Phase 1 checks on the JVM only")
  @transient val concurrencyCheck     = taskKey[Unit]("9.7, L5: concurrent first access from 32 threads on the JVM and in a native image")
  @transient val allocationCheck      = taskKey[Unit]("The descriptor layer allocates nothing of its own per call (ThreadMXBean, JVM)")

  /** Runs `mainClass` on the JVM and as a native executable built from the same classpath and writes both outputs to
    * `<out>/<label>-jvm.txt` and `<out>/<label>-native.txt`; fails if the result lines differ (diagnostics on standard
    * error are not compared) or a run fails.
    */
  def jvmAndNative(cp: Seq[File], mainClass: String, label: String, out: File, log: Logger, programArgs: File => Seq[String] = _ => Nil, nativeOptions: Seq[String] = Nil): Seq[File] = {
    val jvm    = runJvm(cp, out, log, mainClass, s"$label-jvm", programArgs(out / s"$label-jvm-output.txt"))
    val build  = buildNative(cp, out, log, mainClass, label, nativeOptions)
    val native = runNative(build, out, log, s"$label-native", programArgs(out / s"$label-native-output.txt"))
    val files  = Seq(out / s"$label-jvm.txt", out / s"$label-native.txt")
    IO.write(files(0), (jvm.stdout ++ jvm.stderr.map("# " + _)).mkString("", "\n", "\n") + s"# exit code ${jvm.exitCode}\n")
    IO.write(files(1), (native.stdout ++ native.stderr.map("# " + _)).mkString("", "\n", "\n") + s"# exit code ${native.exitCode}, executable ${build.sizeBytes} bytes\n")
    if (jvm.exitCode != 0 || native.exitCode != 0) sys.error(s"$mainClass failed: JVM exit ${jvm.exitCode}, native exit ${native.exitCode}; see $out")
    if (jvm.stdout != native.stdout) sys.error(s"$mainClass: JVM and native result lines differ; see ${files.mkString(", ")}")
    log.success(s"$mainClass: JVM and native result lines identical (${jvm.stdout.size} lines)")
    files
  }

  final case class RunResult(label: String, stdout: Seq[String], stderr: Seq[String], exitCode: Int, wallMillis: Long)
  final case class NativeBuild(executable: File, buildMillis: Long, sizeBytes: Long)

  def isWindows: Boolean = sys.props("os.name").toLowerCase.contains("windows")

  def javaHome: File =
    sys.env.get("JAVA_HOME").map(new File(_)).filter(_.isDirectory).getOrElse(new File(sys.props("java.home")))

  def tool(name: String): File = {
    val candidates =
      if (isWindows) Seq(new File(javaHome, s"bin/$name.cmd"), new File(javaHome, s"bin/$name.exe"))
      else Seq(new File(javaHome, s"bin/$name"))
    candidates.find(_.isFile).getOrElse(sys.error(s"$name not found under $javaHome (JAVA_HOME must point to a GraalVM)"))
  }

  def classpathString(cp: Seq[File]): String = cp.map(_.getAbsolutePath).mkString(File.pathSeparator)

  /** Writes an argument file: one argument per line, quoted as the JDK launcher and native-image expect. */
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

  def runJvm(cp: Seq[File], out: File, log: Logger, mainClass: String = ConformanceMain, label: String = "jvm", programArgs: Seq[String] = Nil, jvmOptions: Seq[String] = Nil): RunResult = {
    IO.createDirectory(out)
    val args          = argFile(out / (label + ".args"), jvmOptions ++ Seq("-cp", classpathString(cp), mainClass) ++ programArgs)
    val java          = new File(javaHome, if (isWindows) "bin/java.exe" else "bin/java")
    val (exit, wall)  = exec(Seq(java.getAbsolutePath, "@" + args.getAbsolutePath), out / (label + "-stdout.txt"), out / (label + "-stderr.txt"))
    val result        = RunResult(label, lines(out / (label + "-stdout.txt")), lines(out / (label + "-stderr.txt")), exit, wall)
    show(result, log)
    result
  }

  /** Section 13.5, JVM row: run under `native-image-agent` with a caller filter that keeps only accesses made by
    * framework, metadata and fixture classes. The recorded metadata may contain only what `ServiceLoader` needs for
    * the two provider interfaces.
    */
  def runAgentTrace(cp: Seq[File], out: File, log: Logger): Unit = {
    val dir = out / "agent"
    IO.delete(dir)
    IO.createDirectory(dir)
    val filter = dir / "caller-filter.json"
    IO.write(
      filter,
      """{"rules":[{"excludeClasses":"**"},{"includeClasses":"com.anjunar.scalaee.reflection.**"},{"includeClasses":"com.acme.**"}]}"""
    )
    def slashes(f: File) = f.getAbsolutePath.replace('\\', '/')
    val args  = argFile(out / "jvm.args", Seq("-cp", classpathString(cp), ConformanceMain))
    val java  = new File(javaHome, if (isWindows) "bin/java.exe" else "bin/java")
    val agent = s"-agentlib:native-image-agent=config-output-dir=${slashes(dir / "recorded")},caller-filter-file=${slashes(filter)}"
    val (exit, _) = exec(Seq(java.getAbsolutePath, agent, "@" + args.getAbsolutePath), dir / "stdout.txt", dir / "stderr.txt")
    val json      = IO.read(dir / "recorded" / "reachability-metadata.json")
    json.linesIterator.foreach(l => log.info("[agent] " + l))
    val globs    = "\"glob\"\\s*:\\s*\"([^\"]+)\"".r.findAllMatchIn(json).map(_.group(1)).toSeq.sorted
    val expected = Seq("META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule", "META-INF/services/com.anjunar.scalaee.reflection.spi.ReflectionProvider")
    val other    = Seq("reflection", "jni", "serialization", "bundles", "foreign").filter(k => json.contains("\"" + k + "\""))
    if (exit != 0) sys.error(s"conformance main failed under the agent (exit code $exit)")
    if (globs != expected || other.nonEmpty)
      sys.error(s"agent recorded more than the ServiceLoader resources: resources $globs, other sections $other")
    log.success("agent trace: framework and application code made no reflective access; only the two ServiceLoader resources were recorded")
  }

  def buildNative(
      cp: Seq[File],
      out: File,
      log: Logger,
      mainClass: String = ConformanceMain,
      name: String = "ap0-conformance",
      extraOptions: Seq[String] = Nil
  ): NativeBuild = {
    IO.createDirectory(out)
    val exeBase = out / name
    // Phase 6b: options for an analysis of one build (an inlining trace, a build report), from the environment; no
    // build of the repository sets it, CI never does.
    val probe = sys.env.get("SCALA_EE_NATIVE_PROBE_OPTIONS").map(_.trim).filter(_.nonEmpty).toSeq.flatMap(_.split(' ').toSeq)
    val options = Seq(
      "-cp",
      classpathString(cp),
      "-J-Xmx8g",
      "--exact-reachability-metadata",
      "-H:+ReportExceptionStackTraces"
    ) ++ extraOptions ++ probe ++ Seq(
      "-o",
      exeBase.getAbsolutePath,
      mainClass
    )
    val args = argFile(out / (name + ".native-image.args"), options)
    log.info(s"native-image ${options.filterNot(_ == classpathString(cp)).mkString(" ")} (classpath: ${cp.size} entries)")
    val (exit, wall) =
      exec(Seq(tool("native-image").getAbsolutePath, "@" + args.getAbsolutePath), out / (name + ".native-image-build.log"), out / (name + ".native-image-build.err"))
    (lines(out / (name + ".native-image-build.log")) ++ lines(out / (name + ".native-image-build.err"))).foreach(l => log.info("[native-image] " + l))
    if (exit != 0) sys.error(s"native-image failed with exit code $exit; see ${out / (name + ".native-image-build.log")}")
    val exe = if (isWindows) new File(exeBase.getPath + ".exe") else exeBase
    val build = NativeBuild(exe, wall, exe.length())
    log.info(f"native build: ${wall / 1000.0}%.1f s, executable ${exe.length() / (1024.0 * 1024.0)}%.1f MiB ($exe)")
    build
  }

  def runNative(build: NativeBuild, out: File, log: Logger, label: String = "native", programArgs: Seq[String] = Nil): RunResult = {
    val (exit, wall) = exec(Seq(build.executable.getAbsolutePath) ++ programArgs, out / (label + "-stdout.txt"), out / (label + "-stderr.txt"))
    val result       = RunResult(label, lines(out / (label + "-stdout.txt")), lines(out / (label + "-stderr.txt")), exit, wall)
    show(result, log)
    result
  }

  private def show(r: RunResult, log: Logger): Unit = {
    r.stdout.foreach(l => log.info(s"[${r.label}] $l"))
    r.stderr.foreach(l => log.info(s"[${r.label} stderr] $l"))
    log.info(s"[${r.label}] exit code ${r.exitCode}, process wall time ${r.wallMillis} ms")
  }

  def compare(jvm: RunResult, native: RunResult, out: File, log: Logger): Unit = {
    val identical = jvm.stdout == native.stdout
    val report = new StringBuilder
    report.append(s"JVM exit code ${jvm.exitCode}, wall ${jvm.wallMillis} ms; native exit code ${native.exitCode}, wall ${native.wallMillis} ms\n")
    report.append(s"result lines identical: $identical\n")
    if (!identical) {
      val n = math.max(jvm.stdout.size, native.stdout.size)
      for (i <- 0 until n) {
        val a = jvm.stdout.lift(i).getOrElse("<missing>")
        val b = native.stdout.lift(i).getOrElse("<missing>")
        if (a != b) report.append(s"line ${i + 1}:\n  jvm:    $a\n  native: $b\n")
      }
    }
    IO.write(out / "compare.txt", report.toString)
    report.toString.linesIterator.foreach(l => log.info("[compare] " + l))
    if (!identical) sys.error("JVM and native result lines differ; see " + (out / "compare.txt"))
    if (jvm.exitCode != 0 || native.exitCode != 0) sys.error("conformance main reported failures")
    log.success("AP0: JVM and native result lines are identical and all checks passed")
  }

  /** 17.5 and 14.4: native build time and executable size with and without generated metadata, and time to first
    * descriptor on the JVM and in the native image. "Without metadata" is the same program and classpath with the
    * module JARs replaced by their Compile class directories, which hold no generated class and no service file.
    *
    * `reachable` adds a third executable (docs/phase1/abi2.md): a classpath without metadata and a main that calls every
    * member the generated dispatchers call, so that the application code the dispatchers make reachable is compiled
    * into the image without any metadata. It separates the cost of the metadata from that of application code.
    *
    * Time to first descriptor and registry bootstrap are read from the program's standard error (lines starting with
    * `# registry bootstrap` and `# time to first descriptor`); every run is a fresh process.
    */
  def measure(
      label: String,
      withMetadata: Seq[File],
      withoutMetadata: Seq[File],
      mainClass: String,
      out: File,
      log: Logger,
      runs: Int = 5,
      reachable: Option[(Seq[File], String)] = None
  ): Unit = {
    IO.createDirectory(out)
    val report = Seq.newBuilder[String]
    report += s"# $label: measurements of 17.5 (main class $mainClass, $runs cold processes per configuration)"
    def micros(lines: Seq[String], prefix: String): Option[Long] =
      lines.find(_.startsWith(prefix)).flatMap(l => "([0-9]+) us".r.findFirstMatchIn(l).map(_.group(1).toLong))
    def series(results: Seq[RunResult]): String = {
      val boot  = results.flatMap(r => micros(r.stderr, "# registry bootstrap"))
      val first = results.flatMap(r => micros(r.stderr, "# time to first descriptor"))
      val invoke = results.flatMap(r => micros(r.stderr, "# first invocation"))
      val wall  = results.map(_.wallMillis)
      def fmt(xs: Seq[Long], unit: String) =
        if (xs.isEmpty) "n/a" else { val s = xs.sorted; s"median ${s(s.size / 2)} $unit (min ${s.head}, max ${s.last}; all ${xs.mkString(",")})" }
      s"registry bootstrap ${fmt(boot, "us")}; first descriptor ${fmt(first, "us")}; first invocation ${fmt(invoke, "us")}; process wall ${fmt(wall, "ms")}; exit codes ${results.map(_.exitCode).distinct.mkString(",")}"
    }
    val jvmWith    = (1 to runs).map(i => runJvm(withMetadata, out, log, mainClass, s"$label-jvm-with-$i"))
    val jvmWithout = (1 to runs).map(i => runJvm(withoutMetadata, out, log, mainClass, s"$label-jvm-without-$i"))
    report += s"JVM, with metadata:        ${series(jvmWith)}"
    report += s"JVM, without metadata:     ${series(jvmWithout)}"
    report += s"JVM stdout (with):         ${jvmWith.head.stdout.mkString(" | ")}"
    report += s"JVM stdout (without):      ${jvmWithout.head.stdout.mkString(" | ")}"
    val nativeWith    = buildNative(withMetadata, out, log, mainClass, s"$label-with-metadata")
    val nativeWithout = buildNative(withoutMetadata, out, log, mainClass, s"$label-without-metadata")
    val nativeReach   = reachable.map { case (cp, main) => buildNative(cp, out, log, main, s"$label-reachable-without-metadata") }
    def native(b: NativeBuild, tag: String) = (1 to runs).map(i => runNative(b, out, log, s"$label-native-$tag-$i"))
    val runsWith    = native(nativeWith, "with")
    val runsWithout = native(nativeWithout, "without")
    val runsReach   = nativeReach.map(native(_, "reachable"))
    def mib(bytes: Long) = f"${bytes / (1024.0 * 1024.0)}%.2f MiB"
    report += s"native build, with metadata:    ${nativeWith.buildMillis / 1000.0} s, executable ${nativeWith.sizeBytes} bytes (${mib(nativeWith.sizeBytes)})"
    report += s"native build, without metadata: ${nativeWithout.buildMillis / 1000.0} s, executable ${nativeWithout.sizeBytes} bytes (${mib(nativeWithout.sizeBytes)})"
    nativeReach.foreach { r =>
      report += s"native build, without metadata, application reachable: ${r.buildMillis / 1000.0} s, executable ${r.sizeBytes} bytes (${mib(r.sizeBytes)})"
    }
    report += s"metadata adds: ${nativeWith.sizeBytes - nativeWithout.sizeBytes} bytes (${mib(nativeWith.sizeBytes - nativeWithout.sizeBytes)})"
    nativeReach.foreach { r =>
      report += s"of which application code made reachable: ${r.sizeBytes - nativeWithout.sizeBytes} bytes (${mib(r.sizeBytes - nativeWithout.sizeBytes)}); metadata alone: ${nativeWith.sizeBytes - r.sizeBytes} bytes (${mib(nativeWith.sizeBytes - r.sizeBytes)})"
    }
    report += s"native, with metadata:     ${series(runsWith)}"
    report += s"native, without metadata:  ${series(runsWithout)}"
    runsReach.foreach(rs => report += s"native, reachable:         ${series(rs)}")
    report += s"native stdout (with):      ${runsWith.head.stdout.mkString(" | ")}"
    // Phase 6b (13.4): with SCALA_EE_MEASURE_BUILD_TIME_INIT (native-image options separated by spaces), a fourth image
    // of the program with metadata whose registry is initialised while the image is built.
    val bti = sys.env.get("SCALA_EE_MEASURE_BUILD_TIME_INIT").map(_.trim).filter(_.nonEmpty).map(_.split(' ').toSeq)
    bti.foreach { options =>
      val b  = buildNative(withMetadata, out, log, mainClass, s"$label-build-time-init", options)
      val rs = native(b, "build-time-init")
      report += s"build-time initialisation options: ${options.mkString(" ")}"
      report += s"native build, with metadata, registry initialised at build time: ${b.buildMillis / 1000.0} s, executable ${b.sizeBytes} bytes (${mib(b.sizeBytes)})"
      report += s"native, registry initialised at build time: ${series(rs)}"
      report += s"native stdout (build-time init): ${rs.head.stdout.mkString(" | ")}"
    }
    // The image builder's own summary line (peak RSS, CPU load) of every build.
    for (n <- Seq(s"$label-with-metadata", s"$label-without-metadata") ++ reachable.map(_ => s"$label-reachable-without-metadata") ++ sys.env.get("SCALA_EE_MEASURE_BUILD_TIME_INIT").filter(_.trim.nonEmpty).map(_ => s"$label-build-time-init")) {
      val peak = lines(out / (n + ".native-image-build.log")).find(_.contains("Peak RSS")).map(_.trim).getOrElse("n/a")
      report += s"builder $n: $peak"
    }
    val text = report.result()
    IO.write(out / s"$label-measurements.txt", text.mkString("", "\n", "\n"))
    text.foreach(l => log.info("[measure] " + l))
  }

  /** Runs `mainClass` with `--dump <file>` on the JVM (and, if given, the native executable built from the same
    * classpath) and returns the dump files. The dump is the equivalence oracle of docs/phase1/abi2.md.
    */
  def dumpRegistry(cp: Seq[File], mainClass: String, label: String, out: File, log: Logger, native: Option[NativeBuild] = None): Seq[File] = {
    IO.createDirectory(out)
    val jvmFile = out / s"$label-registry-dump-jvm.txt"
    val jvm     = runJvm(cp, out, log, mainClass, s"$label-dump-jvm", Seq("--dump", jvmFile.getAbsolutePath))
    if (jvm.exitCode != 0 || !jvmFile.isFile) sys.error(s"registry dump on the JVM failed (exit code ${jvm.exitCode})")
    val nativeFile = native.map { b =>
      val f = out / s"$label-registry-dump-native.txt"
      val r = runNative(b, out, log, s"$label-dump-native", Seq("--dump", f.getAbsolutePath))
      if (r.exitCode != 0 || !f.isFile) sys.error(s"registry dump in the native image failed (exit code ${r.exitCode})")
      val same = java.util.Arrays.equals(Files.readAllBytes(jvmFile.toPath), Files.readAllBytes(f.toPath))
      log.info(s"[dump] JVM and native registry dumps identical: $same")
      if (!same) sys.error(s"JVM and native registry dumps differ: $jvmFile, $f")
      f
    }
    Seq(jvmFile) ++ nativeFile
  }

  /** Sources that `scripts/GenerateSynthetic.java <mode> <out> <count>` writes, generated once per mode and count (a
    * marker file records them) and listed on every call. For the size limits of 10.7, whose thousands of sources are
    * not kept in version control.
    */
  def scriptSources(script: File, mode: String, count: Int, out: File, log: Logger, extra: Seq[String] = Nil): Seq[File] = {
    // The marker names the script's content hash too: an edited script writes the sources again.
    val marker = out / s".generated$mode-$count${extra.mkString("")}-${Hash.toHex(Hash(script)).take(16)}"
    if (!marker.isFile) {
      IO.delete(out)
      IO.createDirectory(out)
      val java = new File(javaHome, if (isWindows) "bin/java.exe" else "bin/java")
      val (exit, wall) = exec(
        Seq(java.getAbsolutePath, script.getAbsolutePath, mode, out.getAbsolutePath, count.toString) ++ extra,
        out.getParentFile / (out.getName + "-generate-stdout.txt"),
        out.getParentFile / (out.getName + "-generate-stderr.txt")
      )
      if (exit != 0) sys.error(s"$script $mode failed with exit code $exit; see ${out.getParentFile}")
      IO.touch(marker)
      log.info(s"generated the sources of $mode $count in $wall ms into $out")
    }
    val s = Files.walk(out.toPath)
    try s.iterator.asScala.filter(_.toString.endsWith(".scala")).map(_.toFile).toVector.sortBy(_.getPath)
    finally s.close()
  }

  /** Runs a size-limit main on the JVM; its output goes to `<out>/<label>.txt`. */
  def largeRun(cp: Seq[File], mainClass: String, label: String, out: File, log: Logger): Unit = {
    val r = runJvm(cp, out, log, mainClass, label)
    IO.write(out / s"$label.txt", (r.stdout ++ r.stderr).mkString("", "\n", "\n") + s"exit code ${r.exitCode}, process wall time ${r.wallMillis} ms\n")
    if (r.exitCode != 0) sys.error(s"$mainClass failed with exit code ${r.exitCode}; see ${out / s"$label.txt"}")
  }

  /** The run-time classpath with every JAR of `modules` replaced by the module's Compile class directory. */
  def withoutMetadata(cp: Seq[File], modules: Seq[(String, File)]): Seq[File] =
    cp.map(f => modules.find { case (prefix, _) => f.getName.startsWith(prefix) }.map(_._2).getOrElse(f))

  /** Finding F10 of docs/ap0/report.md: a program that has the runtime on its classpath but no module with generated
    * metadata must get an empty registry on the JVM and in a native image built with `--exact-reachability-metadata`,
    * with identical output. Before the fix the native image failed in `ServiceLoader` with
    * `MissingResourceRegistrationError` for `META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule`.
    */
  def noModule(cp: Seq[File], mainClass: String, expected: String, out: File, log: Logger): Unit = {
    IO.createDirectory(out)
    val jvm    = runJvm(cp, out, log, mainClass, "no-module-jvm")
    val build  = buildNative(cp, out, log, mainClass, "no-module")
    val native = runNative(build, out, log, "no-module-native")
    val identical = jvm.stdout == native.stdout
    val report = Seq(
      s"F10 check: $mainClass without any metadata module (${cp.size} classpath entries)",
      s"JVM:    exit code ${jvm.exitCode}; ${jvm.stdout.mkString(" | ")}",
      s"native: exit code ${native.exitCode}; ${native.stdout.mkString(" | ")}",
      s"native stderr: ${native.stderr.filterNot(_.startsWith("#")).take(3).mkString(" | ")}",
      s"result lines identical: $identical; expected line present: ${native.stdout.exists(_.contains(expected))}"
    )
    IO.write(out / "no-module.txt", report.mkString("", "\n", "\n"))
    report.foreach(l => log.info("[no-module] " + l))
    if (jvm.exitCode != 0 || native.exitCode != 0 || !identical || !native.stdout.exists(_.contains(expected)))
      sys.error("F10 check failed; see " + (out / "no-module.txt"))
    log.success("F10: without any metadata module the JVM and the native image both start with an empty registry")
  }
}
