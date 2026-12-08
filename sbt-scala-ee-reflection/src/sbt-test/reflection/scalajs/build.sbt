// Scala.js (docs/platforms/scalajs-core.md, milestone 2): two Scala.js modules with the plugin, the second depending on
// the first, and nothing configured but enablePlugins next to the Scala.js plugin. The plugin resolves api and runtime
// for Scala.js (_sjs1_3), runs the generator on the JVM over the TASTy of the Scala.js compilation, compiles the metadata
// to Scala.js IR and generates the module list of the linked program; fastLinkJS and fullLinkJS link it, Node.js runs it.
ThisBuild / scalaVersion := sys.props.getOrElse("scala.version", "3.9.0")
ThisBuild / organization := "com.example"

lazy val lib = project.enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)

lazy val app = project
  .dependsOn(lib)
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(scalaJSUseMainModuleInitializer := true)

// The checks are tasks of the root only (a bare setting here would be one of every project).
lazy val checkClasspath = taskKey[Unit]("The framework for Scala.js on the classpath the linker reads")
lazy val checkJar       = taskKey[Unit]("The JAR of lib: Scala.js IR of the metadata and the manifest; no module list, no proxies")
lazy val checkLinked    = taskKey[Unit]("The fastLinkJS and fullLinkJS outputs of app run on Node.js")

lazy val root = project.in(file(".")).aggregate(lib, app).settings(checks)

def entriesOf(jar: java.io.File): Vector[String] = {
  val zip = new java.util.zip.ZipFile(jar)
  try { import scala.jdk.CollectionConverters.*; zip.entries.asScala.map(_.getName).toVector } finally zip.close()
}

def checks = Seq(
  // The framework comes for Scala.js, api and runtime both on the classpath the linker reads (Compile / fullClasspath);
  // no JVM artifact of the framework is on it.
  checkClasspath := {
    val c         = fileConverter.value
    val names     = (app / Compile / fullClasspath).value.map(e => c.toPath(e.data).getFileName.toString)
    val framework = names.filter(_.startsWith("scala-ee-reflection-"))
    val expected  = Seq("scala-ee-reflection-api_sjs1_3", "scala-ee-reflection-runtime_sjs1_3")
    val missing   = expected.filterNot(e => framework.exists(_.startsWith(e)))
    if missing.nonEmpty || framework.size != expected.size then
      sys.error("framework on app / Compile / fullClasspath: " + framework.mkString(", ") + "; expected " + expected.mkString(", "))
  },
  // The JAR of lib holds the generated metadata as Scala.js IR next to the classes (the Scala.js compiler writes class
  // files as well), and the build manifest; no module list (only a linked program has one, 9.3), no proxy classes (the
  // module requests no proxy shape) and no native-image metadata (generated proxies need none).
  checkJar := {
    val jar     = fileConverter.value.toPath((lib / Compile / packageBin).value).toFile
    val entries = entriesOf(jar)
    val expected = Seq(
      "lib/Shape.sjsir",
      "lib/Circle.sjsir",
      "lib/Circle$$Reflection.sjsir",
      "lib/Shape$$Reflection.sjsir",
      "com/anjunar/scalaee/reflection/generated/com_example_lib/Module.sjsir",
      "META-INF/com/anjunar/scalaee/reflection/com_example_lib.manifest"
    )
    val missing = expected.filterNot(entries.contains)
    val forbidden = entries.filter(e =>
      e.startsWith("com/anjunar/scalaee/reflection/generated/Modules") || e.contains("/Proxies.") || e.startsWith("META-INF/native-image/"))
    if missing.nonEmpty then sys.error("missing in " + jar + ": " + missing.mkString(", ") + "; entries: " + entries.mkString(", "))
    if forbidden.nonEmpty then sys.error("not expected in " + jar + ": " + forbidden.mkString(", "))
  },
  // Both linker outputs run on Node.js and print the registry the build generated.
  checkLinked := {
    val fast = (app / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value / "main.js"
    val full = (app / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value / "main.js"
    val expected = Seq(
      "modules: com_example_app, com_example_lib",
      "classes: app.Main, lib.Circle, lib.Shape",
      "area: 12, scaled radius: 4",
      "lookup: lib.Circle, subtypesOf[Shape]: lib.Circle",
      "json: [12,4]",
      "then: 8"
    )
    Seq(fast, full).foreach { js =>
      val out   = new StringBuilder
      val log   = scala.sys.process.ProcessLogger(l => out ++= l ++= "\n", l => out ++= "stderr: " ++= l ++= "\n")
      val code  = scala.sys.process.Process(Seq("node", js.getAbsolutePath)).!(log)
      val lines = out.toString.linesIterator.toVector
      if code != 0 || lines != expected then
        sys.error(s"$js: exit $code, printed:\n" + lines.mkString("\n") + "\nexpected:\n" + expected.mkString("\n"))
    }
  }
)
