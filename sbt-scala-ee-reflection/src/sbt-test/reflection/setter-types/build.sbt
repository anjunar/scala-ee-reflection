// Servlet's RR-S1 (1.1.0): a setter that takes another type than its getter returns. 1.0 paired it with the getter, and
// the generated setter call did not compile. It is now a method of its own and the property is read-only; a setter
// that accepts the getter's type, or a supertype of it, still pairs. A trait with such a pair can be proxied.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val lib = project
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(reflectionProxyShapes := Seq(Seq("lib.Request")))

lazy val app = project
  .dependsOn(lib)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(run / fork := true)
