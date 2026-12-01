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

// Scala Native: clang/LLVM is not installed on this machine (docs/platforms/spike.md, question 1). Compilation to NIR
// needs no clang.
// The plugin's default (Global / nativeConfig) calls Discover.clang(), which fails without clang, and the toolchain checks
// that the configured clang exists. tools/no-clang holds two stub scripts that print their arguments and fail: the
// toolchain then runs NIR linking, optimisation and LLVM IR generation and stops at the first clang call.
Global / nativeConfig := scala.scalanative.build.NativeConfig.empty
  .withClang((repo / "spikes/scala-js-native/tools/no-clang/clang.cmd").toPath)
  .withClangPP((repo / "spikes/scala-js-native/tools/no-clang/clang++.cmd").toPath)
  .withTargetTriple("x86_64-pc-windows-msvc")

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
