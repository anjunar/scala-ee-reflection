// An external sample build (architecture document 19, phase 3): it consumes the published plugin, and enabling the plugin
// on the project is its only configuration. The plugin adds scala-ee-reflection-api (compile), -runtime (run time) and
// resolves the generator and the TASTy Inspector of this project's Scala version.
scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")

lazy val hello = project.in(file(".")).enablePlugins(ScalaEeReflectionPlugin)
