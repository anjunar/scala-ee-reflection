// Phase 3, milestone 5 (A-18): publishing. lib is published with publishLocal (the local Ivy repository, under the
// organisation scalaee.scripted, which nothing else uses) and with publish to a Maven repository in a local directory;
// app resolves the published module from that directory, finds it at run time through its service file, and its
// generator reads the published build manifest. Never a remote repository.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "scalaee.scripted"
ThisBuild / version      := "0.1.0"

lazy val repository = settingKey[File]("A Maven repository in a local directory")
ThisBuild / repository := (ThisBuild / baseDirectory).value / "repository"

lazy val lib = project
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(publishTo := Some(Resolver.file("local-directory", repository.value)))

lazy val app = project
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    resolvers += ("local-directory" at repository.value.toURI.toString),
    libraryDependencies += "scalaee.scripted" %% "lib" % "0.1.0",
    run / fork := true
  )

// The published JAR holds the generated classes, the service file and the build manifest; the POM depends on the
// api (compile) and the runtime (runtime), not on the generator or the inspector of the hidden tool configuration.
TaskKey[Unit]("checkPublished") := {
  val dir  = repository.value / "scalaee" / "scripted" / "lib_3" / "0.1.0"
  val jar  = dir / "lib_3-0.1.0.jar"
  val pom  = sbt.io.IO.read(dir / "lib_3-0.1.0.pom")
  val zip  = new java.util.zip.ZipFile(jar)
  val names = try { import scala.jdk.CollectionConverters.*; zip.entries.asScala.map(_.getName).toSet } finally zip.close()
  val expected = Seq(
    "lib/Circle$$Reflection.class",
    "com/anjunar/scalaee/reflection/generated/scalaee_scripted_lib/Module.class",
    "META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule",
    "META-INF/com/anjunar/scalaee/reflection/scalaee_scripted_lib.manifest"
  )
  val missing = expected.filterNot(names)
  if missing.nonEmpty then sys.error("missing in the published JAR: " + missing.mkString(", "))
  if !pom.contains("<artifactId>scala-ee-reflection-api_3</artifactId>") then sys.error("the POM does not depend on the api:\n" + pom)
  if !pom.contains("<artifactId>scala-ee-reflection-runtime_3</artifactId>") then sys.error("the POM does not depend on the runtime:\n" + pom)
  if pom.contains("scala-ee-reflection-compiler") || pom.contains("tasty-inspector") then sys.error("the POM names the generator:\n" + pom)
  val local = file(sys.props("user.home")) / ".ivy2" / "local" / "scalaee.scripted" / "lib_3" / "0.1.0" / "jars" / "lib_3.jar"
  if !local.exists then sys.error("publishLocal did not write " + local)
}
