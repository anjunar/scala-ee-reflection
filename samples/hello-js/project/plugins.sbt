// The one line that adds Scala EE Reflection to a build, next to the Scala.js plugin. The version is the latest release
// (the release commit of each release sets it, docs/guide/release.md), or the system property plugin.version when one
// is set; the repository's scripts/verify-sample-js.ps1 writes the version of its own build into the copy it builds.
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % sys.props.getOrElse("plugin.version", "1.0.0"))
addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0")
