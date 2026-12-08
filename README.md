# Scala EE Reflection

Build-time reflection for Scala 3. An sbt plugin reads the TASTy of your classes after compilation and generates
their metadata as ordinary Scala code; at run time `Reflection` gives you descriptors of classes, constructors,
properties, methods, parameters and Scala annotations (with typed instances), sealed hierarchies, enums, Scala types
with conformance, and generated proxies with interception for frameworks. Nothing uses `java.lang.reflect` at run
time, so the same program runs on the JVM, in a GraalVM native image without reflection configuration, on Scala.js and
on Scala Native.

It is the reflection layer of the Scala EE family, Jakarta concepts with Scala ergonomics and Scala annotations only:
Scala EE CDI, Validation, the Property Framework, the JSON mapper, the ORM, Servlet, JAX-RS, WebSocket, Security and
UI build on it.

```scala
// project/plugins.sbt
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "1.0.1")

// build.sbt
lazy val app = project.enablePlugins(ScalaEeReflectionPlugin)
```

```scala
import com.anjunar.scalaee.reflection.*

final class Greeting(val language: String, var text: String):
  def greet(name: String): String = text + ", " + name + "!"

val greeting = Reflection.of[Greeting]
val hello    = greeting.constructors.head.newInstance("en", "Hello")
greeting.methodsNamed("greet").head.invoke(hello, "world")    // "Hello, world!"
```

## Documentation

| Document | For |
|---|---|
| [User guide](docs/guide/user-guide.md) | application developers: setup, the registry, what is described, annotations, native images and JVM start-up, Scala.js and Scala Native, diagnostics |
| [Framework authors](docs/guide/framework-authors.md) | framework annotations, discovery, proxies and interception, the sbt plugin contract, the test kit |
| [Compatibility](docs/guide/compatibility.md) | supported Scala, JDK, GraalVM, sbt, Scala.js and Scala Native versions; the compatibility promise from 1.0 on |
| [API 1.0](docs/guide/api-1.0.md) | every public name of 1.0, the plugin keys, generator options and diagnostic codes |
| [Release](docs/guide/release.md) | the owner's steps to publish |
| [Architecture](docs/ARCHITECTURE.md) | the design, its decisions (ADRs) and the evidence behind them |
| [Changelog](CHANGELOG.md) | what each release changed |

## Modules

| Artifact | Contents |
|---|---|
| `scala-ee-reflection-api` | the API: `Reflection`, descriptors, types, annotations, interception (JVM, Scala.js, Scala Native) |
| `scala-ee-reflection-runtime` | the registry and the proxy runtime, found through a service; added by the plugin |
| `scala-ee-reflection-testkit` | test doubles for interceptors and proxies |
| `scala-ee-reflection-compiler` | the generator (TASTy Inspector); resolved by the plugin |
| `sbt-scala-ee-reflection` | the sbt 2 plugin |

## Building from source

JDK 25 (GraalVM for JDK 25 for the native-image checks), sbt 2.1.2, Node.js for Scala.js, clang for Scala Native.

```powershell
sbt --server -batch compile scalaEeReflectionApi/test scalaEeReflectionRuntime/test scalaEeReflectionTestkit/test
```

```powershell
scripts/verify-static.ps1 -FreshCache
```

The second runs the static checks of continuous integration locally (PowerShell 7); `.github/workflows/ci.yml` lists
every check, on Linux and Windows.

## Status and licence

1.0.0 is the first release, tagged `v1.0.0`; 1.0.1, tagged `v1.0.1` on the branch `1.0.x`, is its patch release. The API
is frozen and follows semantic versioning from here
([compatibility.md](docs/guide/compatibility.md)). Both are on Maven Central since 2026-12-08, published by the steps of
[release.md](docs/guide/release.md). Scala EE Reflection is licensed under the MIT licence ([LICENSE](LICENSE)).
