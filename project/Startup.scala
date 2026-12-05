import java.io.File

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin
import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.autoImport.*

/** Phase 6b (docs/phase6/performance.md), 14.4 rows "Application start-up" and "Registry bootstrap": time to first
  * descriptor with 100, 1,000 and 10,000 classes, on a cold JVM, a JVM with an AOT cache and in a native image, against
  * the empty program (the same class path, `startup.Main --empty`). Every run is a fresh process; the process wall time
  * is measured around it, the in-process times are read from its standard error (`# registry bootstrap`, `# time to
  * first descriptor`, `# first invocation`).
  *
  * The AOT cache is JDK 25's (JEP 483, 514): one training run with `-XX:AOTCacheOutput=<file>` writes it, the measured
  * runs use `-XX:AOTCache=<file>`; each program (with metadata, empty) has its own cache.
  *
  * Environment: `SCALA_EE_STARTUP_RUNS` (default 10), `SCALA_EE_STARTUP_SIZES` (default `100,1000,10000`),
  * `SCALA_EE_STARTUP_NATIVE` (`false` skips the native images), `SCALA_EE_STARTUP_BUILD_TIME_INIT` (native-image options,
  * separated by spaces, for a third image whose registry is initialised while the image is built, 13.4; unset: none).
  */
object Startup {

  @transient val startupMeasure = taskKey[Unit]("6b: time to first descriptor with 100, 1,000 and 10,000 classes; cold JVM, AOT cache, native image")

  final case class Size(classes: Int, withMetadata: Seq[File], withoutMetadata: Seq[File])

  /** Options of every JVM run, cold and with the AOT cache. On Oracle GraalVM the launcher adds the module
    * `jdk.internal.vm.ci` at run time for the Graal JIT, but not to the JVM that assembles an AOT cache, so a cache
    * written with JVMCI enabled is used without its module graph ("Mismatched values for property jdk.module.addmods",
    * "Disabling optimized module handling"). Without JVMCI the JIT is C2, as on any other HotSpot, and the cache is
    * used whole; the cold runs use the same option, so that both configurations are comparable.
    */
  private val Jvm = Seq("-XX:-EnableJVMCI")

  private def micros(lines: Seq[String], prefix: String): Option[Long] =
    lines.find(_.startsWith(prefix)).flatMap(l => "([0-9]+) us".r.findFirstMatchIn(l).map(_.group(1).toLong))

  private def fmt(xs: Seq[Long], unit: String): String =
    if (xs.isEmpty) "n/a"
    else {
      val s = xs.sorted
      val median = if (s.size % 2 == 1) s(s.size / 2).toDouble else (s(s.size / 2 - 1) + s(s.size / 2)) / 2.0
      s"median ${"%.1f".formatLocal(java.util.Locale.ROOT, median)} $unit (min ${s.head}, max ${s.last}; ${xs.mkString(",")})"
    }

  private def series(results: Seq[Ap0.RunResult]): String = {
    val boot   = results.flatMap(r => micros(r.stderr, "# registry bootstrap"))
    val first  = results.flatMap(r => micros(r.stderr, "# time to first descriptor"))
    val invoke = results.flatMap(r => micros(r.stderr, "# first invocation"))
    s"process wall ${fmt(results.map(_.wallMillis), "ms")}; registry bootstrap ${fmt(boot, "us")}; first descriptor ${fmt(first, "us")}; first invocation ${fmt(invoke, "us")}; exit codes ${results.map(_.exitCode).distinct.mkString(",")}"
  }

  def measure(sizes: Seq[Size], out: File, log: Logger): Unit = {
    IO.createDirectory(out)
    val runs   = sys.env.get("SCALA_EE_STARTUP_RUNS").map(_.trim.toInt).getOrElse(10)
    val only   = sys.env.get("SCALA_EE_STARTUP_SIZES").map(_.split(',').map(_.trim.toInt).toSet)
    val native = !sys.env.get("SCALA_EE_STARTUP_NATIVE").contains("false")
    val report = Seq.newBuilder[String]
    report += s"# startup: $runs fresh processes per configuration; main class startup.Main; ${java.time.LocalDateTime.now}"
    def line(s: String): Unit = { report += s; log.info("[startup] " + s) }
    for (size <- sizes if only.forall(_.contains(size.classes))) {
      val n    = size.classes
      val main = "startup.Main"
      val args = Seq("--classes", n.toString)
      def jvm(cp: Seq[File], tag: String, programArgs: Seq[String], options: Seq[String] = Nil) =
        (1 to runs).map(i => Ap0.runJvm(cp, out, log, main, s"jvm-$n-$tag-$i", programArgs, Jvm ++ options))
      line(s"== $n classes")
      line(s"JVM cold, empty program:            ${series(jvm(size.withMetadata, "empty", Seq("--empty")))}")
      line(s"JVM cold, without metadata:         ${series(jvm(size.withoutMetadata, "without", args))}")
      line(s"JVM cold, with metadata:            ${series(jvm(size.withMetadata, "with", args))}")
      // AOT cache: a training run writes it, then the measured runs read it.
      val aotWith  = out / s"startup-$n-with.aot"
      val aotEmpty = out / s"startup-$n-empty.aot"
      IO.delete(Seq(aotWith, aotEmpty))
      val trainWith  = Ap0.runJvm(size.withMetadata, out, log, main, s"jvm-$n-aot-train-with", args, Jvm ++ Seq("-XX:AOTCacheOutput=" + aotWith.getAbsolutePath))
      val trainEmpty = Ap0.runJvm(size.withMetadata, out, log, main, s"jvm-$n-aot-train-empty", Seq("--empty"), Jvm ++ Seq("-XX:AOTCacheOutput=" + aotEmpty.getAbsolutePath))
      line(s"AOT cache training: with metadata exit ${trainWith.exitCode}, ${trainWith.wallMillis} ms, cache ${aotWith.length()} bytes; empty exit ${trainEmpty.exitCode}, ${trainEmpty.wallMillis} ms, cache ${aotEmpty.length()} bytes")
      if (aotWith.isFile && aotEmpty.isFile) {
        line(s"JVM AOT cache, empty program:       ${series(jvm(size.withMetadata, "aot-empty", Seq("--empty"), Seq("-XX:AOTCache=" + aotEmpty.getAbsolutePath)))}")
        line(s"JVM AOT cache, with metadata:       ${series(jvm(size.withMetadata, "aot-with", args, Seq("-XX:AOTCache=" + aotWith.getAbsolutePath)))}")
      } else line("JVM AOT cache: not written; see " + (out / s"jvm-$n-aot-train-with-stderr.txt"))
      if (native) {
        val withBuild  = Ap0.buildNative(size.withMetadata, out, log, main, s"startup-$n-with-metadata")
        val emptyBuild = Ap0.buildNative(size.withoutMetadata, out, log, main, s"startup-$n-without-metadata")
        def nat(b: Ap0.NativeBuild, tag: String, programArgs: Seq[String]) = (1 to runs).map(i => Ap0.runNative(b, out, log, s"native-$n-$tag-$i", programArgs))
        line(s"native, empty program:              ${series(nat(emptyBuild, "empty", Seq("--empty")))}")
        line(s"native, without metadata:           ${series(nat(emptyBuild, "without", args))}")
        line(s"native, with metadata:              ${series(nat(withBuild, "with", args))}")
        line(s"native executables: with metadata ${withBuild.sizeBytes} bytes (build ${withBuild.buildMillis / 1000.0} s), without ${emptyBuild.sizeBytes} bytes (build ${emptyBuild.buildMillis / 1000.0} s)")
        // 13.4 (CDI RR-14): the registry initialised while the image is built, with the options of
        // SCALA_EE_STARTUP_BUILD_TIME_INIT (empty: not built).
        val bti = sys.env.get("SCALA_EE_STARTUP_BUILD_TIME_INIT").map(_.trim).filter(_.nonEmpty).map(_.split(' ').toSeq)
        val names = Seq(s"startup-$n-with-metadata", s"startup-$n-without-metadata") ++ bti.map(_ => s"startup-$n-build-time-init")
        bti.foreach { options =>
          line(s"build-time initialisation options: ${options.mkString(" ")}")
          val b = Ap0.buildNative(size.withMetadata, out, log, main, s"startup-$n-build-time-init", options)
          line(s"native, with metadata, registry initialised at build time: ${series(nat(b, "bti", args))}")
          line(s"native executable, registry initialised at build time: ${b.sizeBytes} bytes (build ${b.buildMillis / 1000.0} s)")
        }
        for (b <- names) {
          val peak = Ap0.lines(out / (b + ".native-image-build.log")).find(_.contains("Peak RSS")).map(_.trim).getOrElse("n/a")
          line(s"builder $b: $peak")
        }
      }
    }
    IO.write(out / "startup-measurements.txt", report.result().mkString("", "\n", "\n"))
  }

  /** A module of build.sbt with `n` classes, written by scripts/GenerateSynthetic.java --large-module (the classes of
    * ap0LargeModule), with the shared, undescribed main ap0/startup/main (startup.Main).
    */
  def module(n: Int): Project =
    Project("ap0Startup" + n, file("ap0/startup/size" + n))
      .enablePlugins(ScalaEeReflectionPlugin)
      .dependsOn(LocalProject("scalaEeReflectionApi"), LocalProject("scalaEeReflectionRuntime") % "runtime->compile")
      .settings(
        name := "ap0-startup" + n,
        ReflectionBuild.reflected,
        reflectionExclude := Seq("startup.**"),
        Compile / unmanagedSourceDirectories += (ThisBuild / baseDirectory).value / "ap0" / "startup" / "main",
        ReflectionBuild.scriptSources("GenerateSynthetic.java", "--large-module", n, "big")
      )

  /** ap0Startup10000's `startupMeasure`: all three modules (100, 1,000 and 10,000 classes). */
  lazy val measureSettings: Seq[Setting[?]] = Seq(
    startupMeasure := Def.uncached {
      val c = fileConverter.value
      def cp(entries: Seq[Attributed[xsbti.HashedVirtualFileRef]]) = entries.map(e => c.toPath(e.data).toFile)
      def size(n: Int, entries: Seq[Attributed[xsbti.HashedVirtualFileRef]], classes: File) =
        Startup.Size(n, cp(entries), Ap0.withoutMetadata(cp(entries), Seq(s"ap0-startup${n}_3" -> classes)))
      Startup.measure(
        Seq(
          size(100, (LocalProject("ap0Startup100") / Runtime / fullClasspath).value, (LocalProject("ap0Startup100") / Compile / classDirectory).value),
          size(1000, (LocalProject("ap0Startup1000") / Runtime / fullClasspath).value, (LocalProject("ap0Startup1000") / Compile / classDirectory).value),
          size(10000, (Runtime / fullClasspath).value, (Compile / classDirectory).value)
        ),
        target.value / "ap0" / "startup",
        streams.value.log
      )
    }
  )
}
