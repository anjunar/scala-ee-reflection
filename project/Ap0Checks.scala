import sbt.*
import sbt.Keys.*

import com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin.autoImport.*

/** The checks of the AP0 projects of build.sbt, wired to their keys (project/Ap0.scala): the conformance main on the JVM
  * and as a native image (ap0Native), the measurements of 17.5 and docs/phase1/abi2.md (ap0Synthetic, ap0Realistic and
  * the modules around them), the extension corpus, the effective annotations, the phase-1 checks and the size limits of
  * 10.7. Each value is the settings of one project; build.sbt adds them to that project.
  */
object Ap0Checks {

  /** ap0Native: the conformance main on the JVM and as a native image, the agent trace, the registry dump and the
    * measurement of the fixture.
    */
  lazy val native: Seq[Setting[?]] = Seq(
    Ap0.conformanceClasspath := {
      val converter = fileConverter.value
      (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
    },
    Ap0.jvmConformance := Ap0.runJvm(Ap0.conformanceClasspath.value, target.value / "ap0", streams.value.log),
    Ap0.agentTrace := Ap0.runAgentTrace(Ap0.conformanceClasspath.value, target.value / "ap0", streams.value.log),
    Ap0.nativeImage := Ap0.buildNative(Ap0.conformanceClasspath.value, target.value / "ap0", streams.value.log),
    Ap0.nativeConformance := Ap0.runNative(Ap0.nativeImage.value, target.value / "ap0", streams.value.log),
    Ap0.nativeCompare := Ap0.compare(Ap0.jvmConformance.value, Ap0.nativeConformance.value, target.value / "ap0", streams.value.log),
    // 13.4 (phase 6b): the same main with the registry initialised at image build time (Ap0.BuildTimeInit). Review
    // finding F9 (6c): also the proxy program of phase 5, its lines compared with the JVM's, and a registry conflict
    // while the image is built (Ap0.buildTimeInitConflict).
    Ap0.nativeCompareBuildTimeInit := {
      val out       = target.value / "ap0" / "build-time-init"
      val log       = streams.value.log
      val converter = fileConverter.value
      def classpath(entries: Seq[Attributed[xsbti.HashedVirtualFileRef]]) = entries.map(e => converter.toPath(e.data).toFile)
      val proxyCp    = classpath((LocalProject("ap0Phase5Checks") / Runtime / fullClasspath).value)
      val conflictCp = classpath((LocalProject("ap0DupConflict") / Runtime / fullClasspath).value)
      val image = Ap0.buildNative(Ap0.conformanceClasspath.value, out, log, Ap0.ConformanceMain, "ap0-conformance-build-time-init", Ap0.BuildTimeInit)
      Ap0.compare(Ap0.jvmConformance.value, Ap0.runNative(image, out, log), out, log)
      Ap0.jvmAndNative(proxyCp, Phase5.Main, "phase5-build-time-init", out / "phase5", log, nativeOptions = Ap0.BuildTimeInit)
      Ap0.buildTimeInitConflict(conflictCp, out / "conflict", log)
    },
    // Equivalence oracle: the full registry dump of the conformance main, on the JVM and in the native image.
    Ap0.registryDump := Ap0.dumpRegistry(
      Ap0.conformanceClasspath.value,
      Ap0.ConformanceMain,
      "fixture",
      target.value / "ap0" / "dump",
      streams.value.log,
      Some(Ap0.nativeImage.value)
    ),
    Ap0.measureNative := Ap0.measure(
      "fixture",
      Ap0.conformanceClasspath.value,
      Ap0.withoutMetadata(
        Ap0.conformanceClasspath.value,
        Seq("ap0-app_3" -> (LocalProject("ap0App") / Compile / classDirectory).value, "ap0-domain_3" -> (LocalProject("ap0Domain") / Compile / classDirectory).value)
      ),
      Ap0.ConformanceMain,
      target.value / "ap0" / "measure",
      streams.value.log
    )
  )

  /** ap0Synthetic: its measurement (against the third executable of ap0SyntheticReach), registry dumps, the run without
    * any metadata module (F10) and the ADR-007 scan of its generated classes.
    */
  lazy val synthetic: Seq[Setting[?]] = Seq(
    Ap0.measureNative := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.measure(
        "synthetic",
        cp,
        Ap0.withoutMetadata(cp, Seq("ap0-synthetic_3" -> (Compile / classDirectory).value)),
        "synth.Main",
        target.value / "ap0" / "measure",
        streams.value.log,
        reachable = Some(
          (
            Ap0.withoutMetadata(
              (LocalProject("ap0SyntheticReach") / Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile),
              Seq("ap0-synthetic_3" -> (Compile / classDirectory).value)
            ),
            "synth.reach.Main"
          )
        )
      )
    },
    // Equivalence oracle: the full registry dump of the synthetic module (JVM).
    Ap0.registryDump := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.dumpRegistry(cp, "synth.Main", "synthetic", target.value / "ap0" / "dump", streams.value.log)
    },
    // The same dump on the JVM and in a native image (first written for the AP0-R prototype, docs/ap0r/prototype.md).
    Ap0.registryDumpNative := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "dump-native"
      Ap0.dumpRegistry(cp, "synth.Main", "synthetic", out, streams.value.log, Some(Ap0.buildNative(cp, out, streams.value.log, "synth.Main", "synthetic-dump")))
    },
    // F10: the same main with the runtime but without any metadata module, on the JVM and as a native image.
    Ap0.noModuleCheck := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.noModule(
        Ap0.withoutMetadata(cp, Seq("ap0-synthetic_3" -> (Compile / classDirectory).value)),
        "synth.Main",
        "synthetic module: 0 described classes",
        target.value / "ap0" / "no-module",
        streams.value.log
      )
    },
    // ADR-007 scan of the generated classes of the synthetic module and the edge cases.
    Ap0.forbiddenApiCheck := {
      val _ = (Reflect / compile).value
      ForbiddenApiScan.run(
        Seq(ForbiddenApiScan.Target("ap0-synthetic (generated)", (Reflect / classDirectory).value, generated = true)),
        target.value / "ap0" / "forbidden-api-scan.txt",
        streams.value.log
      )
    }
  )

  /** ap0Realistic: its measurement with the method of 14.4 against the third executable of ap0RealisticReach, the
    * registry dump on the JVM and in a native image, and the sizes of the described classes.
    */
  lazy val realistic: Seq[Setting[?]] = Seq(
    Ap0.measureNative := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.measure(
        "realistic",
        cp,
        Ap0.withoutMetadata(cp, Seq("ap0-realistic_3" -> (Compile / classDirectory).value)),
        "real.Main",
        target.value / "ap0" / "measure",
        streams.value.log,
        reachable = Some(
          (
            Ap0.withoutMetadata(
              (LocalProject("ap0RealisticReach") / Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile),
              Seq("ap0-realistic_3" -> (Compile / classDirectory).value)
            ),
            "real.reach.Main"
          )
        )
      )
    },
    // The registry dump of the realistic module on the JVM and in a native image, compared byte for byte.
    Ap0.registryDumpNative := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "dump-native"
      Ap0.dumpRegistry(cp, "real.Main", "realistic", out, streams.value.log, Some(Ap0.buildNative(cp, out, streams.value.log, "real.Main", "realistic-dump")))
    },
    // The sizes of the described classes (real.Main --stats), JVM.
    Ap0.largeCheck := {
      val _         = (Reflect / compile).value
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "stats"
      val r         = Ap0.runJvm(cp, out, streams.value.log, "real.Main", "realistic-stats", Seq("--stats"))
      IO.write(out / "realistic-stats.txt", (r.stdout ++ r.stderr.map("# " + _)).mkString("", "\n", "\n"))
      if (r.exitCode != 0) sys.error("real.Main --stats failed")
    }
  )

  /** ap0RealisticAnnotated: measured as ap0Realistic is measured, without the third executable. */
  lazy val realisticAnnotated: Seq[Setting[?]] = realisticScoped("realistic-annotated")

  /** ap0RealisticMembers (1.1.0, RR-V1): measured as ap0RealisticAnnotated is measured. */
  lazy val realisticMembers: Seq[Setting[?]] = realisticScoped("realistic-members")

  private def realisticScoped(label: String): Seq[Setting[?]] = Seq(
    Ap0.measureNative := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.measure(
        label,
        cp,
        Ap0.withoutMetadata(cp, Seq(("ap0-" + label + "_3") -> (Compile / classDirectory).value)),
        "real.Main",
        target.value / "ap0" / "measure",
        streams.value.log
      )
    }
  )

  /** ap0SyntheticDiff: calls over every member of the synthetic module, the memory of its registry, and concurrent first
    * access.
    */
  lazy val syntheticDiff: Seq[Setting[?]] = Seq(
    Ap0.differentialCalls := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.jvmAndNative(cp, "synth.diff.Calls", "calls", target.value / "ap0" / "calls", streams.value.log, f => Seq("--out", f.getAbsolutePath))
    },
    Ap0.memoryRun := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "memory"
      val r         = Ap0.runJvm(cp, out, streams.value.log, "synth.diff.Memory", "memory", Nil, Seq("-XX:+UseSerialGC", "-Xmx1g"))
      IO.write(out / "memory.txt", (r.stdout ++ r.stderr.map("# " + _)).mkString("", "\n", "\n"))
      if (r.exitCode != 0) sys.error("memory run failed")
    },
    // 9.7, L5: concurrent first access from 32 threads over the 1,112 classes of the synthetic module.
    Ap0.concurrencyCheck := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.jvmAndNative(cp, "ap0.dump.Concurrency", "concurrency", target.value / "ap0" / "concurrency", streams.value.log)
      ()
    }
  )

  /** ap0ExtApp: the extension checks on the JVM and in a native image, on the JVM only, and the benchmark. */
  lazy val extApp: Seq[Setting[?]] = Seq(
    Ap0.extChecks := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.jvmAndNative(cp, "ext.app.Checks", "ext-checks", target.value / "ap0" / "ext", streams.value.log)
      ()
    },
    // The same checks on the JVM only; the argument file it writes (ext-checks-jvm-only.args) holds the run-time
    // classpath that scripts/verify-private-incremental.ps1 reuses to run a stale pair.
    Ap0.extChecksJvm := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "ext"
      val r         = Ap0.runJvm(cp, out, streams.value.log, "ext.app.Checks", "ext-checks-jvm-only")
      IO.write(out / "ext-checks-jvm-only.txt", r.stdout.mkString("", "\n", "\n"))
      if (r.exitCode != 0) sys.error("extension checks failed on the JVM")
    },
    Ap0.benchRun := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "bench"
      val log       = streams.value.log
      val quick     = sys.env.get("SCALA_EE_BENCH_QUICK").contains("true")
      val args      = if (quick) Seq("--quick") else Nil
      val graal     = Ap0.runJvm(cp, out, log, "ext.app.Bench", "bench-hotspot-graal", args)
      val c2        = Ap0.runJvm(cp, out, log, "ext.app.Bench", "bench-hotspot-c2", args, Seq("-XX:-UseJVMCICompiler"))
      val native    = Ap0.runNative(Ap0.buildNative(cp, out, log, "ext.app.Bench", "bench"), out, log, "bench-native", args)
      IO.write(out / "bench.txt", Seq(graal, c2, native).flatMap(r => r.stdout ++ r.stderr.map("# " + _) :+ "").mkString("", "\n", "\n"))
      if (Seq(graal, c2, native).exists(_.exitCode != 0)) sys.error("bench failed")
    }
  )

  /** ap0AnnChecks: the effective annotations on the JVM and in a native image, and the effective views (JVM). */
  lazy val annotationChecks: Seq[Setting[?]] = Seq(
    Ap0.annotationChecks := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.jvmAndNative(cp, "ann.checks.AnnotationChecks", "annotation-checks", target.value / "ap0" / "annotations", streams.value.log)
      ()
    },
    Ap0.annotationViews := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "annotations"
      val r         = Ap0.runJvm(cp, out, streams.value.log, "ann.checks.AnnotationChecks", "annotation-views", Seq("--views"))
      IO.write(out / "annotation-views.txt", r.stdout.mkString("", "\n", "\n"))
      if (r.exitCode != 0) sys.error("annotation views failed")
    }
  )

  /** ap0Phase1Checks: the phase-1 checks on the JVM and in a native image and on the JVM only, concurrent first access,
    * and the allocation per call.
    */
  lazy val phase1Checks: Seq[Setting[?]] = Seq(
    Ap0.phase1Checks := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.jvmAndNative(cp, "p1.checks.Phase1Checks", "phase1-checks", target.value / "ap0" / "phase1", streams.value.log)
      ()
    },
    Ap0.phase1ChecksJvm := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "phase1"
      val r         = Ap0.runJvm(cp, out, streams.value.log, "p1.checks.Phase1Checks", "phase1-checks-jvm-only")
      IO.write(out / "phase1-checks-jvm-only.txt", (r.stdout ++ r.stderr.map("# " + _)).mkString("", "\n", "\n"))
      if (r.exitCode != 0) sys.error("phase-1 checks failed on the JVM; see " + (out / "phase1-checks-jvm-only.txt"))
    },
    Ap0.concurrencyCheck := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.jvmAndNative(cp, "ap0.dump.Concurrency", "concurrency", target.value / "ap0" / "phase1", streams.value.log)
      ()
    },
    // Milestone 9: allocation per call through the descriptor layer, deterministic (bytes, not time), JVM only.
    Ap0.allocationCheck := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "phase1"
      // GraalVM's default JIT (Graal) and C2: docs/phase1/spi-finalisation.md 7.1 saw C2 keep a varargs wrapper that
      // Graal removed, so both must pass.
      val graal     = Ap0.runJvm(cp, out, streams.value.log, "p1.checks.Allocation", "allocation-graal")
      val c2        = Ap0.runJvm(cp, out, streams.value.log, "p1.checks.Allocation", "allocation-c2", Nil, Seq("-XX:+UnlockExperimentalVMOptions", "-XX:-UseJVMCICompiler"))
      IO.write(out / "allocation.txt", Seq(("JIT: Graal (default)", graal), ("JIT: C2 (-XX:-UseJVMCICompiler)", c2)).flatMap((l, r) => (l +: r.stdout) ++ r.stderr.map("# " + _) :+ "").mkString("", "\n", "\n"))
      if (graal.exitCode != 0 || c2.exitCode != 0) sys.error("allocation check failed; see " + (out / "allocation.txt"))
    }
  )

  /** ap0LargeClass and ap0LargeModule (size limits of 10.7): `largeCheck` builds the module and runs its main on the JVM. */
  def largeCheck(main: String, label: String): Setting[?] =
    Ap0.largeCheck := {
      val _         = (Reflect / compile).value
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      Ap0.largeRun(cp, main, label, target.value / "ap0" / "large", streams.value.log)
    }

  /** The root's `noModuleLookup` (phase 3, milestone 6; 19, R12): runtime and api without any metadata module: an empty
    * registry, and a lookup that fails with a message naming the plugin, on the JVM and in a native image.
    */
  lazy val noModuleLookup: Seq[Setting[?]] = Seq(
    Ap0.noModuleLookup := {
      val conv = fileConverter.value
      val cp = ((LocalProject("ap0RegistryDump") / Runtime / fullClasspath).value ++ (LocalProject("scalaEeReflectionRuntime") / Runtime / fullClasspath).value)
        .map(e => conv.toPath(e.data).toFile)
        .distinct
      Ap0.noModule(cp, "ap0.dump.NoModule", "says that no module was found: true; names the plugin: true", target.value / "ap0" / "no-module-lookup", streams.value.log)
    }
  )

  /** The root's `forbiddenApiCheck` (ADR-007 / section 13.5): static scan of the class files of api, runtime and the
    * generated metadata (project/ForbiddenApiScan.scala).
    */
  lazy val forbiddenApi: Seq[Setting[?]] = Seq(
    Ap0.forbiddenApiCheck := {
      val log = streams.value.log
      val _   = (LocalProject("scalaEeReflectionApi") / Compile / compile).value
      val _   = (LocalProject("scalaEeReflectionRuntime") / Compile / compile).value
      val _   = (LocalProject("ap0Domain") / Reflect / compile).value
      val _   = (LocalProject("ap0App") / Reflect / compile).value
      val _   = (LocalProject("ap0AnnBase") / Reflect / compile).value
      val _   = (LocalProject("ap0AnnApp") / Reflect / compile).value
      val _   = (LocalProject("ap0Ext") / Reflect / compile).value
      val _   = (LocalProject("ap0Phase1") / Reflect / compile).value
      val _   = (LocalProject("ap0Phase2") / Reflect / compile).value
      val _   = (LocalProject("ap0Phase2Java") / Reflect / compile).value
      val _   = (LocalProject("ap0Phase5Lib") / Reflect / compile).value
      val _   = (LocalProject("ap0Phase5") / Reflect / compile).value
      val _   = (LocalProject("ap0Phase5App") / Reflect / compile).value
      val _   = (LocalProject("ap0Phase4") / Reflect / compile).value
      ForbiddenApiScan.run(
        Seq(
          ForbiddenApiScan.Target("scala-ee-reflection-api", (LocalProject("scalaEeReflectionApi") / Compile / classDirectory).value, generated = false),
          ForbiddenApiScan.Target("scala-ee-reflection-runtime", (LocalProject("scalaEeReflectionRuntime") / Compile / classDirectory).value, generated = false),
          ForbiddenApiScan.Target("ap0-domain (generated)", (LocalProject("ap0Domain") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-app (generated)", (LocalProject("ap0App") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-ann-base (generated)", (LocalProject("ap0AnnBase") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-ann-app (generated)", (LocalProject("ap0AnnApp") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-ext (generated)", (LocalProject("ap0Ext") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-phase1 (generated)", (LocalProject("ap0Phase1") / Reflect / classDirectory).value, generated = true),
          // P7 (docs/phase2/report.md, D15): the phase-2 fixtures.
          ForbiddenApiScan.Target("ap0-phase2 (generated)", (LocalProject("ap0Phase2") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-phase2-java (generated)", (LocalProject("ap0Phase2Java") / Reflect / classDirectory).value, generated = true),
          // Phase 5 and generated proxies: the proxy classes (Proxies.scala), held to the rules of generated code like the
          // rest; no java.lang.reflect anywhere (milestone 4).
          ForbiddenApiScan.Target("ap0-phase5-lib (generated)", (LocalProject("ap0Phase5Lib") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-phase5 (generated)", (LocalProject("ap0Phase5") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-phase4 (generated)", (LocalProject("ap0Phase4") / Reflect / classDirectory).value, generated = true),
          ForbiddenApiScan.Target("ap0-phase5-app (generated)", (LocalProject("ap0Phase5App") / Reflect / classDirectory).value, generated = true),
          // ADR-027: the macro output of `PrivateAccess.derived` (anonymous classes in the companions) follows 13.1; the
          // companion itself, where `derives` compiles to a lazy given, is the author's code and not scanned.
          ForbiddenApiScan.Target("ap0-ext (PrivateAccess expansions)", (LocalProject("ap0Ext") / Compile / classDirectory).value, generated = true, include = """.*\$\$anon\$\d+""")
        ),
        target.value / "ap0" / "forbidden-api-scan.txt",
        log
      )
    }
  )
}
