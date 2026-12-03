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
    * and a third provider type, `ProxyModule`).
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
    val args  = Ap0.argFile(dir / "jvm.args", Seq("-cp", Ap0.classpathString(cp), Main))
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
