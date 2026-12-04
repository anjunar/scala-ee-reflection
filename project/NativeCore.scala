import java.nio.charset.StandardCharsets.UTF_8

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin
import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.autoImport.*
import scala.scalanative.sbtplugin.ScalaNativePlugin
import scala.scalanative.sbtplugin.ScalaNativePlugin.autoImport.nativeLink

/** Scala Native (docs/phase6/platforms.md, work item 1): the check suites of the core, as `jsConformance` runs them on
  * Node.js (project/JsCore.scala), as Scala Native executables. Scala Native stays without a support promise before 1.0
  * (N6; decided by the owner on 2026-12-03, Q-P11); these checks show what works there.
  *
  * Every suite runs its checks main on the JVM and as the `nativeLink` executable of the same sources (Scala Native's
  * default mode, `debug`), then the full registry dump (ap0.dump.RegistryDump) of the same classpath on the JVM and in
  * the executable, and compares the lines with `JsCore.compare`: identical, except a difference pinned below with its
  * reason, and a pinned difference that no longer occurs fails the check as well. A check that cannot run on Scala Native
  * prints `[SKIP] <number> <title>: <reason>` and is paired with the JVM's `[PASS]` line.
  *
  * One normalisation applies to the registry dumps on both sides, as in the link check (LinkCheck.scala, 13.7): the
  * class name of an array, `runtimeClass=[I` on the JVM and `scala.scalanative.runtime.IntArray` on Scala Native, is
  * replaced by `<array>`; the number of lines it touched is reported.
  */
object NativeCore {

  @transient val scalaNativeConformance = taskKey[Unit]("Scala Native: the check suites of the core and their registry dumps on the JVM and as Scala Native executables, lines compared")

  /** One suite: the checks main on the JVM and its Scala Native executable. Without `dump`, only the checks' lines. */
  final case class Suite(label: String, jvmClasspath: Seq[File], jvmMain: String, dumpClasspath: Seq[File], executable: File, dump: Boolean = true)

  private val Native = Set("native")

  private val JavaShape =
    "7.4: Scala Native compiles no Java sources, so the Java interface p5.lib.JNamed and Counter, which implements it, and with them the shape [Counter, JNamed] exist on the JVM only (check 12 skipped)"

  private val Arrays =
    "13.7: array class names are not compared across platforms; on Scala Native every array of references is a scala.scalanative.runtime.ObjectArray"

  /** The differences 13.7 documents that these checks meet on Scala Native. */
  val pinned: Seq[JsCore.Pinned] = Seq(
    // The digest is over lines that name the run-time class of main's parameter, [Ljava.lang.String; on the JVM.
    JsCore.Pinned("conformance", Native, "[PASS] 09 ", Seq("registry digest 30e65e80" -> "registry digest 2c414b8f"), Arrays),
    JsCore.Pinned("phase1", Native, "[PASS] 11 ", Seq("Point[] 3 Pair[] 2" -> "ObjectArray 3 ObjectArray 2"), Arrays),
    JsCore.Pinned("phase5", Native, "[PASS] 09 ", Seq("28 registered shapes" -> "27 registered shapes", " [Counter, JNamed]" -> ""), JavaShape),
    JsCore.Pinned("phase5", Native, "RESULT: ", Seq("RESULT: 30 passed, 0 failed" -> "RESULT: 28 passed, 0 failed, 2 skipped (12, 26)"), JavaShape + "; phase 6a: no Java serialisation on Scala Native (check 26 skipped)")
  )

  /** Classes the Scala Native build of a fixture leaves out, as `JsCore.absent`. */
  val absent: Seq[JsCore.Absent] = Seq(
    JsCore.Absent("phase5-dump", Seq("p5/lib/JNamed#", "com/acme/proxy/Counter#", "com/acme/proxy/NamedCounter#"), JavaShape)
  )

  private val ArrayClass = """runtimeClass=(\[+[A-Z][^ ]*|scala\.scalanative\.runtime\.[A-Za-z]*Array)""".r

  /** 13.7: array class names are not compared across platforms. The lines and the number of lines changed. */
  def normaliseArrays(lines: Seq[String]): (Seq[String], Int) = {
    val out = lines.map(l => ArrayClass.replaceAllIn(l, "runtimeClass=<array>"))
    (out, out.zip(lines).count { case (a, b) => a != b })
  }

  /** Runs the executable; a non-zero exit is recorded in `exits` (a check main exits with 1 when a check fails, and its
    * lines still go into the comparison, which shows the failed check).
    */
  private def native(exe: File, args: Seq[String], out: File, label: String, exits: collection.mutable.Builder[String, Vector[String]], log: Logger): Seq[String] = {
    val (exit, wall) = Ap0.exec(Seq(exe.getAbsolutePath) ++ args, out / s"$label-stdout.txt", out / s"$label-stderr.txt")
    val stdout       = Ap0.lines(out / s"$label-stdout.txt")
    log.info(s"[native-core] $label: exit $exit, ${stdout.size} lines, $wall ms")
    if (exit != 0) exits += s"$label exited with $exit; see ${out / s"$label-stderr.txt"}"
    stdout
  }

  def run(suites: Seq[Suite], out: File, log: Logger): Unit = {
    IO.delete(out)
    IO.createDirectory(out)
    val absentMissing = Vector.newBuilder[String]
    val arrays        = Vector.newBuilder[String]
    val exits         = Vector.newBuilder[String]
    val outcomes = suites.flatMap { s =>
      val jvm = Ap0.runJvm(s.jvmClasspath, out, log, s.jvmMain, s"${s.label}-jvm")
      if (jvm.exitCode != 0) sys.error(s"${s.label}: the JVM run exited with ${jvm.exitCode}; see $out")
      val lines      = native(s.executable, Nil, out, s"${s.label}-native", exits, log)
      val checks     = JsCore.compare(s.label, "native", jvm.stdout, lines, pinned, "Scala Native")
      if (!s.dump) Seq(checks)
      else {
        val jvmDumpFile = out / s"${s.label}-dump-jvm.txt"
        val jvmDump     = Ap0.runJvm(s.dumpClasspath, out, log, "ap0.dump.DumpMain", s"${s.label}-jvm-dump", Seq("--dump", jvmDumpFile.getAbsolutePath))
        if (jvmDump.exitCode != 0) sys.error(s"${s.label}: the JVM dump exited with ${jvmDump.exitCode}; see $out")
        val (jvmDumpLines, missing) = absent.filter(_.where == s.label + "-dump").foldLeft((Ap0.lines(jvmDumpFile), Seq.empty[String])) {
          case ((ls, miss), a) => val (l, m) = JsCore.withoutClasses(ls, a.ids); (l, miss ++ m)
        }
        absentMissing ++= missing.map(id => s"${s.label}-dump: the class $id, listed as absent on Scala Native, is not in the JVM's dump")
        val dumpFile = out / s"${s.label}-dump-native.txt"
        native(s.executable, Seq("--registry-dump", dumpFile.getAbsolutePath), out, s"${s.label}-native-dump", exits, log)
        if (!dumpFile.isFile) IO.write(dumpFile, "", UTF_8)
        val (jvmN, jvmArrays)       = normaliseArrays(jvmDumpLines)
        val (nativeN, nativeArrays) = normaliseArrays(Ap0.lines(dumpFile))
        arrays += s"${s.label}-dump: array class names replaced in $jvmArrays JVM lines and $nativeArrays Scala Native lines"
        if (absent.exists(_.where == s.label + "-dump") || jvmArrays + nativeArrays > 0) {
          IO.write(out / s"${s.label}-dump-jvm-compared.txt", jvmN.mkString("", "\n", "\n"), UTF_8)
          IO.write(out / s"${s.label}-dump-native-compared.txt", nativeN.mkString("", "\n", "\n"), UTF_8)
        }
        Seq(checks, JsCore.compare(s.label + "-dump", "native", jvmN, nativeN, pinned, "Scala Native"))
      }
    }
    val usedPins = outcomes.flatMap(_.pinnedUsed).toSet
    val stale    = pinned.filterNot(usedPins).map(p => s"pinned difference no longer occurs: $p")
    val failures = exits.result() ++ outcomes.flatMap(_.unpinned) ++ stale ++ absentMissing.result()
    val table = outcomes.map(o =>
      f"${o.where}%-22s lines ${o.lines}%6d  identical ${o.identical}%6d  skipped ${o.skipped}%2d  pinned ${o.pinnedUsed.size}%3d  unpinned ${o.unpinned.size}%3d"
    )
    val summary =
      Seq("Scala Native core conformance (docs/phase6/platforms.md, work item 1): JVM against Scala Native executables (nativeLink, debug mode)") ++
        table ++
        Seq("array class names (13.7, not compared across platforms):") ++ arrays.result().map("  " + _) ++
        Seq(s"pinned differences (13.7): ${pinned.size} listed, ${usedPins.size} occurred") ++
        pinned.map(p => s"  ${p.where} ${p.prefix.trim}: ${p.reason}") ++
        Seq(s"classes absent on Scala Native: ${absent.size} entries") ++
        absent.map(a => s"  ${a.where} ${a.ids.mkString(", ")}: ${a.reason}") ++
        suites.map(s => s"executable ${s.label}: ${s.executable.getName}, ${s.executable.length()} bytes") ++
        Seq(if (failures.isEmpty) "result: PASS" else s"result: FAIL, ${failures.size} differences") ++
        failures
    IO.write(out / "summary.txt", summary.mkString("", "\n", "\n"), UTF_8)
    summary.foreach(l => log.info("[native-core] " + l))
    if (failures.nonEmpty) sys.error("Scala Native core conformance: the JVM and Scala Native differ; see " + (out / "summary.txt"))
  }

  // The projects of build.sbt's Scala Native block (docs/phase6/platforms.md, work item 1): every fixture is the JVM
  // fixture's sources compiled for Scala Native under the JVM project's name, so that module ids and registry are the
  // same; each checks main is linked as its own program (a runner: the checks sources, none of its classes described, the
  // module list the plugin generates for the linked program).

  val apiNative: ClasspathDep[ProjectReference]          = ClasspathDependency(LocalProject("scalaEeReflectionApiNative"), None)
  val runtimeNative: ClasspathDep[ProjectReference]      = ClasspathDependency(LocalProject("scalaEeReflectionRuntimeNative"), None)
  val registryDumpNative: ClasspathDep[ProjectReference] = ClasspathDependency(LocalProject("ap0RegistryDumpNative"), None)

  /** A fixture compiled for Scala Native: the sources of `sources` (paths from the build root) under the JVM project's name. */
  def fixture(id: String, dir: String, jvmName: String, sources: Seq[String], described: Boolean, deps: ClasspathDep[ProjectReference]*): Project = {
    val p = Project(id, file("ap0/scala-native/" + dir))
      .enablePlugins(ScalaNativePlugin)
      .dependsOn((apiNative +: deps)*)
      .settings(
        name := jvmName,
        publish / skip := true,
        Compile / unmanagedSourceDirectories := sources.map(s => (ThisBuild / baseDirectory).value / s)
      )
    if (described) p.enablePlugins(ScalaEeReflectionPlugin).settings(ReflectionBuild.reflected) else p
  }

  /** A Scala Native program: `main` called with the program's arguments, or, with `--registry-dump <file>`, the registry
    * dump. The plugin generates the program's module list and describes none of its classes.
    */
  def runner(id: String, dir: String, main: String, sources: Seq[String], excluded: Seq[String], deps: ClasspathDep[ProjectReference]*): Project =
    Project(id, file("ap0/scala-native/" + dir))
      .enablePlugins(ScalaNativePlugin, ScalaEeReflectionPlugin)
      .dependsOn((Seq(apiNative, runtimeNative, registryDumpNative) ++ deps)*)
      .settings(
        name := "ap0-sn-" + dir,
        publish / skip := true,
        ReflectionBuild.reflected,
        reflectionExclude := Seq("**"),
        Compile / unmanagedSourceDirectories := sources.map(s => (ThisBuild / baseDirectory).value / s),
        ReflectionBuild.excludeSources(excluded*),
        Compile / mainClass := Some("ap0.sn.NativeMain"),
        Compile / sourceGenerators += Def.task {
          val file = (Compile / sourceManaged).value / "ap0" / "sn" / "NativeMain.scala"
          IO.write(
            file,
            s"""package ap0.sn
               |
               |/** Generated by the build (docs/phase6/platforms.md, work item 1): the entry point of a Scala Native check program. */
               |object NativeMain:
               |  def main(args: Array[String]): Unit =
               |    args.toSeq match
               |      case Seq("--registry-dump", file) => ap0.dump.DumpMain.main(Array("--dump", file))
               |      case _                            => $main.main(args)
               |""".stripMargin
          )
          Seq(file)
        }.taskValue
      )

  /** One suite of scalaNativeConformance: the checks main on its JVM classpath (with the registry dump, as in
    * JsCore.suite), and the runner's executable.
    */
  def suite(label: String, runner: ProjectReference, jvm: ProjectReference, jvmMain: String, dump: Boolean = true) = Def.task {
    val c      = fileConverter.value
    val dumpJar = c.toPath((LocalProject("ap0RegistryDump") / Compile / packageBin).value).toFile.getAbsoluteFile
    val jvmCp  = (jvm / Runtime / fullClasspath).value.map(e => c.toPath(e.data).toFile.getAbsoluteFile)
    val exe    = c.toPath((runner / Compile / nativeLink).value).toFile
    val cp     = (jvmCp :+ dumpJar).distinct
    NativeCore.Suite(label, cp, jvmMain, cp, exe, dump)
  }

  /** ap0ScalaNative's `scalaNativeConformance`: links the runners (nativeLink, debug mode), runs every suite on the JVM
    * and natively and compares the lines.
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    scalaNativeConformance := {
      val suites = Seq(
        suite("conformance", LocalProject("ap0SnConformance"), LocalProject("ap0Native"), Ap0.ConformanceMain).value,
        suite("annotations", LocalProject("ap0SnAnnChecks"), LocalProject("ap0AnnChecks"), "ann.checks.AnnotationChecks").value,
        suite("phase1", LocalProject("ap0SnPhase1Checks"), LocalProject("ap0Phase1Checks"), "p1.checks.Phase1Checks").value,
        suite("concurrency", LocalProject("ap0SnConcurrency"), LocalProject("ap0Phase1Checks"), "ap0.dump.Concurrency", dump = false).value,
        {
          val s = suite("phase2", LocalProject("ap0SnPhase2Checks"), LocalProject("ap0Phase2Checks"), "p2.checks.Phase2Checks").value
          // The registry dump of the phase-2 checks without ap0-phase2-java, which Scala Native does not compile (7.4).
          val (java, rest) = s.dumpClasspath.partition(_.getName.startsWith("ap0-phase2-java_"))
          if (java.isEmpty) sys.error("scalaNativeConformance: ap0-phase2-java is not on the classpath of the phase-2 checks")
          s.copy(dumpClasspath = rest)
        },
        suite("ext", LocalProject("ap0SnExtChecks"), LocalProject("ap0ExtApp"), "ext.app.Checks").value,
        suite("synthetic", LocalProject("ap0SnSynthMeta"), LocalProject("ap0Synthetic"), "synth.Main").value,
        suite("property-shape", LocalProject("ap0SnPropertyShapeChecks"), LocalProject("ap0PropertyShapeChecks"), "pshape.checks.PropertyShapeChecks").value,
        suite("phase5", LocalProject("ap0SnPhase5Checks"), LocalProject("ap0Phase5Checks"), "p5.checks.Phase5Checks").value,
        suite("phase4", LocalProject("ap0SnPhase4Checks"), LocalProject("ap0Phase4Checks"), "p4.checks.Phase4Checks").value
      )
      NativeCore.run(suites, target.value / "ap0" / "native-core", streams.value.log)
    }
  )
}
