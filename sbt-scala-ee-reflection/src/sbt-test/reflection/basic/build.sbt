// Two modules with the plugin, the second depending on the first: generation, the second pass, packaging and discovery
// through ServiceLoader at run time, with nothing configured but enablePlugins.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val lib = project.enablePlugins(ScalaEeReflectionPlugin)

lazy val app = project
  .dependsOn(lib)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(run / fork := true)

// The JAR of lib holds the generated classes, the service file and the build manifest next to the classes; of the
// generated classes' TASTy only the module class's (Q-18), the application's own TASTy all.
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
    "com/anjunar/scalaee/reflection/generated/com_example_lib/Module.tasty",
    "lib/Shape.tasty",
    "lib/Circle.tasty",
    "META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule",
    "META-INF/com/anjunar/scalaee/reflection/com_example_lib.manifest"
  )
  val missing   = expected.filterNot(entries.contains)
  val forbidden = entries.filter(_.endsWith("$$Reflection.tasty"))
  if missing.nonEmpty then sys.error("missing in " + jar + ": " + missing.mkString(", ") + "; entries: " + entries.mkString(", "))
  if forbidden.nonEmpty then sys.error("generated TASTy in " + jar + " (Q-18): " + forbidden.mkString(", "))
  // The class directory keeps them (exportJars := false sees them there).
  val classDir = (lib / Reflect / classDirectory).value
  if !(classDir / "lib" / "Circle$$Reflection.tasty").exists then sys.error("Circle$$Reflection.tasty missing in " + classDir)
}

// RR-35 (1.1.0): with reflectionKeepGeneratedTasty the JAR keeps the generated classes' TASTy, which MiMa reads.
TaskKey[Unit]("checkJarKept") := {
  val jar     = (lib / Compile / packageBin).value
  val zip     = new java.util.zip.ZipFile(fileConverter.value.toPath(jar).toFile)
  val entries = try { import scala.jdk.CollectionConverters.*; zip.entries.asScala.map(_.getName).toVector } finally zip.close()
  val kept    = Seq("lib/Circle$$Reflection.tasty", "lib/Shape$$Reflection.tasty")
  val missing = kept.filterNot(entries.contains)
  if missing.nonEmpty then sys.error("reflectionKeepGeneratedTasty := true, but missing in " + jar + ": " + missing.mkString(", "))
}
