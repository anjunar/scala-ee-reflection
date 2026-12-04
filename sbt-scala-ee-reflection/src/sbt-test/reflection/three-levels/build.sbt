// Phase 3, milestone 4 (19, phase 3; 9.6, 8.7, 7.4): a three-level multi-module build, each module with the plugin; c's
// classes extend b's, which extend a's. The checks main in c runs over the registry of all three: discovery, subtypes
// across modules, inherited members with types as seen from the subclass, effective annotations from two modules up,
// invocation through each module's generated code. Then an annotation in a changes, and c follows on an incremental
// build.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val a = project.enablePlugins(ScalaEeReflectionPlugin)
lazy val b = project.dependsOn(a).enablePlugins(ScalaEeReflectionPlugin)
lazy val c = project.dependsOn(b).enablePlugins(ScalaEeReflectionPlugin).settings(run / fork := true)
