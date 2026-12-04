// Phase 3, milestone 6 (9.1, 12.2): reflectionScope := Annotated describes the classes that carry @reflect or an
// annotation marked @reflect (a downstream framework's @Entity), written on them or inherited, and the classes of the
// module their signatures reach; @unreflected keeps a class out; reflectionInclude and reflectionExclude filter by name;
// reflectionReport lists what was described and what was left out, with sizes. CDI RR-5 (phase 6b): chains of
// meta-annotations, @reflect inherited, annotation classes with meta-annotations, and the traits of requested proxy
// shapes (framework/Cdi.scala, app/Cdi.scala).
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

// A downstream framework: it marks its annotation once. It needs only the api, not the plugin.
lazy val framework = project
  .settings(libraryDependencies += "com.anjunar" %% "scala-ee-reflection-api" % sys.props("plugin.version"))

lazy val app = project
  .dependsOn(framework)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(reflectionScope := ReflectionScope.Annotated, run / fork := true)

InputKey[Unit]("expectReport") := {
  val expected = complete.DefaultParsers.spaceDelimited("<text>").parsed.mkString(" ")
  val text     = sbt.io.IO.read((app / reflectionReport).value)
  if !text.contains(expected) then sys.error(s"the report does not contain '$expected':\n" + text.linesIterator.take(40).mkString("\n"))
}

// The decoded model in the report registers a proxy shape of exactly these interfaces (SymbolIds, in key order).
InputKey[Unit]("expectProxyShape") := {
  val wanted = complete.DefaultParsers.spaceDelimited("<ids>").parsed.mkString("[", ", ", "]")
  val shapes = sbt.io.IO.read((app / reflectionReport).value).linesIterator.map(_.trim).filter(_.startsWith("proxyShape ")).toVector
  if !shapes.exists(_.endsWith(" " + wanted)) then sys.error(s"no proxy shape $wanted among:\n" + shapes.mkString("\n"))
}
