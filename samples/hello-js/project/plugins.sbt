// The one line that adds Scala EE Reflection to a build, next to the Scala.js plugin. The version comes from the system
// property plugin.version when a script or a scripted test sets it (scripts/verify-sample-js.ps1), else it is the
// current snapshot (the release commit sets the release, docs/guide/release.md).
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % sys.props.getOrElse("plugin.version", "1.0.0-SNAPSHOT"))
addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0")
