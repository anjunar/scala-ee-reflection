// Spike: ABI 2 of Scala EE Reflection on Scala.js and Scala Native (report docs/platforms/spike.md).
//
// Standalone sbt 2 build. It reads the main build's sources read-only (stage "orig") and compiles its own patched
// copies (stage "port", directory port/). Nothing here is part of the main build.
//
//   orig*   the unchanged sources of reflection-api, reflection-runtime and the AP0 fixture with its golden generated
//           metadata, compiled for Scala.js and Scala Native, to list what fails
//   port*   the same code with the platform seams this spike proposes, for the JVM, Scala.js and Scala Native

import org.scalajs.linker.interface.ModuleInitializer

ThisBuild / scalaVersion := "3.9.0"
ThisBuild / organization := "com.anjunar"
ThisBuild / version      := "0.0.0-spike"
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature")

/** The main build's root, read-only. */
val repo = file("../..").getCanonicalFile

/** Sources (and, next to them, `src/main/resources` if it exists) of the main build's directories `dirs`. */
def sourcesFrom(dirs: String*) = Seq(
  Compile / unmanagedSourceDirectories := dirs.map(d => repo / d),
  Compile / unmanagedResourceDirectories := dirs.map(d => (repo / d).getParentFile / "resources").filter(_.isDirectory),
  Test / unmanagedSourceDirectories := Nil,
  publish / skip := true
)

// Scala Native needs clang/LLVM (docs/platforms/spike.md, question 1). Compilation to NIR needs no clang.
//
// With clang: if Scala Native's own discovery finds it (on the PATH, or LLVM_BIN set to LLVM's bin directory), the
// configuration is the plugin's default, built from the same Discover calls.
//
// Without clang: the plugin's default calls Discover.clang(), which fails, and the toolchain checks that the configured
// clang exists. tools/no-clang holds two stub scripts that answer --version and fail on every other call: the toolchain
// then runs NIR linking, optimisation and LLVM IR generation and stops at the first clang call. That is how the spike
// ran on 2026-12-01.
val clangFound: Boolean = scala.util.Try(scala.scalanative.build.Discover.clang()).isSuccess

// Def.uncached: the result depends on clangFound, which sbt 2's task cache would not see (PF8 of the report).
Global / nativeConfig := Def.uncached {
  import scala.scalanative.build.{Discover, NativeConfig}
  if clangFound then
    NativeConfig.empty
      .withClang(Discover.clang())
      .withClangPP(Discover.clangpp())
      .withCompileOptions(_ ++ Discover.compileOptions())
      .withLinkingOptions(_ ++ Discover.linkingOptions())
      .withLTO(Discover.LTO())
      .withGC(Discover.GC())
      .withMode(Discover.mode())
      .withOptimize(Discover.optimize())
  else
    NativeConfig.empty
      .withClang((repo / "spikes/scala-js-native/tools/no-clang/clang.cmd").toPath)
      .withClangPP((repo / "spikes/scala-js-native/tools/no-clang/clang++.cmd").toPath)
      .withTargetTriple("x86_64-pc-windows-msvc")
}

val noClang = Seq.empty[Setting[?]]

// ---------------------------------------------------------------------------------------------------------------
// Stage "orig": unchanged sources
// ---------------------------------------------------------------------------------------------------------------

lazy val origApiJS = project
  .in(file("target/projects/orig-api-js"))
  .enablePlugins(ScalaJSPlugin)
  .settings(sourcesFrom("reflection-api/src/main/scala"))

lazy val origRuntimeJS = project
  .in(file("target/projects/orig-runtime-js"))
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(origApiJS)
  .settings(sourcesFrom("reflection-runtime/src/main/scala"))

lazy val origDomainJS = project
  .in(file("target/projects/orig-domain-js"))
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(origApiJS)
  .settings(sourcesFrom("ap0/domain/src/main/scala", "ap0/domain-metadata/src/main/scala"))

lazy val origAppJS = project
  .in(file("target/projects/orig-app-js"))
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(origDomainJS, origRuntimeJS)
  .settings(
    sourcesFrom(
      "ap0/app/src/main/scala",
      "ap0/app-metadata/src/main/scala",
      "ap0/registry-dump/src/main/scala"
    ),
    Compile / mainClass := Some("com.acme.app.Conformance"),
    scalaJSUseMainModuleInitializer := true
  )

lazy val origApiNative = project
  .in(file("target/projects/orig-api-native"))
  .enablePlugins(ScalaNativePlugin)
  .settings(sourcesFrom("reflection-api/src/main/scala"), noClang)

lazy val origRuntimeNative = project
  .in(file("target/projects/orig-runtime-native"))
  .enablePlugins(ScalaNativePlugin)
  .dependsOn(origApiNative)
  .settings(sourcesFrom("reflection-runtime/src/main/scala"), noClang)

lazy val origDomainNative = project
  .in(file("target/projects/orig-domain-native"))
  .enablePlugins(ScalaNativePlugin)
  .dependsOn(origApiNative)
  .settings(sourcesFrom("ap0/domain/src/main/scala", "ap0/domain-metadata/src/main/scala"), noClang)

lazy val origAppNative = project
  .in(file("target/projects/orig-app-native"))
  .enablePlugins(ScalaNativePlugin)
  .dependsOn(origDomainNative, origRuntimeNative)
  .settings(
    sourcesFrom(
      "ap0/app/src/main/scala",
      "ap0/app-metadata/src/main/scala",
      "ap0/registry-dump/src/main/scala"
    ),
    Compile / mainClass := Some("com.acme.app.Conformance"),
    noClang
  )

// A main that reaches all of the unchanged api and runtime (the linkers report only reachable code).
lazy val origReachJS = project
  .in(file("orig-reach"))
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(origAppJS)
  .settings(
    target := (ThisBuild / baseDirectory).value / "target" / "projects" / "orig-reach-js",
    Compile / mainClass := Some("anjunar.reflection.runtime.spike.ReachAll"),
    scalaJSUseMainModuleInitializer := true,
    publish / skip := true
  )

lazy val origReachNative = project
  .in(file("orig-reach"))
  .enablePlugins(ScalaNativePlugin)
  .dependsOn(origAppNative)
  .settings(
    target := (ThisBuild / baseDirectory).value / "target" / "projects" / "orig-reach-native",
    Compile / mainClass := Some("anjunar.reflection.runtime.spike.ReachAll"),
    noClang,
    publish / skip := true
  )

// Scala Native resolves ServiceLoader providers at link time, and only those listed in nativeConfig. Every provider of
// the fixture is listed here, to see which ones the linker loads.
lazy val origServicesNative = project
  .in(file("orig-reach"))
  .enablePlugins(ScalaNativePlugin)
  .dependsOn(origAppNative)
  .settings(
    target := (ThisBuild / baseDirectory).value / "target" / "projects" / "orig-services-native",
    Compile / mainClass := Some("anjunar.reflection.runtime.spike.ReachAll"),
    nativeConfig ~= (_.withServiceProviders(Map(
      "anjunar.reflection.spi.ReflectionProvider" -> Seq("anjunar.reflection.runtime.RuntimeProvider"),
      "anjunar.reflection.spi.MetadataModule" -> Seq(
        "anjunar.reflection.runtime.NoMetadataModuleAnchor",
        "anjunar.reflection.generated.com_anjunar_ap0_domain.Module",
        "anjunar.reflection.generated.com_anjunar_ap0_app.Module"
      )
    ))),
    publish / skip := true
  )

// ---------------------------------------------------------------------------------------------------------------
// Stage "port": the copies in port/ with the platform seams of the spike, for the JVM, Scala.js and Scala Native.
// Layout as in a cross project: <module>/shared/src/main/scala plus <module>/<platform>/src/main/scala.
// The fixture's application sources and its golden generated metadata are read from the main build, unchanged; the
// conformance main and the registry dump are the spike's copies; the module list (port/fixture/aggregate) is the
// one source the build of a linked program would generate.
// ---------------------------------------------------------------------------------------------------------------

val port = file("port").getAbsoluteFile

/** `platform` is "jvm", "js" or "native". */
def crossSources(module: String, platform: String) = Seq(
  Compile / unmanagedSourceDirectories := Seq(port / module / "shared/src/main/scala", port / module / platform / "src/main/scala").filter(_.exists),
  Compile / unmanagedResourceDirectories := Seq(port / module / platform / "src/main/resources").filter(_.exists),
  Test / unmanagedSourceDirectories := Nil,
  publish / skip := true
)

def fixtureDomain = Seq(
  Compile / unmanagedSourceDirectories := Seq(repo / "ap0/domain/src/main/scala", repo / "ap0/domain-metadata/src/main/scala"),
  Compile / unmanagedResourceDirectories := Nil,
  Test / unmanagedSourceDirectories := Nil,
  publish / skip := true
)

def fixtureApp(platform: String) = Seq(
  Compile / unmanagedSourceDirectories := Seq(
    repo / "ap0/app/src/main/scala/com/acme/app/AuditEntry.scala", // a single file is not a directory: see below
    repo / "ap0/app-metadata/src/main/scala",
    port / "fixture/app/src/main/scala",
    port / "fixture/registry-dump/src/main/scala"
  ).filter(_.isDirectory) ++ (if platform == "jvm" then Nil else Seq(port / "fixture/aggregate/src/main/scala")),
  Compile / unmanagedSources += repo / "ap0/app/src/main/scala/com/acme/app/AuditEntry.scala",
  Compile / unmanagedResourceDirectories := Nil,
  Test / unmanagedSourceDirectories := Nil,
  Compile / mainClass := Some("com.acme.app.Conformance"),
  publish / skip := true
)

// The JVM's ServiceLoader needs the service files of the generated modules; the main build's plugin writes them.
def fixtureServices(dir: String) = Compile / unmanagedResourceDirectories := Seq(repo / dir / "src/main/resources")

lazy val portApiJVM    = project.in(file("target/projects/port-api-jvm")).settings(crossSources("api", "jvm"))
lazy val portApiJS     = project.in(file("target/projects/port-api-js")).enablePlugins(ScalaJSPlugin).settings(crossSources("api", "js"))
lazy val portApiNative = project.in(file("target/projects/port-api-native")).enablePlugins(ScalaNativePlugin).settings(crossSources("api", "native"))

lazy val portRuntimeJVM    = project.in(file("target/projects/port-runtime-jvm")).dependsOn(portApiJVM).settings(crossSources("runtime", "jvm"))
lazy val portRuntimeJS     = project.in(file("target/projects/port-runtime-js")).enablePlugins(ScalaJSPlugin).dependsOn(portApiJS).settings(crossSources("runtime", "js"))
lazy val portRuntimeNative = project.in(file("target/projects/port-runtime-native")).enablePlugins(ScalaNativePlugin).dependsOn(portApiNative).settings(crossSources("runtime", "native"))

lazy val portDomainJVM    = project.in(file("target/projects/port-domain-jvm")).dependsOn(portApiJVM).settings(fixtureDomain, fixtureServices("ap0/domain-metadata"))
lazy val portDomainJS     = project.in(file("target/projects/port-domain-js")).enablePlugins(ScalaJSPlugin).dependsOn(portApiJS).settings(fixtureDomain)
lazy val portDomainNative = project.in(file("target/projects/port-domain-native")).enablePlugins(ScalaNativePlugin).dependsOn(portApiNative).settings(fixtureDomain)

lazy val portAppJVM = project
  .in(file("target/projects/port-app-jvm"))
  .dependsOn(portDomainJVM, portRuntimeJVM)
  .settings(fixtureApp("jvm"), fixtureServices("ap0/app-metadata"), run / fork := true)

lazy val portAppJS = project
  .in(file("target/projects/port-app-js"))
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(portDomainJS, portRuntimeJS)
  .settings(fixtureApp("js"), scalaJSUseMainModuleInitializer := true)

lazy val portAppNative = project
  .in(file("target/projects/port-app-native"))
  .enablePlugins(ScalaNativePlugin)
  .dependsOn(portDomainNative, portRuntimeNative)
  .settings(fixtureApp("native"))

// The platform probe (question 4): run against the fixture, not described by metadata.
def probe = Seq(
  Compile / unmanagedSourceDirectories := Seq(port / "fixture/probe/src/main/scala"),
  Compile / unmanagedResourceDirectories := Nil,
  Test / unmanagedSourceDirectories := Nil,
  Compile / mainClass := Some("spike.probe.PlatformProbe"),
  publish / skip := true
)
lazy val portProbeJVM    = project.in(file("target/projects/port-probe-jvm")).dependsOn(portAppJVM).settings(probe, run / fork := true)
lazy val portProbeJS     = project.in(file("target/projects/port-probe-js")).enablePlugins(ScalaJSPlugin).dependsOn(portAppJS).settings(probe, scalaJSUseMainModuleInitializer := true)
lazy val portProbeNative = project.in(file("target/projects/port-probe-native")).enablePlugins(ScalaNativePlugin).dependsOn(portAppNative).settings(probe)

// Question 3, linker-level option on Scala.js: one module initializer per metadata module (experiments/).
lazy val experimentInitializersJS = project
  .in(file("experiments/module-initializers"))
  .enablePlugins(ScalaJSPlugin)
  .settings(
    target := (ThisBuild / baseDirectory).value / "target" / "projects" / "experiment-initializers-js",
    scalaJSModuleInitializers ++= Seq(
      ModuleInitializer.mainMethod("spike.initializers.RegisterDomain", "main"),
      ModuleInitializer.mainMethod("spike.initializers.RegisterApp", "main")
    ),
    Compile / mainClass := Some("spike.initializers.Main"),
    scalaJSUseMainModuleInitializer := true,
    publish / skip := true
  )

// ---------------------------------------------------------------------------------------------------------------
// Question 5: the synthetic module (scripts/GenerateSynthetic.java, 1,000 classes) and its metadata
//
//   java scripts/GenerateSynthetic.java spikes/scala-js-native/target/synthetic/src 1000 \
//        spikes/scala-js-native/target/synthetic/reach-src            (from the repository root)
//   sbt synthGenerate        generator (the main build's reflection-compiler, unchanged) over the JVM-compiled module
//
// Three programs per platform, as in docs/phase1/abi2.md 7.4: synth.Main without metadata (empty registry), with
// metadata, and synth.reach.Main without metadata but with every member the dispatchers call reachable.
// ---------------------------------------------------------------------------------------------------------------

val synthetic = file("target/synthetic").getAbsoluteFile
val syntheticModuleId = "com_anjunar_ap0_synthetic"

lazy val origApiJVM = project.in(file("target/projects/orig-api-jvm")).settings(sourcesFrom("reflection-api/src/main/scala"))

lazy val generatorJVM = project
  .in(file("target/projects/generator-jvm"))
  .dependsOn(origApiJVM)
  .settings(
    sourcesFrom("reflection-compiler/src/main/scala"),
    libraryDependencies += "org.scala-lang" %% "scala3-tasty-inspector" % scalaVersion.value
  )

def syntheticSources(extra: File*) = Seq(
  Compile / unmanagedSourceDirectories := Seq(
    synthetic / "src",
    repo / "ap0/synthetic/src/main/scala/synth/edge",
    port / "synthetic/main/src/main/scala"
  ) ++ extra,
  Compile / unmanagedResourceDirectories := Nil,
  Test / unmanagedSourceDirectories := Nil,
  publish / skip := true
)

/** The described module, compiled for the JVM: the generator reads its TASTy. */
lazy val synthJVM = project.in(file("target/projects/synth-jvm")).dependsOn(portApiJVM).settings(syntheticSources())

lazy val synthGenerate = taskKey[Unit]("Runs the generator over synthJVM's classes into target/synthetic/metadata-*.")
def synthGenerateImpl = Def.task {
  val c        = fileConverter.value
  val _        = (synthJVM / Compile / compile).value
  val classes  = (synthJVM / Compile / classDirectory).value
  val deps     = (synthJVM / Compile / dependencyClasspath).value.map(a => c.toPath(a.data).toString)
  val toolCp   = (generatorJVM / Compile / fullClasspath).value.map(a => c.toPath(a.data).toString)
  val sep      = java.io.File.pathSeparator
  val cmd = Seq("java", "-cp", toolCp.mkString(sep), "anjunar.reflection.compiler.Main",
    "--classes", classes.toString, "--classpath", deps.mkString(sep),
    "--sources-out", (synthetic / "metadata-src").toString, "--resources-out", (synthetic / "metadata-res").toString,
    "--module-id", syntheticModuleId, "--report", (synthetic / "model.txt").toString)
  val log  = streams.value.log
  val t0   = System.nanoTime()
  val code = scala.sys.process.Process(cmd).!(scala.sys.process.ProcessLogger(l => log.info(l), l => log.warn(l)))
  log.info(s"generator: exit $code in ${(System.nanoTime() - t0) / 1000000} ms")
  if code != 0 then sys.error("generator failed")
}

// Def.uncached: sbt 2 caches task results on disk under a key that does not include values the task body captures, so a
// helper that passes `main` into `mainClass := Some(main)` gave every project the first project's main class (found here).
def syntheticProgram(main: String) = Seq(Compile / mainClass := Def.uncached(Some(main)))
val withMetadata = Seq(synthetic / "metadata-src", port / "synthetic/aggregate/src/main/scala")

// JVM (for the comparison of output and dump): with metadata, found through ServiceLoader
lazy val synthMetaJVM = project
  .in(file("target/projects/synth-meta-jvm"))
  .dependsOn(portRuntimeJVM)
  .settings(syntheticSources(synthetic / "metadata-src"), Compile / unmanagedResourceDirectories := Seq(synthetic / "metadata-res"),
    syntheticProgram("synth.Main"), run / fork := true)

// Scala.js
lazy val synthBareJS  = project.in(file("target/projects/synth-bare-js")).enablePlugins(ScalaJSPlugin).dependsOn(portRuntimeJS)
  .settings(syntheticSources(), syntheticProgram("synth.Main"), scalaJSUseMainModuleInitializer := true)
lazy val synthMetaJS  = project.in(file("target/projects/synth-meta-js")).enablePlugins(ScalaJSPlugin).dependsOn(portRuntimeJS)
  .settings(syntheticSources(withMetadata*), syntheticProgram("synth.Main"), scalaJSUseMainModuleInitializer := true)
lazy val synthReachJS = project.in(file("target/projects/synth-reach-js")).enablePlugins(ScalaJSPlugin).dependsOn(portRuntimeJS)
  .settings(syntheticSources(synthetic / "reach-src"), syntheticProgram("synth.reach.Main"), scalaJSUseMainModuleInitializer := true)
// Fourth program: metadata and the reach main. With metadata every member the reach main calls is reachable already, so
// its size minus that of synthMetaJS is the reach main's own code (the correction of docs/phase1/abi2.md 7.4).
lazy val synthMetaReachJS = project.in(file("target/projects/synth-meta-reach-js")).enablePlugins(ScalaJSPlugin).dependsOn(portRuntimeJS)
  .settings(syntheticSources((withMetadata :+ (synthetic / "reach-src"))*), syntheticProgram("synth.reach.Main"), scalaJSUseMainModuleInitializer := true)

// Scala Native (linking up to LLVM IR only: no clang)
lazy val synthBareNative  = project.in(file("target/projects/synth-bare-native")).enablePlugins(ScalaNativePlugin).dependsOn(portRuntimeNative)
  .settings(syntheticSources(), syntheticProgram("synth.Main"))
lazy val synthMetaNative  = project.in(file("target/projects/synth-meta-native")).enablePlugins(ScalaNativePlugin).dependsOn(portRuntimeNative)
  .settings(syntheticSources(withMetadata*), syntheticProgram("synth.Main"))
lazy val synthReachNative = project.in(file("target/projects/synth-reach-native")).enablePlugins(ScalaNativePlugin).dependsOn(portRuntimeNative)
  .settings(syntheticSources(synthetic / "reach-src"), syntheticProgram("synth.reach.Main"))
lazy val synthMetaReachNative = project.in(file("target/projects/synth-meta-reach-native")).enablePlugins(ScalaNativePlugin).dependsOn(portRuntimeNative)
  .settings(syntheticSources((withMetadata :+ (synthetic / "reach-src"))*), syntheticProgram("synth.reach.Main"))

// The registry dump of the synthetic module (61,000 lines), JVM against Node.js
def dumpProgram = Seq(
  Compile / unmanagedSourceDirectories := Seq(port / "synthetic/dump/src/main/scala", port / "fixture/registry-dump/src/main/scala"),
  Compile / unmanagedResourceDirectories := Nil,
  Test / unmanagedSourceDirectories := Nil,
  Compile / mainClass := Some("synth.dump.DumpMain"),
  publish / skip := true
)
lazy val synthDumpJVM = project.in(file("target/projects/synth-dump-jvm")).dependsOn(synthMetaJVM).settings(dumpProgram, run / fork := true)
lazy val synthDumpJS  = project.in(file("target/projects/synth-dump-js")).enablePlugins(ScalaJSPlugin).dependsOn(synthMetaJS)
  .settings(dumpProgram, scalaJSUseMainModuleInitializer := true)
lazy val synthDumpNative = project.in(file("target/projects/synth-dump-native")).enablePlugins(ScalaNativePlugin).dependsOn(synthMetaNative)
  .settings(dumpProgram)

// Question 2: a proxy entry point with java.lang.reflect types in the SPI class, unused and used (experiments/).
def proxySignature(called: Boolean) = Seq(
  Compile / unmanagedSourceDirectories := Seq(
    file("experiments/proxy-signature/common").getAbsoluteFile,
    file("experiments/proxy-signature/" + (if called then "called" else "unused")).getAbsoluteFile
  ),
  Compile / mainClass := Def.uncached(Some("spike.proxysig.Main")),
  publish / skip := true
)
lazy val experimentProxyUnusedJS     = project.in(file("target/projects/exp-proxy-unused-js")).enablePlugins(ScalaJSPlugin).settings(proxySignature(false), scalaJSUseMainModuleInitializer := true)
lazy val experimentProxyCalledJS     = project.in(file("target/projects/exp-proxy-called-js")).enablePlugins(ScalaJSPlugin).settings(proxySignature(true), scalaJSUseMainModuleInitializer := true)
lazy val experimentProxyUnusedNative = project.in(file("target/projects/exp-proxy-unused-native")).enablePlugins(ScalaNativePlugin).settings(proxySignature(false))
lazy val experimentProxyCalledNative = project.in(file("target/projects/exp-proxy-called-native")).enablePlugins(ScalaNativePlugin).settings(proxySignature(true))

// ---------------------------------------------------------------------------------------------------------------
// Phase 3 questions
// ---------------------------------------------------------------------------------------------------------------

// Can the generator read a Scala.js compilation? ap0/domain alone, compiled for Scala.js; the generator (JVM) over its
// class directory and its Scala.js dependency class path; the output is compared with the golden files.
lazy val domainOnlyJS = project.in(file("target/projects/domain-only-js")).enablePlugins(ScalaJSPlugin).dependsOn(portApiJS)
  .settings(Compile / unmanagedSourceDirectories := Seq(repo / "ap0/domain/src/main/scala"), Compile / unmanagedResourceDirectories := Nil,
    Test / unmanagedSourceDirectories := Nil, publish / skip := true)
lazy val domainOnlyNative = project.in(file("target/projects/domain-only-native")).enablePlugins(ScalaNativePlugin).dependsOn(portApiNative)
  .settings(Compile / unmanagedSourceDirectories := Seq(repo / "ap0/domain/src/main/scala"), Compile / unmanagedResourceDirectories := Nil,
    Test / unmanagedSourceDirectories := Nil, publish / skip := true)

def generateFrom(p: Project, out: String) = Def.task {
  val c       = fileConverter.value
  val _       = (p / Compile / compile).value
  val classes = (p / Compile / classDirectory).value
  val deps    = (p / Compile / dependencyClasspath).value.map(a => c.toPath(a.data).toString)
  val toolCp  = (generatorJVM / Compile / fullClasspath).value.map(a => c.toPath(a.data).toString)
  val sep     = java.io.File.pathSeparator
  val dir     = file("target/generated-from").getAbsoluteFile / out
  val cmd = Seq("java", "-cp", toolCp.mkString(sep), "anjunar.reflection.compiler.Main",
    "--classes", classes.toString, "--classpath", deps.mkString(sep),
    "--sources-out", (dir / "src/main/scala").toString, "--resources-out", (dir / "src/main/resources").toString,
    "--module-id", "com_anjunar_ap0_domain", "--report", (dir / "model.txt").toString)
  val log  = streams.value.log
  log.info("classes: " + classes)
  val code = scala.sys.process.Process(cmd).!(scala.sys.process.ProcessLogger(l => log.info(l), l => log.warn(l)))
  log.info(s"generator over $out: exit $code")
}
lazy val generateFromJS     = taskKey[Unit]("Generator over the Scala.js compilation of ap0/domain.")
lazy val generateFromNative = taskKey[Unit]("Generator over the Scala Native compilation of ap0/domain.")

// sbt 2's built-in projectMatrix with the three platforms.
lazy val matrixDemo = (projectMatrix in file("experiments/matrix"))
  .settings(publish / skip := true)
  .jvmPlatform(scalaVersions = Seq("3.9.0"))
  .jsPlatform(scalaVersions = Seq("3.9.0"), settings = Seq(scalaJSUseMainModuleInitializer := true))
  .nativePlatform(scalaVersions = Seq("3.9.0"))

// The tasks above are set on an explicit root only. Bare settings in an sbt 2 build.sbt apply to every subproject, and
// the implicit root aggregates all of them: `sbt generateFromJS` ran the generator once per project, 51 times in
// parallel (found here; the outputs were unaffected). This root aggregates nothing.
lazy val root = project
  .in(file("."))
  .settings(
    synthGenerate      := Def.uncached(synthGenerateImpl.value),
    generateFromJS     := Def.uncached(generateFrom(domainOnlyJS, "js").value),
    generateFromNative := Def.uncached(generateFrom(domainOnlyNative, "native").value),
    publish / skip     := true
  )
