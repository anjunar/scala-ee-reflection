// Spike Q-10: opt-in access to private state through companion-expanded derivation (report docs/ap0r/q10-private-access.md).
//
// Standalone sbt 2 build; no dependency on the repository's modules or on locally published artifacts.
//
//   core      PrivateAccess[T], its `derived` macro, the shared layout rule, a stand-in of the SPI's ClassMetadata
//   fixture   the entities (first pass): classes with `derives PrivateAccess`, and the access-rule probes
//   meta      what the generator would write (second pass): C$$Reflection per class, delegating private members
//   app       checks and benchmark, on the JVM, Scala.js (Node.js) and Scala Native
//   inspect   JVM: the generator's side, the same layout rule run over the fixture's TASTy
//   unchecked JVM: probes of what the compiler itself checks in macro output
//   jmh       JVM: JMH for HotSpot, comparable with docs/ap0r/prototype.md 5.5
//   neg*      JVM: compilations that must fail; README.md lists the expected messages

val V = "3.9.0"

ThisBuild / scalaVersion := V
ThisBuild / organization := "spike.privateaccess"
ThisBuild / version      := "0.0.0-spike"
// -Xcheck-macros: the compiler checks every macro expansion for well-formed trees (scala/scala3 docs, "Macro checks").
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-Xcheck-macros")
ThisBuild / publish / skip := true

lazy val writeClasspath = taskKey[File]("Writes the run-time classpath (JARs) to target/classpath.txt, for native-image")

lazy val core = (projectMatrix in file("core"))
  .jvmPlatform(scalaVersions = Seq(V))
  .jsPlatform(scalaVersions = Seq(V))
  .nativePlatform(scalaVersions = Seq(V))

lazy val fixture = (projectMatrix in file("fixture"))
  .dependsOn(core)
  .jvmPlatform(scalaVersions = Seq(V))
  .jsPlatform(scalaVersions = Seq(V))
  .nativePlatform(scalaVersions = Seq(V))

lazy val meta = (projectMatrix in file("meta"))
  .dependsOn(fixture)
  .jvmPlatform(scalaVersions = Seq(V))
  .jsPlatform(scalaVersions = Seq(V))
  .nativePlatform(scalaVersions = Seq(V))

/** Platform-specific sources of `app`: app/src/main/scala<platform>. */
def platformSources(platform: String) =
  Compile / unmanagedSourceDirectories += (ThisBuild / baseDirectory).value / "app" / "src" / "main" / ("scala" + platform)

lazy val app = (projectMatrix in file("app"))
  .dependsOn(meta)
  .settings(Compile / mainClass := Some("spike.app.Main"))
  .jvmPlatform(
    scalaVersions = Seq(V),
    settings = Seq(
      platformSources("jvm"),
      run / fork := true,
      writeClasspath := Def.uncached {
        val conv = fileConverter.value
        val cp   = (Runtime / fullClasspathAsJars).value.map(a => conv.toPath(a.data).toFile.getAbsolutePath)
        val out  = target.value / "classpath.txt"
        IO.write(out, cp.mkString(java.io.File.pathSeparator))
        out
      }
    )
  )
  .jsPlatform(scalaVersions = Seq(V), settings = Seq(platformSources("js"), scalaJSUseMainModuleInitializer := true))
  .nativePlatform(scalaVersions = Seq(V), settings = Seq(platformSources("native")))

lazy val unchecked = (projectMatrix in file("unchecked"))
  .dependsOn(fixture)
  .settings(Compile / mainClass := Some("uc.Main"))
  .jvmPlatform(scalaVersions = Seq(V))

// Compilations that must fail. Each prints its messages with `sbt <name>/compile`; README.md lists them. (A projectMatrix
// must be assigned to a val directly, so each is spelled out.)
lazy val negOutside = (projectMatrix in file("neg/outside")).dependsOn(fixture).jvmPlatform(scalaVersions = Seq(V))
lazy val negMisuse  = (projectMatrix in file("neg/misuse")).dependsOn(fixture).jvmPlatform(scalaVersions = Seq(V))
lazy val negGeneric = (projectMatrix in file("neg/generic")).dependsOn(fixture).jvmPlatform(scalaVersions = Seq(V))
lazy val negTrait   = (projectMatrix in file("neg/trait")).dependsOn(fixture).jvmPlatform(scalaVersions = Seq(V))
lazy val negStale   = (projectMatrix in file("neg/stale")).dependsOn(fixture).jvmPlatform(scalaVersions = Seq(V))
lazy val negMissing = (projectMatrix in file("neg/missing")).dependsOn(fixture).jvmPlatform(scalaVersions = Seq(V))

// The macro-annotation variant (question 2). MacroAnnotation is experimental: -experimental in every project that
// defines or uses it; negAnnotation uses it without.
val experimental = Seq(scalacOptions += "-experimental")
lazy val annot         = (projectMatrix in file("annot")).dependsOn(core).settings(experimental).jvmPlatform(scalaVersions = Seq(V))
lazy val annotUse      = (projectMatrix in file("annot-use")).dependsOn(annot).settings(experimental).jvmPlatform(scalaVersions = Seq(V))
lazy val annotMeta     = (projectMatrix in file("annot-meta")).dependsOn(annotUse).settings(experimental, Compile / mainClass := Some("annotuse.Main")).jvmPlatform(scalaVersions = Seq(V))
lazy val negAnnotation = (projectMatrix in file("neg/annotation")).dependsOn(annot).jvmPlatform(scalaVersions = Seq(V))

// The generator's side: the TASTy Inspector at the module's Scala version (ADR-002), reading the fixture's TASTy.
lazy val inspect = (projectMatrix in file("inspect"))
  .dependsOn(fixture, annotUse)
  .settings(
    libraryDependencies += "org.scala-lang" %% "scala3-tasty-inspector" % V,
    Compile / mainClass := Some("spike.inspect.Inspect"),
    run / fork := true
  )
  .jvmPlatform(scalaVersions = Seq(V))

// HotSpot numbers with JMH (sbt-jmh 0.4.8, as in the main build): `jmh/Jmh/run -prof gc`, C2 with
// `-jvmArgsAppend -XX:-UseJVMCICompiler`.
lazy val jmh = (projectMatrix in file("jmh"))
  .dependsOn(meta)
  .enablePlugins(JmhPlugin)
  .jvmPlatform(scalaVersions = Seq(V))
