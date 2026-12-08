// F-AS21 (1.0.2): a module with a Scala 3 `@main` method compiles with the plugin. The class the compiler writes for
// the method (flagged `Invisible`, which source cannot name) gets no descriptor; the file's wrapper object, which
// declares the method, and the module's classes do.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val app = project
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(run / fork := true)
