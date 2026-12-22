# Scala EE Reflection

Build-time reflection for Scala 3. An sbt plug-in reads the TASTy of your classes after compilation and generates
their metadata as ordinary Scala code. At run time `Reflection` gives descriptors of classes, constructors,
properties, methods, parameters and Scala annotations (as typed instances), sealed hierarchies, enums, Scala types
with conformance, and generated proxies with interception. Nothing uses `java.lang.reflect` at run time, so the same
program runs on the JVM, in a GraalVM native image without reflection configuration, on Scala.js and on Scala Native.

Reflection is the foundation of the [Scala EE family](https://docs.anjunar.com/en/start/family), Jakarta EE's concepts
in Scala 3: every other member finds an application's classes through it.

**Documentation: [docs.anjunar.com/en/guides/reflection](https://docs.anjunar.com/en/guides/reflection)**

The family's entry on GitHub, with a link to every library: [anjunar/scala-ee](https://github.com/anjunar/scala-ee)

## Adding it to a build

```scala
// project/plugins.sbt
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "1.1.0")

// build.sbt
lazy val app = project.enablePlugins(ScalaEeReflectionPlugin)
```

The plug-in adds `scala-ee-reflection-api` and `scala-ee-reflection-runtime` and describes the module's classes with
every `compile`. It needs sbt 2.1 and Scala 3.9.0 or later; the family is built and checked on JDK 25.

1.1.0 is the current release, on Maven Central under `com.anjunar`. The branch `master` builds the next version's
snapshot, which is not published: `sbt publishAllLocal` puts it into the local Ivy repository.

## A first example

```scala
import com.anjunar.scalaee.reflection.*

final class Greeting(val language: String, var text: String):
  def greet(name: String): String = text + ", " + name + "!"

val greeting = Reflection.of[Greeting]
val hello    = greeting.constructors.head.newInstance("en", "Hello")
greeting.properties.map(_.name)                              // Vector("language", "text")
greeting.methodsNamed("greet").head.invoke(hello, "world")   // "Hello, world!"
```

## Modules

| Artifact | Contents |
|---|---|
| `sbt-scala-ee-reflection` | the sbt 2 plug-in |
| `scala-ee-reflection-api` | the API: `Reflection`, descriptors, types, annotations, interception (JVM, Scala.js, Scala Native) |
| `scala-ee-reflection-runtime` | the registry and the proxy runtime, found through a service; added by the plug-in |
| `scala-ee-reflection-testkit` | test doubles for interceptors and proxies |
| `scala-ee-reflection-compiler` | the generator (TASTy Inspector); resolved by the plug-in |

## Documentation

The family's documentation is one site, [docs.anjunar.com](https://docs.anjunar.com/en). It describes the 1.1 line and
[marks what comes with 1.2](https://github.com/anjunar/scala-ee-docs/blob/master/content/en/start/next.md).

* [Reflection guide](https://docs.anjunar.com/en/guides/reflection): the build, reading a class, properties,
  annotations, what is described, types, recipes.
* [Quickstart](https://docs.anjunar.com/en/start/quickstart) and [tutorial](https://docs.anjunar.com/en/tutorial): the
  members at work together, from an empty directory to a complete application.
* Reference: [annotations](https://docs.anjunar.com/en/reference/annotations),
  [build plug-ins](https://docs.anjunar.com/en/reference/build),
  [diagnostic codes](https://docs.anjunar.com/en/reference/diagnostics),
  [modules](https://docs.anjunar.com/en/reference/modules).

In this repository:

| Document | For |
|---|---|
| [User guide](docs/guide/user-guide.md) | application developers: setup, the registry, annotations, native images and JVM start-up, Scala.js and Scala Native, diagnostics |
| [Framework authors](docs/guide/framework-authors.md) | framework annotations, discovery, proxies and interception, the plug-in's contract, the test kit |
| [Compatibility](docs/guide/compatibility.md) | supported Scala, JDK, GraalVM, sbt, Scala.js and Scala Native versions; the compatibility promise from 1.0 on |
| [API 1.0](docs/guide/api-1.0.md) | every public name of 1.0, the plug-in's keys, generator options and diagnostic codes |
| [Architecture](docs/ARCHITECTURE.md) | the design, its decisions (ADRs) and the evidence behind them |
| [Changelog](CHANGELOG.md), [release](docs/guide/release.md) | what each release changed; the owner's steps to publish |

## Building from source

JDK 25 (GraalVM for JDK 25 for the native image checks), sbt 2.1.2, Node.js for Scala.js, clang for Scala Native.

```powershell
sbt --server -batch compile scalaEeReflectionApi/test scalaEeReflectionRuntime/test scalaEeReflectionTestkit/test
```

```powershell
scripts/verify-static.ps1 -FreshCache
```

The second runs the static checks of continuous integration locally (PowerShell 7); `.github/workflows/ci.yml` lists
every check, on Linux and Windows.

## Licence

MIT ([LICENSE](LICENSE)).
