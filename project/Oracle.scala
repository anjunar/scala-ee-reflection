import java.nio.charset.StandardCharsets.UTF_8

import scala.sys.process.*

import sbt.*
import sbt.Keys.*
import sbt.util.Logger

import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.{fastLinkJS, scalaJSLinkerOutputDirectory}

/** Phase 4, milestones 1 and 2 (architecture document 6.8, ADR-009): the conformance oracle. The program ap0Oracle
  * compares the conformance algebra with the compiler's subtype check over a corpus the oracle macro computed at compile
  * time. It runs on the JVM and, linked with fastLinkJS, on Node.js; both must print the same lines, and the last line
  * must be `result: PASS`. Output and summary in `target/.../ap0/oracle/`.
  */
object Oracle {

  @transient val oracleCheck = taskKey[Unit]("Runs the conformance oracle on the JVM and on Node.js and compares the lines")

  private def run(label: String, command: Seq[String], out: File, log: Logger): Seq[String] = {
    val stdout = new StringBuilder
    val stderr = new StringBuilder
    val t0     = System.nanoTime()
    val code   = Process(command).!(ProcessLogger(l => stdout ++= l ++= "\n", l => stderr ++= l ++= "\n"))
    val ms     = (System.nanoTime() - t0) / 1000000
    IO.write(out / s"$label.txt", stdout.toString, UTF_8)
    IO.write(out / s"$label-stderr.txt", stderr.toString, UTF_8)
    log.info(s"[oracle] $label: exit $code, ${stdout.count(_ == '\n')} lines, $ms ms")
    if (code != 0) sys.error(s"oracle: $label exited with $code; see ${out / s"$label-stderr.txt"}")
    stdout.toString.linesIterator.toVector
  }

  def run(jvmClasspath: Seq[File], mainClass: String, jsMain: File, out: File, log: Logger): Unit = {
    IO.createDirectory(out)
    val javaExe = file(sys.props("java.home")) / "bin" / "java"
    val argFile = out / "jvm.args"
    IO.write(argFile, Seq("-cp", jvmClasspath.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator), mainClass).map(a => "\"" + a.replace("\\", "\\\\") + "\"").mkString("\n"))
    val jvm = run("jvm", Seq(javaExe.getAbsolutePath, "@" + argFile.getAbsolutePath), out, log)
    val js  = run("js", Seq("node", jsMain.getAbsolutePath), out, log)
    val differences = (0 until math.max(jvm.size, js.size)).collect {
      case i if jvm.lift(i) != js.lift(i) => s"line ${i + 1}: jvm ${jvm.lift(i).getOrElse("<none>")} | js ${js.lift(i).getOrElse("<none>")}"
    }
    val passed = jvm.lastOption.contains("result: PASS")
    val summary = Seq(
      s"Conformance oracle (phase 4, milestones 1 and 2): ${jsMain.getName} (fastLinkJS) on Node.js against the JVM",
      s"lines: jvm ${jvm.size}, js ${js.size}",
      s"jvm: ${jvm.lastOption.getOrElse("")}",
      if (differences.isEmpty) "platforms: the lines of the JVM and Node.js are identical" else s"platforms: ${differences.size} differing lines",
      if (differences.isEmpty && passed) "result: PASS" else "result: FAIL"
    ) ++ differences
    IO.write(out / "summary.txt", summary.mkString("", "\n", "\n"), UTF_8)
    summary.foreach(l => log.info("[oracle] " + l))
    if (differences.nonEmpty) sys.error("oracle: the JVM and Node.js print different lines; see " + (out / "summary.txt"))
    if (!passed) sys.error("oracle: the algebra disagrees with the compiler; see " + (out / "jvm.txt"))
  }

  /** The root's `oracleCheck` (phase 4, milestones 1 and 2): the conformance oracle on the JVM and on Node.js, lines
    * compared.
    */
  lazy val settings: Seq[Setting[?]] = Seq(
    oracleCheck := {
      val conv  = fileConverter.value
      val jvmCp = (LocalProject("ap0Oracle") / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _     = (LocalProject("ap0OracleJS") / Compile / fastLinkJS).value
      val jsDir = (LocalProject("ap0OracleJS") / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Oracle.run(jvmCp, "oracle.Main", jsDir / "main.js", target.value / "ap0" / "oracle", streams.value.log)
    }
  )
}
