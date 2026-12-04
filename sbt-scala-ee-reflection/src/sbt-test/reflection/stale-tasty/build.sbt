// Scenario 9 of 14.3 (R20) as the owner decided on Q-17 (2026-12-02): after a change to an annotation class's
// constructor, incremental compilation leaves the TASTy of a class that uses the annotation stale; the generator cannot
// read it, reports it as an R111 error with the repair, still describes the rest (R4), and a plain `compile` fails.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val app = project.enablePlugins(ScalaEeReflectionPlugin)

def diagnosticsOf(dir: File, moduleId: String): Seq[String] = {
  val f = dir / (moduleId + ".txt")
  if (f.exists) sbt.io.IO.readLines(f) else Nil
}

// After the failed compile: the R111 error names User.tasty and the repair; Entity is described, User is not.
TaskKey[Unit]("checkStale") := {
  val diagnostics = diagnosticsOf((app / Reflect / reflectionDiagnosticsOutput).value, (app / Reflect / reflectionModuleId).value)
  val sources     = (app / Reflect / reflectionSourceOutput).value
  val r111 = diagnostics.filter(d => d.startsWith("error R111") && d.contains("User.tasty") && d.contains("a clean build of the module repairs it"))
  if (r111.isEmpty) sys.error("no R111 error for User.tasty with the repair; diagnostics:\n" + diagnostics.mkString("\n"))
  if (!(sources / "app" / "Entity$$Reflection.scala").exists) sys.error("Entity is not described: the rest must be (R4)")
  if ((sources / "app" / "User$$Reflection.scala").exists) sys.error("the stale User is described")
}

// After the repair: no R111, both classes described.
TaskKey[Unit]("checkRepaired") := {
  val diagnostics = diagnosticsOf((app / Reflect / reflectionDiagnosticsOutput).value, (app / Reflect / reflectionModuleId).value)
  val sources     = (app / Reflect / reflectionSourceOutput).value
  if (diagnostics.exists(_.contains("R111"))) sys.error("R111 after the clean build:\n" + diagnostics.mkString("\n"))
  Seq("Entity", "User").foreach { c =>
    if (!(sources / "app" / (c + "$$Reflection.scala")).exists) sys.error(c + " is not described after the clean build")
  }
}
