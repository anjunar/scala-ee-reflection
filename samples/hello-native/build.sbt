// An external Scala Native sample build (docs/phase6/platforms.md, work item 1; Scala Native has no support promise
// before 1.0, N6): it consumes the published plugin, and enabling it next to the Scala Native plugin is its only
// Reflection configuration. On Scala Native the plugin adds scala-ee-reflection-api_native0.5_3 and -runtime_native0.5_3
// (both on the compile classpath, which the linker reads), runs the generator on the JVM over this project's TASTy,
// compiles the metadata to NIR and generates the module list of the linked program. `nativeLink` links it; `run` runs
// the executable.
scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")

lazy val hello = project
  .in(file("."))
  .enablePlugins(ScalaNativePlugin, ScalaEeReflectionPlugin)
