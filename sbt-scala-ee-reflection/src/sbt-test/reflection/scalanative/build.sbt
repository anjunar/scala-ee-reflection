// Scala Native (docs/phase6/platforms.md, work item 1; N6: published and linked, no support promise before 1.0): two
// Scala Native modules with the plugin, the second depending on the first, and nothing configured but enablePlugins next
// to the Scala Native plugin. The plugin resolves api and runtime for Scala Native (_native0.5_3), runs the generator on
// the JVM over the TASTy of the Scala Native compilation, compiles the metadata to NIR and generates the module list of
// the linked program; nativeLink links it and the executable runs. The counterpart of the test scalajs.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val lib = project.enablePlugins(ScalaNativePlugin, ScalaEeReflectionPlugin)

lazy val app = project
  .dependsOn(lib)
  .enablePlugins(ScalaNativePlugin, ScalaEeReflectionPlugin)

// The checks are tasks of the root only (a bare setting here would be one of every project).
lazy val checkClasspath = taskKey[Unit]("The framework for Scala Native on the classpath the linker reads")
lazy val checkJar       = taskKey[Unit]("The JAR of lib: NIR of the metadata and the manifest; no module list, no proxies")
lazy val checkLinked    = taskKey[Unit]("The nativeLink executable of app runs")

lazy val root = project.in(file(".")).aggregate(lib, app).settings(checks)

def entriesOf(jar: java.io.File): Vector[String] = {
  val zip = new java.util.zip.ZipFile(jar)
  try { import scala.jdk.CollectionConverters.*; zip.entries.asScala.map(_.getName).toVector } finally zip.close()
}

def checks = Seq(
  // The framework comes for Scala Native, api and runtime both on the classpath the linker reads (Compile /
  // fullClasspath); no JVM artifact of the framework is on it.
  checkClasspath := {
    val c         = fileConverter.value
    val names     = (app / Compile / fullClasspath).value.map(e => c.toPath(e.data).getFileName.toString)
    val framework = names.filter(_.startsWith("scala-ee-reflection-"))
    val expected  = Seq("scala-ee-reflection-api_native0.5_3", "scala-ee-reflection-runtime_native0.5_3")
    val missing   = expected.filterNot(e => framework.exists(_.startsWith(e)))
    if missing.nonEmpty || framework.size != expected.size then
      sys.error("framework on app / Compile / fullClasspath: " + framework.mkString(", ") + "; expected " + expected.mkString(", "))
  },
  // The JAR of lib holds the generated metadata as NIR next to the classes, and the build manifest; no module list (only
  // a linked program has one, 9.3), no proxy classes (the module requests no proxy shape) and no native-image metadata.
  checkJar := {
    val jar     = fileConverter.value.toPath((lib / Compile / packageBin).value).toFile
    val entries = entriesOf(jar)
    val expected = Seq(
      "lib/Shape.nir",
      "lib/Circle.nir",
      "lib/Circle$$Reflection.nir",
      "lib/Shape$$Reflection.nir",
      "com/anjunar/scalaee/reflection/generated/com_example_lib/Module.nir",
      "META-INF/com/anjunar/scalaee/reflection/com_example_lib.manifest"
    )
    val missing = expected.filterNot(entries.contains)
    val forbidden = entries.filter(e =>
      e.startsWith("com/anjunar/scalaee/reflection/generated/Modules") || e.contains("/Proxies.") || e.startsWith("META-INF/native-image/"))
    if missing.nonEmpty then sys.error("missing in " + jar + ": " + missing.mkString(", ") + "; entries: " + entries.mkString(", "))
    if forbidden.nonEmpty then sys.error("not expected in " + jar + ": " + forbidden.mkString(", "))
  },
  // The executable prints the registry the build generated.
  checkLinked := {
    val exe = fileConverter.value.toPath((app / Compile / nativeLink).value).toFile
    val expected = Seq(
      "modules: com_example_app, com_example_lib",
      "classes: app.Main, lib.Circle, lib.Shape",
      "area: 12, scaled radius: 4",
      "lookup: lib.Circle, subtypesOf[Shape]: lib.Circle"
    )
    val out   = new StringBuilder
    val log   = scala.sys.process.ProcessLogger(l => out ++= l ++= "\n", l => out ++= "stderr: " ++= l ++= "\n")
    val code  = scala.sys.process.Process(Seq(exe.getAbsolutePath)).!(log)
    val lines = out.toString.linesIterator.toVector
    if code != 0 || lines != expected then
      sys.error(s"$exe: exit $code, printed:\n" + lines.mkString("\n") + "\nexpected:\n" + expected.mkString("\n"))
  }
)
