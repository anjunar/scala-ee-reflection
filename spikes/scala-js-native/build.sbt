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
