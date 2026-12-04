// The one line that adds Scala EE Reflection to a build. The version comes from the system property plugin.version
// when a script or a scripted test sets it (scripts/verify-sample.ps1), else it is the current snapshot
// (the release commit sets the release, docs/guide/release.md).
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % sys.props.getOrElse("plugin.version", "1.0.0-SNAPSHOT"))
