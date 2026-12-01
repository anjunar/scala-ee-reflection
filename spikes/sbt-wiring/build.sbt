// sbt-wiring spike of anjunar-reflection (AP0, piece 2). See docs/ap0/sbt-wiring.md.

// Scala version of the processed modules (lib, app). Scenario 9 starts the server with SPIKE_SCALA=3.10.1.
val processedScala = sys.env.getOrElse("SPIKE_SCALA", "3.9.0")

ThisBuild / organization := "spike"
ThisBuild / version := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := "3.9.0"

/** The service interface. Stays on 3.9.0 (consumable by 3.9 and later). */
lazy val spi = project

/** The dummy generator. Always compiled with 3.9.0; run on the inspector of the processed module. */
lazy val generator = project
  .settings(
    scalaVersion := "3.9.0",
    libraryDependencies += ("org.scala-lang" % "scala3-tasty-inspector_3" % scalaVersion.value % Provided),
  )

/** What a user of the real plugin would write: enable it. The rest stands in for plugin defaults. */
lazy val reflected = Seq(
  scalaVersion := processedScala,
  // The real plugin resolves its generator artifact; here it is the sibling project's jar.
  reflectionGeneratorClasspath := Def.uncached(Seq((generator / Compile / packageBin).value)),
)

lazy val lib = project
  .enablePlugins(ReflectionPlugin)
  // spi stands in for reflection-api (Reflect) and reflection-runtime (Runtime).
  .dependsOn(spi % "reflect->compile;runtime->compile")
  .settings(reflected)
  .settings(libraryDependencies += "org.scalameta" %% "munit" % "1.3.6" % Test)

lazy val app = project
  .enablePlugins(ReflectionPlugin)
  .dependsOn(lib, spi % "compile->compile;reflect->compile")
  .settings(reflected)

/** Root aggregates the scenario projects only; `big` is built on request (scripts/run-timings.ps1). */
lazy val root = (project in file("."))
  .aggregate(spi, generator, lib, app)

/**
 * Synthetic module of 1,000 classes for the timings. Its sources are written by an ordinary
 * source generator (not by the reflection generator); `big/edit.flag` adds a field to C0500.
 */
lazy val big = project
  .enablePlugins(ReflectionPlugin)
  .dependsOn(spi % "reflect->compile;runtime->compile")
  .settings(reflected)
  .settings(
    Compile / sourceGenerators += Def.task {
      val dir = (Compile / sourceManaged).value / "synthetic"
      val edit = (baseDirectory.value / "edit.flag").exists
      val files: Seq[File] = (0 until 1000).map { i =>
        val pkg = s"big.p${i / 100}"
        val name = f"C$i%04d"
        val prev = if i % 100 == 0 then "" else f", val prev: Option[C${i - 1}%04d] = None"
        val extra = if edit && i == 500 then "\n  val extra: Int = 1" else ""
        val text =
          s"package $pkg\n\nclass $name(val id: Int, val name: String, val tags: List[String]$prev):\n" +
            s"  def label: String = s\"$$name#$$id\"$extra\n"
        val f = dir / pkg.replace('.', '/') / s"$name.scala"
        if !f.exists || IO.read(f) != text then IO.write(f, text)
        f
      }
      files
    }.taskValue,
  )
