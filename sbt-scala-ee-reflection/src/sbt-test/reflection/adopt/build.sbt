// Phase 3, milestone 4 (9.1, 9.6, 12.2): adopted dependency classes. lib has no plugin; app adopts lib.money.* and
// describes those classes in its own metadata module; a class whose own module has a manifest is not adopted (the owning
// module wins at build time, R123). Two modules that adopt the same version of a class describe it with the same
// structural fingerprint; at run time the first of them in id order describes it (9.6, phase 3 follow-up).
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val lib   = project
lazy val owner = project.enablePlugins(ScalaEeReflectionPlugin)

lazy val app = project
  .dependsOn(lib, owner)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(reflectionAdopt := Seq("lib.money.*", "owner.*"), run / fork := true)

lazy val app2 = project
  .dependsOn(lib)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(reflectionAdopt := Seq("lib.money.Money"))

lazy val both = project
  .dependsOn(app, app2)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(run / fork := true)

InputKey[Unit]("expectDiagnostics") := {
  val code = complete.DefaultParsers.spaceDelimited("<code>").parsed.head
  val f    = (app / Reflect / reflectionDiagnosticsOutput).value / ((app / Reflect / reflectionModuleId).value + ".txt")
  val text = sbt.io.IO.read(f)
  if !text.contains(code) then sys.error(s"no $code in app's diagnostics: $text")
}
