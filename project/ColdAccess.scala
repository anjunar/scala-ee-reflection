import java.io.File

import sbt.*
import sbt.Keys.*

/** 1.1.0, Scala EE Validation's RR-V8 (docs/v1-1/report.md): the cold first access to a class on the JVM.
  *
  * `ap0ColdAccess` holds the fixture (ap0/cold-access: constraint-like annotation classes and the two models of
  * Validation's cold measurement, `BBooking` read first and `Booking` next) and the probe `cold.Main`. Its tasks:
  *
  *  - `coldAccessClasspath` writes the probe's run-time class path, one entry per line, to
  *    `target/.../ap0/cold-access/classpath.txt`, for `scripts/ColdAccessRun.java`, which runs the measurement and the
  *    profiles in fresh JVMs and can compare class paths that differ in the api and runtime JARs (before and after);
  *  - `coldAccessMeasure` runs `scripts/ColdAccessRun.java measure` over that class path alone: fresh JVMs on the default
  *    JIT, on C2, and on C2 with JDK 25's AOT cache, `SCALA_EE_COLD_RUNS` rounds (default 21), medians.
  *
  * Not aggregated by root, not published.
  */
object ColdAccess {

  @transient val coldAccessClasspath = taskKey[File]("1.1.0 RR-V8: writes the cold-access probe's run-time class path to a file")
  @transient val coldAccessMeasure   = taskKey[Unit]("1.1.0 RR-V8: the cold first access to a class in fresh JVMs (default JIT, C2, C2 with the AOT cache)")

  lazy val settings: Seq[Setting[?]] = Seq(
    coldAccessClasspath := {
      val converter = fileConverter.value
      val cp        = (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
      val file      = target.value / "ap0" / "cold-access" / "classpath.txt"
      IO.writeLines(file, cp.map(_.getAbsolutePath))
      streams.value.log.info(s"[cold-access] class path of ${cp.size} entries written to $file")
      file
    },
    coldAccessMeasure := {
      val cpFile = coldAccessClasspath.value
      val out    = target.value / "ap0" / "cold-access" / "measure"
      val runs   = sys.env.getOrElse("SCALA_EE_COLD_RUNS", "21")
      val script = (ThisBuild / baseDirectory).value / "scripts" / "ColdAccessRun.java"
      val java   = new File(Ap0.javaHome, if (Ap0.isWindows) "bin/java.exe" else "bin/java")
      val command = Seq(java.getAbsolutePath, script.getAbsolutePath, "measure", "--out", out.getAbsolutePath, "--runs", runs, "--aot", "--variant", "this=" + cpFile.getAbsolutePath)
      IO.createDirectory(out)
      val (exit, wall) = Ap0.exec(command, out / "runner-stdout.txt", out / "runner-stderr.txt")
      Ap0.lines(out / "runner-stdout.txt").foreach(l => streams.value.log.info("[cold-access] " + l))
      Ap0.lines(out / "runner-stderr.txt").foreach(l => streams.value.log.warn("[cold-access] " + l))
      if (exit != 0) sys.error(s"cold-access measurement failed (exit $exit after $wall ms); see $out")
    }
  )
}
