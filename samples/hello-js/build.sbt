// An external Scala.js sample build (docs/platforms/scalajs-core.md, milestone 2): it consumes the published plugin, and
// enabling it next to the Scala.js plugin is its only Reflection configuration. On Scala.js the plugin adds
// scala-ee-reflection-api_sjs1_3 and -runtime_sjs1_3 (both on the compile classpath, which the linker reads), runs the
// generator on the JVM over this project's TASTy, compiles the metadata to Scala.js IR and generates the module list of
// the linked program. `fastLinkJS` and `fullLinkJS` link it; `run` runs it on Node.js.
scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")

lazy val hello = project
  .in(file("."))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(scalaJSUseMainModuleInitializer := true)
