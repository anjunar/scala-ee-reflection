import java.nio.charset.StandardCharsets.UTF_8

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin
import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.autoImport.*
import org.scalajs.sbtplugin.ScalaJSPlugin
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.{fastLinkJS, fullLinkJS, scalaJSLinkerOutputDirectory, scalaJSUseMainModuleInitializer}

/** Scala.js core (docs/platforms/scalajs-core.md, milestone 3; owner's decision of 2026-12-03 on Q-P11): the checks of
  * the core run on the JVM and on Node.js, and their result lines must be identical, except where architecture document
  * 13.7 documents a difference; such a difference is pinned below, and a pinned difference that no longer occurs fails
  * the check as well.
  *
  * Every suite runs four times: its checks main on the JVM, and the same main linked with `fastLinkJS` and with
  * `fullLinkJS` on Node.js; then the full registry dump (ap0.dump.RegistryDump) of the same classpath on the JVM and on
  * both Node.js outputs. A check that cannot run on Scala.js prints `[SKIP] <number> <title>: <reason>` there; it is
  * paired with the JVM's `[PASS]` line of the same number and title, and the summary line counts it.
  */
object JsCore {

  @transient val jsConformance = taskKey[Unit]("Scala.js core: the conformance, annotation, phase-1, phase-2, extension, property-shape and phase-5 checks and the registry dumps on the JVM and on Node.js (fastLinkJS, fullLinkJS), lines compared")
  @transient val jsSize        = taskKey[Unit]("Scala.js core: fullLinkJS size per described class of the synthetic module (bare, reach, meta, meta-reach), as docs/platforms/spike.md 6")

  /** One suite: the checks main on the JVM and its two Scala.js links. `dumpClasspath` is the JVM classpath of the
    * registry dump: the one of the checks main, without what Scala.js does not compile (ap0-phase2-java).
    */
  final case class Suite(label: String, jvmClasspath: Seq[File], jvmMain: String, dumpClasspath: Seq[File], fast: File, full: File)

  /** A difference that is platform semantics (13.7). `where` is `<suite>` for the result lines of the checks main and
    * `<suite>-dump` for its registry dump; `variants` the links it occurs in. It matches a pair of lines when the JVM's
    * line starts with `prefix` and becomes the Node.js line, exactly, by replacing every occurrence of each `from` with
    * its `to`, in order.
    */
  final case class Pinned(where: String, variants: Set[String], prefix: String, substitutions: Seq[(String, String)], reason: String) {
    def matches(jvm: String, js: String): Boolean =
      jvm != js && jvm.startsWith(prefix) && substitutions.foldLeft(jvm) { case (l, (from, to)) => l.replace(from, to) } == js
    override def toString: String = where + " " + prefix + substitutions.map { case (a, b) => "<" + a + "> -> <" + b + ">" }.mkString(" ")
  }

  private val Both = Set("fast", "full")

  private val BoxedClass =
    "13.7, class names in messages: on Scala.js the class of a number is the smallest box that holds it (3 and 2.0 are java.lang.Byte)"
  private val NumberText = "13.7, number formatting: on Scala.js a Double with an integral value prints without a fraction (1.0 is 1)"
  private val Statics    = "p1.Counters is not in the Scala.js build of the phase-1 fixture (Statics.scala; its @static field fails fullLinkJS)"
  private val JavaShape  =
    "7.4: Scala.js compiles no Java sources, so the Java interface p5.lib.JNamed and Counter, which implements it, and with them the shape [Counter, JNamed] exist on the JVM only (check 12 skipped)"
  private val NoThreads  = "13.7, A-15: Scala.js has no threads, so proceed on another thread is not tried"

  /** The differences 13.7 documents that these checks meet; each must occur in every link it names. The checks of
    * phase 1 and the extension checks print class names of boxed numbers and texts of doubles, which 14.1 says result
    * lines do not (docs/platforms/scalajs-core.md, deviations).
    */
  val pinned: Seq[Pinned] = Seq(
    Pinned("phase1", Both, "[PASS] 16 ", Seq("got java.lang.Integer" -> "got java.lang.Byte"), BoxedClass),
    Pinned("phase1", Both, "[PASS] 20 ", Seq("(java.lang.Integer, java.lang.Integer)" -> "(java.lang.Byte, java.lang.Byte)"), BoxedClass),
    Pinned("phase1", Both, "[PASS] 44 ", Seq("unit -> Meter(1.0)" -> "unit -> Meter(1)", "got java.lang.Double" -> "got java.lang.Byte"), NumberText + "; " + BoxedClass),
    Pinned("phase1", Both, "[PASS] 47 ", Seq("Counters: instances static: Int @static(); created: Long" -> "Counters: not described"), Statics),
    Pinned("ext", Both, "[ran]     generic class with the val form: ", Seq("-> 3 (Integer)" -> "-> 3 (Byte)"), BoxedClass),
    Pinned("ext", Both, "[ran]     (a) hydrate 1000 Order rows ", Seq("sum of amounts 249750.0" -> "sum of amounts 249750", "customer-0, 0.0, true" -> "customer-0, 0, true"), NumberText),
    Pinned("ext", Both, "[ran]     (b) hydrate 1000 OrderRecord rows ", Seq("customer-0, 0.0, true" -> "customer-0, 0, true"), NumberText),
    // Phase 6 (docs/phase6/types.md, section 2): opaque parameters, generic helpers, top-level wrappers.
    Pinned("ext", Both, "[refused] opaque type parameter rejects widening: ", Seq("got java.lang.Integer" -> "got java.lang.Byte"), BoxedClass),
    Pinned("ext", Both, "[ran]     higher-kinded type parameter: ", Seq(": 3 (Integer)" -> ": 3 (Byte)"), BoxedClass),
    Pinned("ext", Both, "[ran]     top-level definitions: ", Seq("answer = 42 (Integer)" -> "answer = 42 (Byte)"), BoxedClass),
    // Generated proxies, milestone 5 (docs/proxies/generated-proxies.md, 11.4).
    Pinned("phase5", Both, "[PASS] 03 ", Seq("proceed on another thread ran the method there (A-15)" -> "proceed on another thread not tried: no threads on Scala.js (A-15)"), NoThreads),
    Pinned("phase5", Both, "[PASS] 09 ", Seq("28 registered shapes" -> "27 registered shapes", " [Counter, JNamed]" -> ""), JavaShape),
    Pinned("phase5", Both, "RESULT: ", Seq("RESULT: 30 passed, 0 failed" -> "RESULT: 28 passed, 0 failed, 2 skipped (12, 26)"), JavaShape + "; phase 6a: no Java serialisation on Scala.js (check 26 skipped)")
  )

  /** Classes the Scala.js build of a fixture leaves out: their blocks are removed from the JVM's registry dump and their
    * ids from its module and query lines, and the count of classes is lowered, before the comparison. Each must be in
    * the JVM's dump, or the check fails.
    */
  final case class Absent(where: String, ids: Seq[String], reason: String)

  val absent: Seq[Absent] = Seq(
    Absent(
      "phase1-dump",
      Seq("p1/Counters#", "p1/Counters."),
      "p1/Statics.scala is not in the Scala.js build of the phase-1 fixture: Scala 3's Scala.js back end emits a class initializer for its @static field, which fullLinkJS refuses"
    ),
    Absent("phase5-dump", Seq("p5/lib/JNamed#", "com/acme/proxy/Counter#", "com/acme/proxy/NamedCounter#"), JavaShape)
  )

  /** The JVM's dump without the classes `ids`, and the ids it did not hold. */
  def withoutClasses(lines: Seq[String], ids: Seq[String]): (Seq[String], Seq[String]) = {
    val drop    = ids.toSet
    val missing = ids.filterNot(id => lines.contains("class " + id))
    val out     = Vector.newBuilder[String]
    var skipping = false
    lines.foreach { l =>
      if (l.startsWith("class ")) skipping = drop(l.stripPrefix("class "))
      else if (!l.startsWith(" ")) skipping = false
      if (!skipping) out += l
    }
    val Bracketed = """\[([^\[\]]*)\]""".r
    def filterList(s: String) = s.split(',').filterNot(drop).mkString(",")
    val removed = ids.size - missing.size
    // The queries about an absent class itself (subtypesOf, annotatedWith) are left out too.
    val result = out.result().filterNot(l => l.startsWith("query ") && l.split(' ').lift(2).exists(drop)).map {
      case l if l.startsWith("classes ") => "classes " + (l.stripPrefix("classes ").trim.toInt - removed)
      case l if l.startsWith("module ") =>
        l.split(' ').map(w => if (w.startsWith("classes=")) "classes=" + filterList(w.stripPrefix("classes=")) else w).mkString(" ")
      case l if l.startsWith("query ") => Bracketed.replaceAllIn(l, m => java.util.regex.Matcher.quoteReplacement("[" + filterList(m.group(1)) + "]"))
      case l => l
    }
    (result, missing)
  }

  /** Generator.JsStaticField on Scala.js: the generator's diagnostics and generated getter of p1.Counters (a `@static`
    * field) for Scala.js and for the JVM.
    */
  final case class StaticsPin(jsDiagnostics: File, jsSources: File, jvmDiagnostics: File, jvmSources: File)

  private val JsStaticField =
    "a @static field is read and written only inside its class on Scala.js (Scala 3's Scala.js back end fails on any other access)"

  /** The result lines of the pin and its failures. */
  def statics(p: StaticsPin): (Seq[String], Seq[String]) = {
    val expected = "property p1/Counters.instances. is not readable: " + JsStaticField
    val jsInfo   = Ap0.lines(p.jsDiagnostics).filter(l => l.startsWith("info R112 ") && l.endsWith(expected))
    val jvmNote  = Ap0.lines(p.jvmDiagnostics).filter(_.contains("p1/Counters.instances. is not readable"))
    def getter(dir: File): Boolean = IO.read(dir / "p1" / "Counters$$Reflection.scala", UTF_8).contains("case 0 => t.instances")
    val jsGetter  = getter(p.jsSources)
    val jvmGetter = getter(p.jvmSources)
    val lines = Seq(
      s"@static on Scala.js: R112 info for p1/Counters.instances (${if (jsInfo.nonEmpty) "present" else "MISSING"}), generated getter ${if (jsGetter) "PRESENT" else "absent"}; " +
        s"JVM: R112 ${if (jvmNote.isEmpty) "absent" else "PRESENT"}, generated getter ${if (jvmGetter) "present" else "MISSING"}"
    )
    val failures =
      (if (jsInfo.isEmpty) Seq("statics: the generator for Scala.js reported no R112 info <" + expected + "> in " + p.jsDiagnostics) else Nil) ++
        (if (jsGetter) Seq("statics: the generated metadata for Scala.js reads p1.Counters.instances") else Nil) ++
        (if (jvmNote.nonEmpty) Seq("statics: the JVM's generator reports p1.Counters.instances as not readable: " + jvmNote.mkString("; ")) else Nil) ++
        (if (!jvmGetter) Seq("statics: the JVM's generated metadata has no getter for p1.Counters.instances") else Nil)
    (lines, failures)
  }

  private val Skip    = """\[SKIP\] (\d+) (.*?): (.*)""".r
  private val Summary = """(Summary|RESULT): (\d+) passed, (\d+) failed""".r

  final case class Outcome(where: String, variant: String, lines: Int, identical: Int, skipped: Int, pinnedUsed: Seq[Pinned], unpinned: Seq[String])

  /** Compares the JVM's lines with one output of another platform (`platform`, for the messages), with `pins` the
    * differences that platform declares (Scala Native uses the same comparison with its own, project/NativeCore.scala).
    */
  def compare(where: String, variant: String, jvm: Seq[String], js: Seq[String], pins: Seq[Pinned] = pinned, platform: String = "Node.js"): Outcome = {
    val skips  = js.collect { case l @ Skip(n, title, _) => (l, n.toInt, title) }
    val unpinned = Vector.newBuilder[String]
    // A [SKIP] line is paired with the JVM's [PASS] line of the same number and title.
    val pairedJvm = skips.flatMap { case (l, n, title) =>
      val prefix = "[PASS] " + (if (n < 10) "0" else "") + n + " " + title + ":"
      jvm.find(_.startsWith(prefix)) match {
        case Some(p) => Seq(p)
        case None    => unpinned += s"$where/$variant: $l has no [PASS] line of the same number and title on the JVM"; Nil
      }
    }.toSet
    val jvmRest = jvm.filterNot(pairedJvm.contains)
    val jsRest  = js.filterNot(l => Skip.pattern.matcher(l).matches)
    // The summary line counts the skipped checks as passed on the JVM.
    def summary(j: String, s: String): Boolean = (j, s) match {
      case (Summary(k1, p1, f1), Summary(k2, p2, f2)) => k1 == k2 && f1 == f2 && p1.toInt == p2.toInt + skips.size
      case _                                          => false
    }
    val used      = Vector.newBuilder[Pinned]
    var identical = 0
    if (jvmRest.size != jsRest.size) unpinned += s"$where/$variant: ${jvmRest.size} lines on the JVM, ${jsRest.size} on $platform (after pairing ${skips.size} skipped checks)"
    jvmRest.zip(jsRest).zipWithIndex.foreach { case ((j, s), i) =>
      if (j == s || (skips.nonEmpty && summary(j, s))) identical += 1
      else
        pins.find(p => p.where == where && p.variants(variant) && p.matches(j, s)) match {
          case Some(p) => used += p
          case None    => unpinned += s"$where/$variant line ${i + 1}:\n  jvm    $j\n  ${if (platform == "Node.js") "js    " else "native"} $s"
        }
    }
    Outcome(where, variant, jvmRest.size, identical, skips.size, used.result(), unpinned.result())
  }

  private def node(js: File, args: Seq[String], out: File, label: String, log: Logger): Seq[String] = {
    val (exit, wall) = Ap0.exec(Seq("node", js.getAbsolutePath) ++ args, out / s"$label-stdout.txt", out / s"$label-stderr.txt")
    val stdout       = Ap0.lines(out / s"$label-stdout.txt")
    log.info(s"[js-core] $label: exit $exit, ${stdout.size} lines, $wall ms")
    if (exit != 0) sys.error(s"$label exited with $exit; see ${out / s"$label-stderr.txt"}")
    stdout
  }

  def run(suites: Seq[Suite], staticsPin: StaticsPin, out: File, log: Logger): Unit = {
    IO.delete(out)
    IO.createDirectory(out)
    val absentMissing = Vector.newBuilder[String]
    val outcomes = suites.flatMap { s =>
      val jvm = Ap0.runJvm(s.jvmClasspath, out, log, s.jvmMain, s"${s.label}-jvm")
      if (jvm.exitCode != 0) sys.error(s"${s.label}: the JVM run exited with ${jvm.exitCode}; see $out")
      val jvmDumpFile = out / s"${s.label}-dump-jvm.txt"
      val jvmDump     = Ap0.runJvm(s.dumpClasspath, out, log, "ap0.dump.DumpMain", s"${s.label}-jvm-dump", Seq("--dump", jvmDumpFile.getAbsolutePath))
      if (jvmDump.exitCode != 0) sys.error(s"${s.label}: the JVM dump exited with ${jvmDump.exitCode}; see $out")
      val (jvmDumpLines, missing) = absent.filter(_.where == s.label + "-dump").foldLeft((Ap0.lines(jvmDumpFile), Seq.empty[String])) {
        case ((lines, miss), a) => val (l, m) = withoutClasses(lines, a.ids); (l, miss ++ m)
      }
      absentMissing ++= missing.map(id => s"${s.label}-dump: the class $id, listed as absent on Scala.js, is not in the JVM's dump")
      if (absent.exists(_.where == s.label + "-dump"))
        IO.write(out / s"${s.label}-dump-jvm-compared.txt", jvmDumpLines.mkString("", "\n", "\n"), UTF_8)
      Seq("fast" -> s.fast, "full" -> s.full).flatMap { case (variant, js) =>
        val lines    = node(js, Nil, out, s"${s.label}-$variant", log)
        val dumpFile = out / s"${s.label}-dump-$variant.txt"
        node(js, Seq("--registry-dump", dumpFile.getAbsolutePath), out, s"${s.label}-$variant-dump", log)
        Seq(
          compare(s.label, variant, jvm.stdout, lines),
          compare(s.label + "-dump", variant, jvmDumpLines, Ap0.lines(dumpFile))
        )
      }
    }
    val (staticsLines, staticsFailures) = statics(staticsPin)
    val usedPins = outcomes.flatMap(_.pinnedUsed).toSet
    // A pinned difference must occur in every link it names.
    val stale = pinned.flatMap(p => p.variants.toSeq.sorted.collect {
      case v if !outcomes.exists(o => o.where == p.where && o.variant == v && o.pinnedUsed.contains(p)) => s"pinned difference no longer occurs in $v: $p"
    })
    val failures = outcomes.flatMap(_.unpinned) ++ stale ++ absentMissing.result() ++ staticsFailures
    val table = outcomes.map(o =>
      f"${o.where}%-22s ${o.variant}%-4s lines ${o.lines}%6d  identical ${o.identical}%6d  skipped ${o.skipped}%2d  pinned ${o.pinnedUsed.size}%3d  unpinned ${o.unpinned.size}%3d"
    )
    val summary =
      Seq("Scala.js core conformance (docs/platforms/scalajs-core.md, milestone 3): JVM against Node.js, fastLinkJS and fullLinkJS") ++
        table ++
        Seq(s"pinned differences (13.7): ${pinned.size} listed, ${usedPins.size} occurred") ++
        pinned.map(p => s"  ${p.where} [${p.variants.toSeq.sorted.mkString(",")}] ${p.prefix.trim}: ${p.reason}") ++
        Seq(s"classes absent on Scala.js: ${absent.size} entries") ++
        absent.map(a => s"  ${a.where} ${a.ids.mkString(", ")}: ${a.reason}") ++
        staticsLines ++
        Seq(if (failures.isEmpty) "result: PASS" else s"result: FAIL, ${failures.size} differences") ++
        failures
    IO.write(out / "summary.txt", summary.mkString("", "\n", "\n"), UTF_8)
    summary.foreach(l => log.info("[js-core] " + l))
    if (failures.nonEmpty) sys.error("Scala.js core conformance: the JVM and Node.js differ; see " + (out / "summary.txt"))
  }

  /** One program of the size measurement: its fullLinkJS output and the number of described classes it must report. */
  final case class SizeProgram(label: String, full: File, classes: Int)

  /** docs/platforms/spike.md 6.1: raw, gzip level 9 and brotli quality 11 of the four fullLinkJS outputs, and the growth
    * per described class with metadata (meta − bare), with the reach main's own code (meta-reach − meta) taken out of
    * the application code that metadata makes reachable (reach − bare).
    */
  def size(programs: Seq[SizeProgram], divisor: Int, root: File, out: File, log: Logger): Unit = {
    IO.delete(out)
    IO.createDirectory(out)
    val script = out / "sizes.js"
    IO.write(
      script,
      """const fs = require('fs'), zlib = require('zlib');
        |for (const f of process.argv.slice(2)) {
        |  const buf = fs.readFileSync(f), text = buf.toString('utf8');
        |  const gz = zlib.gzipSync(buf, { level: 9 }).length;
        |  const br = zlib.brotliCompressSync(buf, { params: { [zlib.constants.BROTLI_PARAM_QUALITY]: 11 } }).length;
        |  let spec = 0, index = 0;
        |  for (const m of text.matchAll(/"anjunar-(spec|index) \d(?:[^"\\]|\\.)*"/g)) { if (m[1] === 'spec') spec += m[0].length; else index += m[0].length; }
        |  console.log([buf.length, gz, br, spec, index].join('\t'));
        |}
        |""".stripMargin,
      UTF_8
    )
    val rows = programs.map { p =>
      val lines = node(p.full, Nil, out, p.label, log)
      val first = lines.headOption.getOrElse("")
      if (!first.startsWith(s"synthetic module: ${p.classes} described classes")) sys.error(s"${p.label}: expected ${p.classes} described classes, printed <$first>")
      val v = node(script, Seq(p.full.getAbsolutePath), out, p.label + "-sizes", log).head.split('\t').map(_.toLong)
      p.label -> ((v(0), v(1), v(2), v(3), v(4)))
    }.toMap
    def col(f: ((Long, Long, Long, Long, Long)) => Long) = Seq("bare", "reach", "meta", "meta-reach").map(l => f(rows(l)))
    def fmt(n: Long) = String.format(java.util.Locale.ROOT, "%,d", java.lang.Long.valueOf(n))
    def perClass(f: ((Long, Long, Long, Long, Long)) => Long): (Long, Long) = {
      val c         = col(f)
      val growth    = c(2) - c(0)
      val reachable = c(1) - c(0) - (c(3) - c(2))
      (Math.round(growth.toDouble / divisor), Math.round(reachable.toDouble / divisor))
    }
    val (rawG, rawR) = perClass(_._1)
    val (gzG, gzR)   = perClass(_._2)
    val (brG, brR)   = perClass(_._3)
    val metaSpec     = rows("meta")._4 + rows("meta")._5
    val report = Seq(
      s"Scala.js core: fullLinkJS size of the synthetic module (docs/platforms/scalajs-core.md; method of docs/platforms/spike.md 6.1), divisor $divisor",
      "| Bytes | bare | reach | meta | meta-reach |",
      "|---|---|---|---|---|",
      "| raw | " + col(_._1).map(fmt).mkString(" | ") + " |",
      "| gzip -9 | " + col(_._2).map(fmt).mkString(" | ") + " |",
      "| brotli 11 | " + col(_._3).map(fmt).mkString(" | ") + " |",
      "",
      "| Per described class | raw | gzip | brotli |",
      "|---|---|---|---|",
      s"| growth with metadata (meta - bare) | ${fmt(rawG)} B | ${fmt(gzG)} B | ${fmt(brG)} B |",
      s"| of which application code made reachable (reach - bare - (meta-reach - meta)) | ${fmt(rawR)} B | ${fmt(gzR)} B | ${fmt(brR)} B |",
      s"| of which metadata | ${fmt(rawG - rawR)} B | ${fmt(gzG - gzR)} B | ${fmt(brG - brR)} B |",
      s"| ... encoded specifications and index (string literals) | ${fmt(Math.round(metaSpec.toDouble / divisor))} B | | |",
      s"| ... code and class data of the metadata classes, module class and module list | ${fmt(rawG - rawR - Math.round(metaSpec.toDouble / divisor))} B | | |",
      "",
      "reach main's own code (meta-reach - meta): " + fmt(rows("meta-reach")._1 - rows("meta")._1) + " B raw"
    ) ++ programs.map(p => s"${p.label}: " + root.toPath.relativize(p.full.toPath).toString.replace('\\', '/'))
    IO.write(out / "size.txt", report.mkString("", "\n", "\n"), UTF_8)
    report.foreach(l => log.info("[js-size] " + l))
  }

  // The projects of build.sbt's Scala.js block (docs/platforms/scalajs-core.md, milestone 3): every fixture is the JVM
  // fixture's sources compiled for Scala.js under the JVM project's name, so that module ids and registry are the same;
  // the plugin describes it where the JVM project has the plugin. Each checks main is linked as its own program (a
  // runner: the checks sources, no class of it described, the module list the plugin generates for the linked program)
  // whose entry point reads the arguments Node.js was started with.

  val apiJS: ClasspathDep[ProjectReference]          = ClasspathDependency(LocalProject("scalaEeReflectionApiJS"), None)
  val runtimeJS: ClasspathDep[ProjectReference]      = ClasspathDependency(LocalProject("scalaEeReflectionRuntimeJS"), None)
  val registryDumpJS: ClasspathDep[ProjectReference] = ClasspathDependency(LocalProject("ap0RegistryDumpJS"), None)

  /** A fixture compiled for Scala.js: the sources of `sources` (paths from the build root) under the JVM project's name. */
  def fixture(id: String, dir: String, jvmName: String, sources: Seq[String], described: Boolean, deps: ClasspathDep[ProjectReference]*): Project = {
    val p = Project(id, file("ap0/js/" + dir))
      .enablePlugins(ScalaJSPlugin)
      .dependsOn((apiJS +: deps)*)
      .settings(
        name := jvmName,
        publish / skip := true,
        Compile / unmanagedSourceDirectories := sources.map(s => (ThisBuild / baseDirectory).value / s)
      )
    if (described) p.enablePlugins(ScalaEeReflectionPlugin).settings(ReflectionBuild.reflected) else p
  }

  /** A program for Node.js: `main` called with the arguments of the `node` command, or, with `--registry-dump <file>`, the
    * registry dump. With `moduleList` the plugin generates the program's module list and describes none of its classes;
    * without it the program has no module list, and its registry is empty (the bare and reach programs of `jsSize`).
    */
  def runner(id: String, dir: String, main: String, sources: Seq[String], excluded: Seq[String], moduleList: Boolean, deps: ClasspathDep[ProjectReference]*): Project = {
    val p = Project(id, file("ap0/js/" + dir))
      .enablePlugins(ScalaJSPlugin)
      .dependsOn((Seq(apiJS, runtimeJS, registryDumpJS) ++ deps)*)
      .settings(
        name := "ap0-js-" + dir,
        publish / skip := true,
        Compile / unmanagedSourceDirectories := sources.map(s => (ThisBuild / baseDirectory).value / s),
        ReflectionBuild.excludeSources(excluded*),
        scalaJSUseMainModuleInitializer := true,
        Compile / mainClass := Some("ap0.js.NodeMain"),
        Compile / sourceGenerators += Def.task {
          val file = (Compile / sourceManaged).value / "ap0" / "js" / "NodeMain.scala"
          IO.write(
            file,
            s"""package ap0.js
               |
               |import scala.scalajs.js
               |
               |/** Generated by the build (docs/platforms/scalajs-core.md, milestone 3): the entry point on Node.js. */
               |object NodeMain:
               |  def main(unused: Array[String]): Unit =
               |    val argv = js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].toSeq.drop(2)
               |    argv match
               |      case Seq("--registry-dump", file) => ap0.dump.DumpMain.main(Array("--dump", file))
               |      case _                            => $main.main(argv.toArray)
               |""".stripMargin
          )
          Seq(file)
        }.taskValue
      )
    if (moduleList) p.enablePlugins(ScalaEeReflectionPlugin).settings(ReflectionBuild.reflected, reflectionExclude := Seq("**")) else p
  }

  /** One suite of jsConformance: the checks main on its JVM classpath, and the runner's two links. The JVM classpath gets
    * the registry dump (ap0-registry-dump) in every suite, which ap0-ann-checks does not depend on.
    */
  def suite(label: String, runner: ProjectReference, jvm: ProjectReference, jvmMain: String) = Def.task {
    val c      = fileConverter.value
    val dump   = c.toPath((LocalProject("ap0RegistryDump") / Compile / packageBin).value).toFile.getAbsoluteFile
    val jvmCp  = (jvm / Runtime / fullClasspath).value.map(e => c.toPath(e.data).toFile.getAbsoluteFile)
    val _      = (runner / Compile / fastLinkJS).value
    val _      = (runner / Compile / fullLinkJS).value
    val fast   = (runner / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value / "main.js"
    val full   = (runner / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.js"
    val cp     = (jvmCp :+ dump).distinct
    JsCore.Suite(label, cp, jvmMain, cp, fast, full)
  }

  /** ap0JsCore's `jsConformance` (every suite on the JVM and on Node.js, fastLinkJS and fullLinkJS, lines compared) and
    * `jsSize` (the synthetic module measured as docs/platforms/spike.md 6 did).
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    jsConformance := {
      val suites = Seq(
        suite("conformance", LocalProject("ap0JsConformance"), LocalProject("ap0Native"), Ap0.ConformanceMain).value,
        suite("annotations", LocalProject("ap0JsAnnChecks"), LocalProject("ap0AnnChecks"), "ann.checks.AnnotationChecks").value,
        suite("phase1", LocalProject("ap0JsPhase1Checks"), LocalProject("ap0Phase1Checks"), "p1.checks.Phase1Checks").value,
        {
          val s = suite("phase2", LocalProject("ap0JsPhase2Checks"), LocalProject("ap0Phase2Checks"), "p2.checks.Phase2Checks").value
          // The registry dump of the phase-2 checks without ap0-phase2-java, which Scala.js does not compile (7.4).
          val (java, rest) = s.dumpClasspath.partition(_.getName.startsWith("ap0-phase2-java_"))
          if (java.isEmpty) sys.error("jsConformance: ap0-phase2-java is not on the classpath of the phase-2 checks")
          s.copy(dumpClasspath = rest)
        },
        suite("ext", LocalProject("ap0JsExtChecks"), LocalProject("ap0ExtApp"), "ext.app.Checks").value,
        suite("synthetic", LocalProject("ap0JsSynthMeta"), LocalProject("ap0Synthetic"), "synth.Main").value,
        suite("property-shape", LocalProject("ap0JsPropertyShapeChecks"), LocalProject("ap0PropertyShapeChecks"), "pshape.checks.PropertyShapeChecks").value,
        // Generated proxies, milestone 5: the phase-5 suite through the generated proxy classes.
        suite("phase5", LocalProject("ap0JsPhase5Checks"), LocalProject("ap0Phase5Checks"), "p5.checks.Phase5Checks").value,
        // Phase 4: type information and conformance through the registry.
        suite("phase4", LocalProject("ap0JsPhase4Checks"), LocalProject("ap0Phase4Checks"), "p4.checks.Phase4Checks").value
      )
      // Generator.JsStaticField: the metadata of p1/Statics.scala compiled for Scala.js, against the JVM's.
      val _ = (LocalProject("ap0JsStatics") / Reflect / compile).value
      val _ = (LocalProject("ap0Phase1") / Reflect / compile).value
      val statics = JsCore.StaticsPin(
        (LocalProject("ap0JsStatics") / Reflect / reflectionDiagnosticsOutput).value / ((LocalProject("ap0JsStatics") / Reflect / reflectionModuleId).value + ".txt"),
        (LocalProject("ap0JsStatics") / Reflect / reflectionSourceOutput).value,
        (LocalProject("ap0Phase1") / Reflect / reflectionDiagnosticsOutput).value / ((LocalProject("ap0Phase1") / Reflect / reflectionModuleId).value + ".txt"),
        (LocalProject("ap0Phase1") / Reflect / reflectionSourceOutput).value
      )
      JsCore.run(suites, statics, target.value / "ap0" / "js-core", streams.value.log)
    },
    jsSize := {
      val _ = (LocalProject("ap0JsSynthBare") / Compile / fullLinkJS).value
      val _ = (LocalProject("ap0JsSynthReach") / Compile / fullLinkJS).value
      val _ = (LocalProject("ap0JsSynthMeta") / Compile / fullLinkJS).value
      val _ = (LocalProject("ap0JsSynthMetaReach") / Compile / fullLinkJS).value
      JsCore.size(
        Seq(
          JsCore.SizeProgram("bare", (LocalProject("ap0JsSynthBare") / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.js", 0),
          JsCore.SizeProgram("reach", (LocalProject("ap0JsSynthReach") / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.js", 0),
          JsCore.SizeProgram("meta", (LocalProject("ap0JsSynthMeta") / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.js", 1112),
          JsCore.SizeProgram("meta-reach", (LocalProject("ap0JsSynthMetaReach") / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.js", 1112)
        ),
        1112,
        (LocalRootProject / baseDirectory).value,
        target.value / "ap0" / "js-size",
        streams.value.log
      )
    }
  )
}
