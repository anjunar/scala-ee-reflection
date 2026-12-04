import sbt.*
import sbt.Keys.*

/** Phase 4 (docs/phase4/report.md): type-system depth. The tasks of ap0Phase4Checks: phase4Checks (JVM), phase4Native
  * (JVM and a native image, lines compared).
  */
object Phase4 {

  @transient val phase4Checks = taskKey[Unit]("Phase 4: TypeToken against the generator, type information and conformance through the registry")
  @transient val phase4Native = taskKey[Unit]("Phase 4: the checks of phase4Checks on the JVM and in a native image, result lines compared")

  /** ap0Phase4Checks: TypeToken against the generator (milestone 3), on the JVM, and on the JVM and in a native image. */
  lazy val checksSettings: Seq[Setting[?]] = Seq(
    phase4Checks := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val out       = target.value / "ap0" / "phase4"
      val log       = streams.value.log
      val jvm       = Ap0.runJvm(cp, out, log, "p4.checks.Phase4Checks", "phase4-checks-jvm")
      val file      = out / "phase4-checks-jvm.txt"
      IO.write(file, (jvm.stdout ++ jvm.stderr.map("# " + _)).mkString("", "\n", "\n") + s"# exit code ${jvm.exitCode}\n")
      if (jvm.exitCode != 0 || !jvm.stdout.lastOption.contains("result: PASS")) sys.error(s"phase-4 checks failed; see $file")
      log.success(s"phase-4 checks: ${jvm.stdout.size} lines, result: PASS")
    },
    phase4Native := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val files     = Ap0.jvmAndNative(cp, "p4.checks.Phase4Checks", "phase4-native", target.value / "ap0" / "phase4", streams.value.log)
      if (!IO.readLines(files.head).contains("result: PASS")) sys.error(s"phase-4 checks failed; see ${files.head}")
    }
  )
}
