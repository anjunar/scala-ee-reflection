# Scala EE Reflection 1.0: supported versions and compatibility

## 1. Supported versions

What 1.0.0 is built with, and what continuous integration (`.github/workflows/ci.yml`) checks on every push. "Checked"
means a CI job builds and runs it; anything else is not claimed.

| Component | 1.0.0 is built with | Checked in CI | Notes |
|---|---|---|---|
| Scala | 3.9.0 (LTS) | 3.9.0 in every job; 3.10.1 (Scala Next) in the jobs `scala-next`, `scala-next-platforms`, `scala-next-scenarios`: static checks, Scala.js, Scala Native, corpus, incremental and ABI scenarios, scripted tests, samples | A project needs Scala 3.9.0 or later: the artifacts' TASTy is read by the compiler of the project. The generator runs on the TASTy Inspector of the project's own Scala version (`reflectionInspectorVersion`) |
| JDK | class files for Java 17 (`-java-output-version 17`, ADR-015) | JDK 25 only (GraalVM for JDK 25) | Java 17 to 24 are targeted, not tested |
| GraalVM native image | GraalVM for JDK 25 | native images of the conformance, phase-1 and phase-5 programs with `--exact-reachability-metadata` on Linux and Windows (job `checks`), with output compared to the JVM's | No reflection configuration is needed. Initialising the registry at image build time (13.4, `--initialize-at-build-time`) is a verified configuration for the versions of this table, not part of the 1.x compatibility promise (review finding F9 of docs/phase6/freeze.md) |
| sbt | 2.1.2 | 2.1.2 (scripted tests of the plugin, samples, the whole build) | sbt 1 is not supported (Q-3); the plugin is published as `sbt-scala-ee-reflection_sbt2_3` |
| Scala.js | 1.23.0 | conformance on Node.js with `fastLinkJS` and `fullLinkJS`, the link check and the sample, Linux and Windows (`scalajs-core`, `link-check`) | Part of the support promise since the decision of 2026-12-03 (Q-P11), proxies included |
| Scala Native | 0.5.13 | link check on Linux and Windows; core checks and the sample on Linux (`scala-native`) | Published and linked; **no support promise in 1.0** (N6): a problem on Scala Native does not block a release |
| Operating systems | — | Linux (`ubuntu-latest`) and Windows (`windows-latest`); generated files compared byte for byte between them (`determinism`) | macOS is not checked |

Every artifact of a release has one version: `scala-ee-reflection-api`, `-runtime`, `-testkit` (each for the JVM,
`_sjs1` and `_native0.5`), `scala-ee-reflection-compiler` and `sbt-scala-ee-reflection`. The plugin adds api, runtime
and generator in its own version (`reflectionVersion`).

## 2. The compatibility promise from 1.0 on

Scala EE Reflection follows semantic versioning from 1.0.0 (`versionScheme := "early-semver"`).

| Release | May | Must not |
|---|---|---|
| Patch (1.0.x) | fix bugs; add nothing to the API | change any public signature or documented behaviour, except to fix a bug |
| Minor (1.x.0) | add API (classes, overloads, members of traits that come with an implementation), plugin keys, generator options, diagnostic codes, additive records of the metadata format | remove or change public API, plugin keys, generator options or diagnostic codes; change the meaning of a default; add a parameter to a public method or constructor (an overload is added instead); add an abstract member to a public trait; add a case to an enum or a closed type of the API |
| Major (x.0.0) | anything, with a migration note | — |

What counts as public: everything in [api-1.0.md](api-1.0.md). In particular:

- **The API** (`scala-ee-reflection-api`, packages `com.anjunar.scalaee.reflection`, `.annotation`, `.intercept`)
  is binary compatible (MiMa) and TASTy compatible (TASTy-MiMa) with 1.0.0 in every 1.x release.
- **Members added to public traits in 1.x always have an implementation** (review finding F4). The traits the library
  implements (`ClassRegistry`, `ClassDescriptor`, `Property`, `Method`, `Constructor`, `Parameter`, `Field`,
  `Annotation`, `AnnotatedElement`, `TypeLookup`, `ProxyFactory`, `InvocationContext`, ...) gain members in minor
  releases, each with a default implementation, so a class that implements one keeps compiling and linking.
  Applications and frameworks call these traits; a test that needs a descriptor, member or annotation without a
  registry uses the test kit's `Stubs` instead of implementing them.
- **Traits frameworks implement** (`Interceptor`, `TargetSource`, `ProxyHandler`) never gain an abstract member
  before the next major release.
- **Evolving entry points take no default arguments** (review finding F6): a parameter added later comes as an
  overload or as a field of an options class (`ProxyOptions`), because a default argument cannot be added to a compiled
  call. The exception is `@proxied`, an annotation, whose named arguments are its idiom: a later parameter there adds a
  secondary constructor of the 1.0 arity, which code generated for typed instances calls (`new proxied(a, b, c)`), and
  MiMa checks that it stays.
- **Closed types**: the enums of the API and the case classes `Type` (its cases), `TypeParameterInfo`, `AnnotationData`
  and `AnnotationValue` (its cases) are closed within 1.x, so that a `match` over `Type`, `AnnotationValue`,
  `ClassKind`, `Conformance` and the others stays exhaustive and their patterns keep their arity. A type form or
  annotation argument a 1.x release cannot represent arrives as `Type.Unsupported` or `AnnotationValue.Unevaluated`,
  which exist for that purpose. **Result classes** (`Modifiers`, `MethodModifiers`, `ParameterList`, `ModuleInfo`,
  `SubtypeCandidate`, `SourcePosition`, `TypeInfo.ClassInfo`, the test kit's `RecordedCall`) are final classes, not
  case classes, so that they can gain fields in a minor release (review finding F5); code reads their accessors.
- **The SPI** (`com.anjunar.scalaee.reflection.spi`) is what generated code calls: `ClassMetadata`, `MetadataModule`,
  `ProxyModule`, `ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`, `ByNameCall`, `DefaultArguments`, `ModuleList`
  (the generated module list of Scala.js and Scala Native) and `PrivateAccess`. It is binary compatible within a major release line, as the API is, because classes generated by a
  1.0 generator must link against every 1.x API; it is not an API for applications, and its additions follow the
  generator, not application requests. The specification codec and its specification classes, which generated code
  does not call, are in `internal` since 1.0 (review finding F3).
- **The ABI of generated code** stays 4 for every 1.x release: a 1.x runtime reads every module a 1.y generator wrote
  (y ≤ x). A module of a newer minor generator on an older runtime is read as far as that runtime knows the format: a
  1.0 reader skips extension records and modifier words it does not know, in specifications, indexes and type
  information alike (review finding F2). A module whose metadata an older reader would misread carries the release it
  needs in its index (the record `x r`, `major.minor`, which the 1.0 generator never writes); a runtime of an earlier
  release rejects it at start-up with `MetadataAbiException`, naming both releases. A module of another ABI is rejected
  at start-up with `MetadataAbiException`, naming the module and the supported ABI. A new ABI comes only with a new
  major release.
- **One release for api and runtime** (review finding F1): the runtime checks at registry assembly that
  `scala-ee-reflection-api` on the class path is of its own release and otherwise fails with a `ReflectionException`
  that names both versions; the sbt plugin fails the build first when the resolved api or runtime is not of
  `reflectionVersion` (a dependency that requires a newer api, typically): set `reflectionVersion` to that release.
  The runtime must also be at least the version of the newest generator whose modules are on the class path (`x r`
  enforces it where it matters).
- **The sbt plugin's keys, configurations, `reflectionBaseCompile`, `moduleIdOf` and task order**
  ([framework-authors.md](framework-authors.md#5-the-sbt-plugin-as-a-public-contract)), the **generator's command-line
  options and defaults**, and the **diagnostic codes** R101 to R153 with their meaning are versioned as the API.
- **Not public:** `scala-ee-reflection-runtime` (its contract is the service it registers and the ABI), the generator's
  classes other than `Main`'s command line, the package `com.anjunar.scalaee.reflection.internal` (macro
  implementations the compiler runs, the specification codec and the platform seam of discovery, used only by the api
  and by the runtime and generator of the same release), the plugin's package `com.anjunar.scalaee.reflection.sbt.internal`
  and its measurement task `reflectionBench` (review finding F11), the text of messages, the sizes and timings of 14.4
  (budgets, not promises), and build-time initialisation in a native image (a verified configuration, F9).
- **The order of `properties` and `declared.properties`** ([user-guide.md](user-guide.md#3-reading-the-registry),
  "The order of properties"; documented in 1.0.1 for Scala EE Validation's RR-V4, unchanged since 1.0.0) is documented
  behaviour: every 1.x release lists the properties of the same sources in the same order, on every platform.
- **Deprecation:** an API element is deprecated for at least one minor release before a major release removes it.

## 3. How it is checked

| Check | What | Where |
|---|---|---|
| MiMa (`mimaReportBinaryIssues`) | the JVM rows of api and testkit, and the sbt plugin, against every baseline; the api's `internal` and the plugin's `sbt.internal` packages excluded | `scripts/verify-compatibility.ps1`, CI job `compatibility` |
| TASTy-MiMa (`tastyMiMaReportIssues`) | api and testkit (JVM and Scala.js rows) and the sbt plugin against every baseline; `internal` and `sbt.internal` are excluded, as for MiMa | same |
| Not checked by MiMa or TASTy-MiMa | the Scala Native rows (compiled from the same shared sources as the JVM and Scala.js rows; only the discovery seam in `internal` is per platform), the runtime and the generator (no API) | — |
| ABI across builds | this runtime rejects modules of ABI 3 and earlier package names with the ABI message; modules of the archived ABI 4 build (the tag `v1.0.0` once it exists, before that `0d22ece`) load on this runtime with the member counts their own runtime gave, and their generated code runs on it: constructors, methods, properties, and target-less, delegating, class and intercepted proxies, without a `LinkageError` (E3, review finding F8) | `scripts/verify-abi-compat.ps1`, CI job `scenarios` (and with Scala 3.10.1 in `scala-next-scenarios`) |
| Forward reading | a 1.0 reader skips unknown records and modifier words; `x r` of a later release is rejected with both releases named | unit tests (`ForwardCompatibilityCodecSuite`, `SpecCodecSuite`, `EntryPointCodecSuite`) |
| One release | the runtime refuses an api of another release; the plugin fails the build on a resolved api or runtime of another release | `RegistryAssemblySuite`; the plugin's update check |
| Order of properties (1.0.1) | the order of the user guide for constructor, body, private, flattened and inherited properties of Scala classes, traits and objects, and for Java classes and records | phase-1 checks 52 and 53 (JVM, native image, Scala.js, Scala Native: CI jobs `checks`, `scalajs-core`, `scala-native`), phase-2 check 26 (Java: JVM and native image) |
| Collections on the runtime path, sizes | no new Scala collection type on the runtime path; native metadata ≤ 450 bytes per member, ≤ 4.5 KB class file per generated class | `collectionUsageCheck`, `size-and-corpus` |

The baselines are a set of published versions, one per line in `project/compatibility-baselines.txt` (1.0.0 today);
the build (`project/Compatibility.scala`) and `scripts/verify-compatibility.ps1` both read it, and every published
1.x release adds its version (review finding F7). Until a baseline is on Maven Central, the script publishes it locally
into a scratch Ivy home from its tag `v<version>`, and always prints the commit it built. Without the tag it compares with the last commit of the
checkout only while `version.sbt` is not above the baseline (`1.0.0-SNAPSHOT`, or `1.0.0` on the release commit before its
tag), and says "no released baseline yet":
that proves the wiring, not the freeze. Once the version is above the baseline, a missing tag fails the check; it never
compares a release line with itself. `-UsePublished` resolves the baselines from Maven Central instead.

A deliberate incompatible change in a major release replaces the list with the new major's first release.
