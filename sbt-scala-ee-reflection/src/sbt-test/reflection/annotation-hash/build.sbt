// Phase 3, milestone 3 (Q-24, R23, 8.7): a module copies the annotations of a library trait it extends, which has no
// descriptor, and records a hash of them in its build manifest. An application whose classpath holds another version of
// the library (here: the module's JAR next to version 2, as after dependency eviction) gets warning R120 from its
// generator; with reflectionStrict the warning fails its build. The module itself, generated against version 1, does not.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val libV1 = project.in(file("lib-v1"))
lazy val libV2 = project.in(file("lib-v2"))

lazy val mid = project
  .dependsOn(libV1)
  .enablePlugins(ScalaEeReflectionPlugin)

lazy val app = project
  .dependsOn(libV2)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(Compile / unmanagedJars += Attributed.blank((mid / Compile / packageBin).value))

// The generator's diagnostics of a project contain (or, with "!", do not contain) a diagnostic code.
def diagnosticsOf(p: Project) = Def.task {
  val f = (p / Reflect / reflectionDiagnosticsOutput).value / ((p / Reflect / reflectionModuleId).value + ".txt")
  if f.exists then sbt.io.IO.read(f) else ""
}
InputKey[Unit]("expectDiagnostics") := {
  val args    = complete.DefaultParsers.spaceDelimited("<project> <code|!code>").parsed
  val midText = diagnosticsOf(mid).value
  val appText = diagnosticsOf(app).value
  val text    = if args.head == "mid" then midText else appText
  val code    = args(1)
  if code.startsWith("!") then { if text.contains(code.drop(1)) then sys.error(s"unexpected ${code.drop(1)} in ${args.head}: $text") }
  else if !text.contains(code) then sys.error(s"no $code in the diagnostics of ${args.head}: $text")
}
