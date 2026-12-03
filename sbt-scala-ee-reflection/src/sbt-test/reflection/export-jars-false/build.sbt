// Phase 3, milestone 5 (A-18): exportJars := false. Downstream projects, Runtime and Test then see class directories,
// not JARs; the generated classes and the service file must be on them as well.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"
ThisBuild / exportJars   := false

lazy val lib = project.enablePlugins(ScalaEeReflectionPlugin)

lazy val app = project.dependsOn(lib).enablePlugins(ScalaEeReflectionPlugin)

// The run-time classpath holds lib's two class directories (its own and the generated one) and no JAR of lib or app;
// the main runs in a forked JVM on exactly that classpath (sbt 2's `run` would build JARs of its own).
TaskKey[Unit]("checkDirectoryClasspath") := {
  val conv    = fileConverter.value
  val cp      = (app / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
  val ownJars = cp.filter(f => f.getName.startsWith("lib_3") || f.getName.startsWith("app_3"))
  if ownJars.nonEmpty then sys.error("exportJars := false, but the classpath has JARs: " + ownJars.mkString(", "))
  val generated = cp.filter(_.getPath.replace(java.io.File.separatorChar, '/').endsWith("lib/reflect-classes"))
  if generated.isEmpty then sys.error("lib's generated classes are not on app's run-time classpath: " + cp.mkString(", "))
  val code = Fork.java(ForkOptions(), Seq("-cp", cp.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator), "app.Main"))
  if code != 0 then sys.error("app.Main exited with " + code)
}
