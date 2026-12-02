// Two modules with the plugin, the second depending on the first: generation, the second pass, packaging and discovery
// through ServiceLoader at run time, with nothing configured but enablePlugins.
ThisBuild / scalaVersion := "3.9.0"
ThisBuild / organization := "com.example"

lazy val lib = project.enablePlugins(ScalaEeReflectionPlugin)

lazy val app = project
  .dependsOn(lib)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(run / fork := true)

// The JAR of lib holds the generated classes, the service file and the build manifest next to the classes.
TaskKey[Unit]("checkJar") := {
  val jar     = (lib / Compile / packageBin).value
  val entries = sbt.io.IO.withTemporaryDirectory { dir =>
    val zip = new java.util.zip.ZipFile(fileConverter.value.toPath(jar).toFile)
    try { import scala.jdk.CollectionConverters.*; zip.entries.asScala.map(_.getName).toVector } finally zip.close()
  }
  val expected = Seq(
    "lib/Shape.class",
    "lib/Circle.class",
    "lib/Circle$$Reflection.class",
    "lib/Shape$$Reflection.class",
    "com/anjunar/scalaee/reflection/generated/com_example_lib/Module.class",
    "META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule"
  )
  val missing = expected.filterNot(entries.contains)
  if missing.nonEmpty then sys.error("missing in " + jar + ": " + missing.mkString(", ") + "; entries: " + entries.mkString(", "))
}
