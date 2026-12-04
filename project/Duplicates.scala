import sbt.*
import sbt.Keys.*

/** Phase 3 follow-up (architecture document 9.6): duplicate descriptors at run time, with modules the plugin generated
  * (the ap0Dup* projects of build.sbt). ap0-dup-app sees owner, a and b: the owner wins for Shared, a (first in id order,
  * equal fingerprints) for Common. ap0-dup-conflict sees a and c: different fingerprints for Common, a warning, or with
  * strict mode a RegistryConflictException. `ap0DupConflict/duplicateChecks` runs both on the JVM and in a native image
  * and compares the lines.
  */
object Duplicates {

  @transient val duplicateChecks = taskKey[Unit]("9.6: owning over adopted, equal and different fingerprints, strict mode; JVM and native image")

  /** ap0DupConflict's `duplicateChecks`. */
  lazy val settings: Seq[Setting[?]] = Seq(
    duplicateChecks := {
      val converter = fileConverter.value
      val log       = streams.value.log
      val out       = target.value / "ap0" / "duplicates"
      val strict    = "-Dcom.anjunar.scalaee.reflection.strict=true"
      IO.delete(out)
      def classpath(entries: Seq[Attributed[xsbti.HashedVirtualFileRef]]) = entries.map(e => converter.toPath(e.data).toFile)
      val appCp      = classpath((LocalProject("ap0DupApp") / Runtime / fullClasspath).value)
      val conflictCp = classpath((Runtime / fullClasspath).value)
      // 1. Owning over adopted, and adopted duplicates with equal fingerprints: JVM and native image, identical lines.
      val appFiles = Ap0.jvmAndNative(appCp, "dup.app.Main", "duplicates-app", out, log)
      val appLines = IO.readLines(appFiles(0))
      // 2. Different fingerprints, without and with strict mode.
      val build  = Ap0.buildNative(conflictCp, out, log, "dup.conflict.Main", "duplicates-conflict")
      val runs = Seq(
        Ap0.runJvm(conflictCp, out, log, "dup.conflict.Main", "conflict-jvm"),
        Ap0.runNative(build, out, log, "conflict-native"),
        Ap0.runJvm(conflictCp, out, log, "dup.conflict.Main", "conflict-jvm-strict", jvmOptions = Seq(strict)),
        Ap0.runNative(build, out, log, "conflict-native-strict", Seq(strict))
      )
      val (lenient, strictRuns) = (runs.take(2), runs.drop(2))
      val commonBy  = "dup.lib.Common described by com_anjunar_ap0_dup_a"
      val warning   = "warning RegistryConflict: dup/lib/Common# is adopted by modules 'com_anjunar_ap0_dup_a' (fingerprint "
      val checks = Seq(
        "app: the owner describes dup.lib.Shared" -> appLines.exists(l => l.startsWith("module com_anjunar_ap0_dup_owner: ") && l.contains("dup/lib/Shared#")),
        "app: a describes dup.lib.Common (first in id order, equal fingerprints)" -> appLines.exists(l => l.startsWith("module com_anjunar_ap0_dup_a: ") && l.contains("dup/lib/Common#") && !l.contains("dup/lib/Shared#")),
        "app: b describes neither" -> appLines.exists(l => l == "module com_anjunar_ap0_dup_b: dup/b/Uses#"),
        "app: no warning" -> !appLines.exists(_.contains("RegistryConflict")),
        "app: calls through the winning descriptors" -> (appLines.exists(_.contains("twice 42")) && appLines.exists(_.contains("greet hello ada"))),
        "conflict: exit code 0 everywhere" -> runs.forall(_.exitCode == 0),
        "conflict: without strict mode the registry starts and a describes dup.lib.Common, twice" -> lenient.forall(r => r.stdout.count(_.endsWith(commonBy)) == 2),
        "conflict: without strict mode one warning on standard error naming both modules" -> lenient.forall(r => r.stderr.count(_.contains(warning)) == 1 && r.stderr.exists(_.contains("'com_anjunar_ap0_dup_c' (fingerprint "))),
        "conflict: in strict mode a RegistryConflictException on both accesses, no warning" -> strictRuns.forall(r => r.stdout.count(l => l.contains("RegistryConflictException: dup/lib/Common# is adopted by modules") && l.contains("Strict mode")) == 2 && !r.stderr.exists(_.contains("RegistryConflict"))),
        "conflict: JVM and native image print the same lines" -> (lenient(0).stdout == lenient(1).stdout && strictRuns(0).stdout == strictRuns(1).stdout)
      )
      val report = Seq("Duplicates at run time (9.6), JVM and native image") ++
        checks.map { case (what, ok) => (if (ok) "PASS  " else "FAIL  ") + what } ++
        Seq("app (JVM):") ++ appLines.map("  " + _) ++
        runs.flatMap(r => Seq(r.label + ": exit " + r.exitCode) ++ r.stdout.map("  " + _) ++ r.stderr.filter(_.contains("RegistryConflict")).map("  stderr: " + _))
      IO.write(out / "duplicates.txt", report.mkString("", "\n", "\n"))
      report.foreach(l => log.info("[duplicates] " + l))
      if (checks.exists(!_._2)) sys.error("duplicate checks failed; see " + (out / "duplicates.txt"))
    }
  )
}
