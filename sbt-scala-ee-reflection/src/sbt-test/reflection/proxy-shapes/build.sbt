// Phase 6a (a phase-5 leftover, docs/phase6/proxies-index.md): reflectionProxyShapes through the plugin, a shape of
// traits of another module declared in the assembling module; with it a JDK interface described from its class file
// (reflectionAdopt, RR-15) and the source positions next to the manifest (RR-12).
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val lib = project.enablePlugins(ScalaEeReflectionPlugin)

lazy val app = project
  .dependsOn(lib)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    run / fork := true,
    reflectionProxyShapes := Seq(Seq("lib.Greeter", "lib.Clock"), Seq("java.io.Closeable")),
    reflectionAdopt := Seq("java.io.Closeable")
  )

// The JAR of app holds the generated proxy classes, the metadata of the adopted JDK interface in the module's package,
// and the source positions next to the build manifest.
TaskKey[Unit]("checkJar") := {
  val jar     = (app / Compile / packageBin).value
  val zip     = new java.util.zip.ZipFile(fileConverter.value.toPath(jar).toFile)
  val entries = try { import scala.jdk.CollectionConverters.*; zip.entries.asScala.map(_.getName).toVector } finally zip.close()
  val expected = Seq(
    "com/anjunar/scalaee/reflection/generated/com_example_app/Module.class",
    "com/anjunar/scalaee/reflection/generated/com_example_app/Proxy$0.class",
    "com/anjunar/scalaee/reflection/generated/com_example_app/Proxy$1.class",
    "com/anjunar/scalaee/reflection/generated/com_example_app/java_io_Closeable$$Reflection.class",
    "META-INF/com/anjunar/scalaee/reflection/com_example_app.manifest",
    "META-INF/com/anjunar/scalaee/reflection/com_example_app.positions"
  )
  val missing = expected.filterNot(entries.contains)
  if (missing.nonEmpty) sys.error("missing in " + jar + ": " + missing.mkString(", ") + "; entries: " + entries.mkString(", "))
  if (entries.exists(_.startsWith("java/"))) sys.error("a class in package java in " + jar)
}
