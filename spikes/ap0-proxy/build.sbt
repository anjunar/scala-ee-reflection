// AP0-P: JDK proxy proof of concept (docs/ARCHITECTURE.md section 17.9, report docs/ap0/proxy-poc.md).
//
// A separate build that depends on the published reflection-api and reflection-runtime 0.1.0-SNAPSHOT (local Ivy).
//
//   proxy-api          anjunar.reflection.intercept + the proxy members of the SPI (later: reflection-api)
//   proxy-runtime      anjunar.reflection.runtime.proxy: handler, chain, ProxyFactory (later: reflection-runtime)
//   fixture            com.acme.proxy: traits and implementations with the mapping cases of 17.9
//   fixture-metadata   hand-written metadata for fixture, in the form the generator will emit; key-table test (check 1)
//   app                conformance main (checks 1 to 10), native measurement loops, first-call measurement
//   native             run-time assembly: JVM runs, native images, comparisons (tasks in project/ProxyPoc.scala)

ThisBuild / organization := "com.anjunar"
ThisBuild / version      := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := "3.9.0"
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked")

val reflectionVersion = "0.1.0-SNAPSHOT"

// ADR-015: framework code uses no API newer than Java 17.
lazy val frameworkSettings = Seq(scalacOptions ++= Seq("-java-output-version", "17"))

lazy val proxyApi = project
  .in(file("proxy-api"))
  .settings(
    name := "ap0p-proxy-api",
    frameworkSettings,
    libraryDependencies += "com.anjunar" %% "reflection-api" % reflectionVersion
  )

lazy val proxyRuntime = project
  .in(file("proxy-runtime"))
  .dependsOn(proxyApi)
  .settings(
    name := "ap0p-proxy-runtime",
    frameworkSettings,
    libraryDependencies += "com.anjunar" %% "reflection-runtime" % reflectionVersion
  )

lazy val fixture = project
  .in(file("fixture"))
  .settings(name := "ap0p-fixture")

lazy val fixtureMetadata = project
  .in(file("fixture-metadata"))
  .dependsOn(fixture, proxyApi, proxyRuntime % Test)
  .settings(
    name := "ap0p-fixture-metadata",
    libraryDependencies += "org.scalameta" %% "munit" % "1.3.6" % Test,
    // the key-table test compares with java.lang.reflect and needs the runtime for the registry view
    libraryDependencies += "com.anjunar" %% "reflection-runtime" % reflectionVersion % Test,
    Test / fork := true
  )

lazy val app = project
  .in(file("app"))
  .dependsOn(fixture, proxyApi, proxyRuntime)
  .settings(name := "ap0p-app")

lazy val native = project
  .in(file("native"))
  .dependsOn(app, fixtureMetadata)
  .settings(
    name := "ap0p-native",
    Compile / mainClass := Some(ProxyPoc.MainCallSites),
    run / fork := true,
    ProxyPoc.pocClasspath := {
      val converter = fileConverter.value
      (Runtime / fullClasspath).value.map(entry => converter.toPath(entry.data).toFile)
    },
    ProxyPoc.jsonDirectory := (fixtureMetadata / baseDirectory).value / "src" / "native-json",
    ProxyPoc.jvmOnly := ProxyPoc.jvmCompare(ProxyPoc.pocClasspath.value, target.value / "ap0p", streams.value.log),
    ProxyPoc.check9 := ProxyPoc.check9Run(ProxyPoc.pocClasspath.value, ProxyPoc.jsonDirectory.value, target.value / "ap0p", streams.value.log),
    ProxyPoc.agentTrace := ProxyPoc.agentTraceRun(ProxyPoc.pocClasspath.value, target.value / "ap0p", streams.value.log),
    // check 11
    ProxyPoc.overhead := ProxyPoc.overheadRun(ProxyPoc.pocClasspath.value, target.value / "ap0p" / "overhead", streams.value.log),
    ProxyPoc.sizeMeasure := {
      val converter = fileConverter.value
      def files(entries: Seq[Attributed[HashedVirtualFileRef]]): Seq[File] = entries.map(e => converter.toPath(e.data).toFile)
      ProxyPoc.sizeRun(
        Seq(
          1   -> files((size1 / Runtime / fullClasspath).value),
          10  -> files((size10 / Runtime / fullClasspath).value),
          100 -> files((size100 / Runtime / fullClasspath).value)
        ),
        target.value / "ap0p" / "size",
        streams.value.log
      )
    },
    ProxyPoc.firstCall := {
      val converter = fileConverter.value
      ProxyPoc.firstCallRun(
        (size100 / Runtime / fullClasspath).value.map(e => converter.toPath(e.data).toFile),
        target.value / "ap0p" / "first-call",
        streams.value.log
      )
    }
  )

// ---------------------------------------------------------------------------------------------------- check 11, Q-16

/** JMH on HotSpot (sbt-jmh 0.4.8 for sbt 2): `bench/Jmh/run -prof gc`. */
lazy val bench = project
  .in(file("bench"))
  .dependsOn(app, fixtureMetadata)
  .enablePlugins(JmhPlugin)
  .settings(name := "ap0p-bench")

/** Synthetic modules with 1, 10 and 100 proxy shapes (project/SizeGen.scala). */
def sizeProject(n: Int): Project =
  Project(s"size$n", file(s"size/size$n"))
    .dependsOn(proxyRuntime)
    .settings(
      name := s"ap0p-size-$n",
      Compile / sourceGenerators += Def.task(SizeGen.generate(n, (Compile / sourceManaged).value)).taskValue,
      Compile / resourceGenerators += Def.task(SizeGen.serviceFile(n, (Compile / resourceManaged).value)).taskValue
    )

lazy val size1   = sizeProject(1)
lazy val size10  = sizeProject(10)
lazy val size100 = sizeProject(100)

/** Q-16: InvocationHandler.invokeDefault and the static trait forwarder in a native image (q16/native-q16.ps1). */
lazy val q16 = project
  .in(file("q16"))
  .settings(name := "ap0p-q16")

lazy val root = project
  .in(file("."))
  .aggregate(proxyApi, proxyRuntime, fixture, fixtureMetadata, app, native, bench, size1, size10, size100, q16)
  .settings(
    name := "ap0-proxy",
    // Check 10: ADR-007 scan with the proxy-boundary allowances over the published api and runtime, the spike's proxy
    // api and runtime, and the hand-written generated code.
    ProxyPoc.proxyScan := {
      val log       = streams.value.log
      val converter = fileConverter.value
      val _         = (proxyRuntime / Compile / compile).value
      val _         = (fixtureMetadata / Compile / compile).value
      val published = (proxyRuntime / Compile / dependencyClasspath).value.map(e => converter.toPath(e.data).toFile)
      def jar(prefix: String): File =
        published.find(_.getName.startsWith(prefix)).getOrElse(sys.error(prefix + " not on the classpath"))
      ForbiddenApiScan.run(
        Seq(
          ForbiddenApiScan.Target("reflection-api (published)", jar("reflection-api_3"), generated = false),
          ForbiddenApiScan.Target("reflection-runtime (published)", jar("reflection-runtime_3"), generated = false),
          ForbiddenApiScan.Target("proxy-api", (proxyApi / Compile / classDirectory).value, generated = false),
          ForbiddenApiScan.Target("proxy-runtime", (proxyRuntime / Compile / classDirectory).value, generated = false),
          ForbiddenApiScan.Target("fixture-metadata (generated)", (fixtureMetadata / Compile / classDirectory).value, generated = true)
        ),
        target.value / "ap0p" / "proxy-scan.txt",
        log
      )
    }
  )
