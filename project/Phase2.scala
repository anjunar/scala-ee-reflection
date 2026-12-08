import sbt.*
import sbt.Keys.*

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.autoImport.*
import com.anjunar.scalaee.reflection.sbt.internal.GeneratorRunner

/** Phase 2 (docs/phase2/report.md): the annotation model of section 8 and Java classes as described types (7.4). The
  * tasks of the phase-2 projects of build.sbt: ap0Phase2Checks/phase2Checks, ap0Phase2Checks/phase2ChecksJvm,
  * ap0Phase2Checks/phase2RegistryDump, ap0Phase2Negative/phase2NegativeCheck. Since phase 3 (P7) the phase-2 fixtures
  * are in the root's golden test (ap0GoldenTest, ap0GoldenUpdate; `goldenModules` here) and forbidden-API scan
  * (forbiddenApiCheck).
  *
  * The generator runner it calls directly is internal to plugin and build (review finding F11 of docs/phase6/freeze.md).
  */
object Phase2 {

  @transient val phase2Checks        = taskKey[Unit]("Phase 2: annotation model and Java classes on the JVM and in a native image, result lines compared")
  @transient val phase2ChecksJvm     = taskKey[Unit]("Phase 2 checks on the JVM only")
  @transient val phase2RegistryDump  = taskKey[Unit]("Phase 2: full registry dump of the phase-2 fixtures, JVM against native image")
  @transient val phase2NegativeCheck = taskKey[Unit]("Phase 2: the generator fails on @reflect violations with R115 and R102 errors and their positions; annotations it cannot render unambiguously get no typed instance")

  /** ap0Phase2Negative: the generator must fail on the @reflect violations of its class directory (8.2, 8.6); it must
    * describe the Java classes of a module without any Scala source (7.4, D11, P6); and it must give an annotation it
    * cannot render unambiguously no typed instance (report addendum).
    */
  lazy val negativeSettings: Seq[Setting[?]] = Seq(
    phase2NegativeCheck := {
      val c        = fileConverter.value
      val log      = streams.value.log
      val classDir = (Compile / classDirectory).value.toPath
      val _        = (Compile / compile).value
      val deps     = (Compile / dependencyClasspath).value.map(e => c.toPath(e.data))
      val out      = target.value / "ap0" / "phase2-negative"
      IO.delete(out)
      val args = Seq(
        "--classes", classDir.toString,
        "--classpath", deps.map(_.toString).mkString(java.io.File.pathSeparator),
        "--sources-out", (out / "scala").toString,
        "--resources-out", (out / "resources").toString,
        "--module-id", "com_anjunar_ap0_phase2_negative",
        "--diagnostics", (out / "diagnostics.txt").toString
      )
      val output      = GeneratorRunner.runForked(Ap0Golden.goldenGenerator.value, args)
      val diagnostics = if ((out / "diagnostics.txt").exists) IO.readLines(out / "diagnostics.txt") else Nil
      val expected = Seq(
        ("error R115", "NotStatic is marked @reflect but does not extend scala.annotation.StaticAnnotation"),
        ("error R115", "parameter x of annotation class p2neg.PlainParam"),
        ("error R115", "parameter z of annotation class p2neg.PlainParam"),
        ("error R102", "@p2neg.Strict on p2neg.Uses.bad"),
        ("warning R102", "@p2neg.Lenient on p2neg.Uses.lenient")
      )
      val found    = expected.map { case (prefix, fragment) => (prefix, fragment, diagnostics.find(d => d.startsWith(prefix) && d.contains(fragment))) }
      val failed   = output.startsWith("error")
      val noOutput = !(out / "scala").exists
      // D11, P6 (decided; phase 3): the Java classes of a module without any Scala source (a copy of ap0/phase2/java's class
      // directory without its TASTy files) are described: the generator hands the inspector a carrier TASTy file of the api.
      val _         = (LocalProject("ap0Phase2Java") / Compile / compile).value
      val javaOnly  = out / "java-only" / "classes"
      IO.copyDirectory((LocalProject("ap0Phase2Java") / Compile / classDirectory).value, javaOnly)
      // A Java-only module has no Scala classes: the copy drops the Scala classes' TASTy and class files (with P6 the
      // inspector runs, and it rejects a Scala class file whose TASTy is missing).
      (javaOnly ** "*.tasty").get().foreach { t =>
        val stem = t.getName.stripSuffix(".tasty")
        (t.getParentFile * (stem + ".class")).get().foreach(IO.delete)
        (t.getParentFile * (stem + "$*.class")).get().foreach(IO.delete)
        IO.delete(t)
      }
      val javaArgs = Seq(
        "--classes", javaOnly.toString,
        "--classpath", deps.map(_.toString).mkString(java.io.File.pathSeparator),
        "--sources-out", (out / "java-only" / "scala").toString,
        "--resources-out", (out / "java-only" / "resources").toString,
        "--module-id", "com_anjunar_ap0_phase2_java_only",
        "--diagnostics", (out / "java-only" / "diagnostics.txt").toString
      )
      val javaOutput      = GeneratorRunner.runForked(Ap0Golden.goldenGenerator.value, javaArgs)
      val javaDiagnostics = if ((out / "java-only" / "diagnostics.txt").exists) IO.readLines(out / "java-only" / "diagnostics.txt") else Nil
      val javaClassCount  = "classes=([0-9]+)".r.findFirstMatchIn(javaOutput).map(_.group(1).toInt).getOrElse(0)
      val javaReported    = javaDiagnostics.find(d => d.startsWith("warning R116") && d.contains("the module has no Scala source"))
      val javaDescribed   = javaClassCount > 0 && javaReported.isEmpty && (out / "java-only" / "scala").exists
      // Report addendum: an annotation written through a secondary constructor (`@specialized(Int, Long)` on a type
      // parameter, as in the standard library), or one whose `new A(name = value)` would not select the constructor
      // written, gets no typed instance and an R102 warning; the generator succeeds and writes no such `new`.
      val _          = (LocalProject("ap0Phase2") / Compile / compile).value
      val overloads  = out / "overloads"
      val ovArgs = Seq(
        "--classes", (LocalProject("ap0Phase2") / Compile / classDirectory).value.toString,
        "--classpath", (LocalProject("ap0Phase2") / Reflect / reflectionDependencyClasspath).value.map(e => c.toPath(e).toString).mkString(java.io.File.pathSeparator),
        "--sources-out", (overloads / "scala").toString,
        "--resources-out", (overloads / "resources").toString,
        "--module-id", "com_anjunar_ap0_phase2_overloads",
        "--diagnostics", (overloads / "diagnostics.txt").toString
      )
      val ovOutput      = GeneratorRunner.runForked(Ap0Golden.goldenGenerator.value, ovArgs)
      val ovDiagnostics = if ((overloads / "diagnostics.txt").exists) IO.readLines(overloads / "diagnostics.txt") else Nil
      val throughSecondary = "written through a secondary constructor "
      val secondary        = "no typed instance, " + throughSecondary
      // 1.1.0 (the ORM's finding): a secondary constructor without a repeated parameter that generated code selects gets
      // its typed instance (o5, o10, o12); one with a repeated parameter still does not.
      val ovExpected = Seq(
        "@scala.specialized on p2.Overloads.A: " + secondary + "(types) with a repeated parameter",
        "@p2.Over on p2.Overloads.A: " + secondary + "(parts) with a repeated parameter",
        "@p2.Over on p2.Overloads.o2: " + secondary + "(parts) with a repeated parameter",
        "@p2.Wide on p2.Overloads.o6: no typed instance, another constructor (x) accepts the same named arguments",
        "@p2.Curried on p2.Overloads.o7: no typed instance, the primary constructor (a)(b) has more than one parameter list",
        "@p2.Holds on p2.Overloads.o8: no typed instance, nested @p2.Over: " + throughSecondary + "(parts)",
        "@scala.specialized on p2.Overloads.m.T: " + secondary + "(types)"
      )
      val ovFound      = ovExpected.map(f => (f, ovDiagnostics.find(d => d.startsWith("warning R102") && d.contains(f))))
      val ovUnexpected = ovDiagnostics.filter(d => Seq("Overloads.o1:", "Overloads.o3:", "Overloads.o4:", "Overloads.o5:", "Overloads.o9:",
        "Overloads.o10:", "Overloads.o11:", "Overloads.o12:", "Overloads.o13:").exists(d.contains))
      val ovSource     = overloads / "scala" / "p2" / "Overloads$$Reflection.scala"
      val ovText       = if (ovSource.exists) IO.read(ovSource) else ""
      val ovInstances  = Seq("new _root_.p2.Over(group = \"g\")", "new _root_.p2.Over()", "new _root_.p2.Twin(n = 3)",
        "new _root_.p2.Holds(inner = new _root_.p2.Over(group = \"h\"))", "new _root_.scala.specialized()", "new _root_.p2.Twin(n = \"abc\")",
        "new _root_.p2.Widened(name = \"x\")", "new _root_.p2.Widened(name = \"y\", length = 10)", "new _root_.p2.Measured(size = 5)",
        "new _root_.p2.Measured(label = \"l\")")
      val ovWritten    = ovInstances.map(i => (i, ovText.contains(i)))
      val ovForbidden  = Seq("specialized(group", "specialized(types", "new _root_.p2.Wide(", "new _root_.p2.Curried", "parts = ").filter(ovText.contains)
      val ovOk = !ovOutput.startsWith("error") && ovFound.forall(_._2.isDefined) && ovUnexpected.isEmpty && ovWritten.forall(_._2) && ovForbidden.isEmpty
      val ok = failed && noOutput && found.forall(_._3.isDefined) && !diagnostics.exists(d => d.startsWith("error") && d.contains("Uses.good")) &&
        !javaOutput.startsWith("error") && javaDescribed && ovOk
      val report = Seq(
        "Phase 2 negative check (8.2, 8.6): the generator on the class directory of ap0/phase2/negative",
        "generator result: " + output.linesIterator.take(1).mkString,
        "generated sources: " + (if (noOutput) "none" else "some (unexpected)")
      ) ++ found.map { case (p, f, d) => (if (d.isDefined) "found    " else "MISSING  ") + p + " ... " + f + d.fold("")(" -> " + _) } ++
        Seq("all diagnostics:") ++ diagnostics.map("  " + _) ++
        Seq(
          "Java classes of a module without Scala source (7.4, D11, P6): the class directory of ap0/phase2/java without its TASTy files",
          "generator result: " + javaOutput.linesIterator.take(1).mkString,
          (if (javaDescribed) "found    " else "MISSING  ") + "described through the carrier: " + javaClassCount + " classes, no R116" + javaReported.fold("")(" (reported: " + _ + ")")
        ) ++
        Seq(
          "Overloaded annotation constructors (report addendum): the generator on the class directory of ap0/phase2/annotations",
          "generator result: " + ovOutput.linesIterator.take(1).mkString
        ) ++ ovFound.map { case (f, d) => (if (d.isDefined) "found    " else "MISSING  ") + "warning R102 ... " + f + d.fold("")(" -> " + _) } ++
        ovUnexpected.map("UNEXPECTED " + _) ++
        ovWritten.map { case (i, w) => (if (w) "written  " else "MISSING  ") + i } ++
        ovForbidden.map("FORBIDDEN written: " + _) ++
        Seq("result: " + (if (ok) "PASS" else "FAIL"))
      IO.write(out / "phase2-negative.txt", report.mkString("", "\n", "\n"))
      report.foreach(l => log.info("[phase2-negative] " + l))
      if (!ok) sys.error("phase-2 negative check failed; see " + (out / "phase2-negative.txt"))
    }
  )

  /** ap0Phase2Checks: the checks main on the JVM and in a native image, its registry dump on both, and the JVM alone. */
  lazy val checksSettings: Seq[Setting[?]] = Seq(
    phase2Checks := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.jvmAndNative(cp, "p2.checks.Phase2Checks", "phase2-checks", target.value / "ap0" / "phase2", streams.value.log)
      ()
    },
    phase2RegistryDump := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "phase2-dump"
      Ap0.dumpRegistry(cp, "p2.checks.Phase2Checks", "phase2", out, streams.value.log, Some(Ap0.buildNative(cp, out, streams.value.log, "p2.checks.Phase2Checks", "phase2-dump")))
      ()
    },
    phase2ChecksJvm := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "phase2"
      val r         = Ap0.runJvm(cp, out, streams.value.log, "p2.checks.Phase2Checks", "phase2-checks-jvm-only")
      IO.write(out / "phase2-checks-jvm-only.txt", (r.stdout ++ r.stderr.map("# " + _)).mkString("", "\n", "\n"))
      if (r.exitCode != 0) sys.error("phase-2 checks failed on the JVM; see " + (out / "phase2-checks-jvm-only.txt"))
    }
  )

  /** The phase-2 fixtures of the root's golden test (Ap0Golden.goldenModules keeps the earlier ones). */
  lazy val goldenModules = Def.task {
    val c    = fileConverter.value
    val base = (ThisBuild / baseDirectory).value.toPath
    Seq(
      Ap0Golden.Module(
        "ap0-phase2",
        (LocalProject("ap0Phase2") / Reflect / reflectionModuleId).value,
        (LocalProject("ap0Phase2") / Compile / classDirectory).value.toPath,
        (LocalProject("ap0Phase2") / Reflect / reflectionDependencyClasspath).value.map(c.toPath(_)),
        base.resolve("ap0/phase2/annotations-metadata"),
        (LocalProject("ap0Phase2") / Reflect / reflectionSourceOutput).value.toPath,
        (LocalProject("ap0Phase2") / Reflect / reflectionResourceOutput).value.toPath
      ),
      Ap0Golden.Module(
        "ap0-phase2-java",
        (LocalProject("ap0Phase2Java") / Reflect / reflectionModuleId).value,
        (LocalProject("ap0Phase2Java") / Compile / classDirectory).value.toPath,
        (LocalProject("ap0Phase2Java") / Reflect / reflectionDependencyClasspath).value.map(c.toPath(_)),
        base.resolve("ap0/phase2/java-metadata"),
        (LocalProject("ap0Phase2Java") / Reflect / reflectionSourceOutput).value.toPath,
        (LocalProject("ap0Phase2Java") / Reflect / reflectionResourceOutput).value.toPath
      )
    )
  }
}
