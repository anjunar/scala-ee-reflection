# Changelog

Scala EE Reflection follows semantic versioning from 1.0.0 ([docs/guide/compatibility.md](docs/guide/compatibility.md)).

## 1.0.2 (not yet released)

A patch release for requests of Scala EE Validation and for three findings of the family's move into the Anjunar
stack. The API and the ABI of generated code (4) are those of 1.0.1; MiMa and TASTy-MiMa compare it with 1.0.0.

### Fixed

- **A module with a Scala 3 `@main` method did not compile** (the stack audit's F-AS21). The generator described the
  class the compiler writes for `@main def demo()`, which carries the flag `Invisible` and which source cannot name, so
  the generated `demo$$Reflection.scala` did not compile. That class is no longer described; the file's wrapper object
  that declares the method still is. The scripted test `reflection/main-method` runs one.
- **The delegating class proxy of a class that `derives PrivateAccess` did not compile** (F-AS22). It overrode the
  private and protected properties that `PrivateAccess` describes (`override def dep`, "overrides nothing"), so
  `@ApplicationScoped class V derives PrivateAccess { @Inject private var dep: Dep = uninitialized }`, CDI's documented
  way to inject a private field, broke the module. It now overrides only the members a caller can reach, as the
  intercepted subclass always did; the class's own code runs on the instance it delegates to. The phase-5 negative
  module holds the case (`neg.PrivateWired`), whose generated proxies `ap0Phase5NegativeGenerated` compiles.

### Added

- **R117, a framework annotation on a member nobody sees** (F-AS23). A private or protected member that carries a
  framework annotation (one whose class reaches `@reflect`, such as CDI's `@Inject`) in a class without
  `PrivateAccess` is not described, so no framework sees the annotation: a container left such an `@Inject var` unset
  without a word. The generator now warns and names the fix (`derives PrivateAccess`, or a public member; an object or
  trait has no `PrivateAccess`). The member stays undescribed, so the registry of every module is the one of 1.0.1.
  `reflectionFatalWarnings := true` makes the warning fail the build.
- **The order of properties is documented and pinned** (RR-V4). `ClassDescriptor.properties` and
  `declared.properties` list properties in an order that 1.0.0 already had and that is now part of the 1.x promise
  ([user guide, section 3, "The order of properties"](docs/guide/user-guide.md#3-reading-the-registry);
  [compatibility.md](docs/guide/compatibility.md)):
  - the constructor's `val` and `var` parameters, clause by clause;
  - then the body as written, including private members of a class that `derives PrivateAccess`;
  - then members flattened from ancestors without descriptor;
  - then each described base class or trait in linearisation order, nearest first, once;
  - Java: record components in canonical order, then bean properties, then public fields.

  The order is the same on the JVM, in a native image, on Scala.js and on Scala Native. The Scaladoc of both
  `properties` states it. New checks pin it: phase-1 checks 52 and 53 (JVM, native image, Scala.js, Scala Native) and
  phase-2 check 26 (Java classes and records).
- **Every published JAR names its commit** (RR-V6): the manifest attribute `Git-Revision` in the main, sources and
  Scaladoc JAR of every published artifact carries the full commit id the release was built from, or `unknown` when
  it was built without Git ([release.md, section 1](docs/guide/release.md#1-what-the-build-already-has)). Class
  files, TASTy and generated files are unchanged, so the build stays reproducible; `gitRevisionCheck` checks it in CI.

## 1.0.1 (2026-12-08)

A patch release: no change of the api, the runtime, the test kit or the generated-code ABI (still 4). MiMa and
TASTy-MiMa pass against 1.0.0 for the api, the test kit and the plugin, on the JVM and on Scala.js, and the runtime of
1.0.1 accepts, decodes and runs the modules of 1.0.0 (`scripts/verify-compatibility.ps1`,
`scripts/verify-abi-compat.ps1`, 2026-12-08).

### Fixed

- **A Scala.js module that calls `js.JSON.stringify` or `js.Promise#then` could not be described** (ADR-030; found
  by Scala EE UI, XR-UI10, and by Scala EE ORM's browser module, its F-B1). The generator read a Scala.js module's
  TASTy without the compiler option `-scalajs`, under which Scala 3 reads Scala 2's pseudo-union `js.|[A, B]` as a
  union. A reference to a member of `scalajs-library` with such a parameter, as `js.JSON.stringify` and the overloads
  of `then` have (`B | js.Thenable[B]`, `js.UndefOr`), then failed to resolve, and the generator stopped with R111
  for the file, although the file was not stale. The generator now reads TASTy with `-scalajs` for `--platform js`;
  JVM and Scala Native modules are read as before. The scripted test `reflection/scalajs` calls both. Details and the
  evidence: [docs/platforms/scalajs-tasty.md](docs/platforms/scalajs-tasty.md).

## 1.0.0 (2026-12-05)

The first release. Everything below is new; the notes for users of the unpublished development builds
(`0.1.0-SNAPSHOT`) are at the end.

### What 1.0.0 contains

- **Descriptors generated at build time** (phases 1 and 1b): classes, traits, objects, enums and Java classes, records
  and enums of a module's sources; constructors, properties, methods, fields and parameters with defaults, by-name and
  repeated parameters, named arguments (`Arguments`); `newArray`; private and protected members through the class
  author's `derives PrivateAccess`. One static backend: generated code calls the members directly (ADR-026).
- **The annotation model** (phase 2): Scala annotations with structural data and typed instances, effective
  annotations inherited along classes, traits, override chains and parameters (`@notInherited` to opt out),
  meta-annotations, annotation queries on the registry.
- **Build integration** (phase 3): the sbt 2 plugin, cached generation in the action cache, `compile` includes
  generation and the second pass, discovery scopes, `@unreflected`, adoption of dependency classes, build manifests,
  the generator's command line for other build tools.
- **Type-system depth** (phase 4, 6a-T): canonical `Type` with type lambdas, opaque types, type members and
  annotated types; conformance with `Yes`, `No` or `Unknown(reason)`; `subtypeCandidates`, `unify`, type information
  and signature skeletons of classes without descriptors.
- **Generated proxies** (ADR-029, 6a-P): trait proxies, delegating class proxies (S5) and intercepted subclasses (S4),
  generated as Scala source and identical on every platform; interceptor chains with `proceed`, `proceedWith`,
  `proceedToTarget`; requests through `@proxied`, `@proxiedResult`, `@proxiedParameter`, `@proxiedConstructor`,
  `reflectionProxyShapes`.
- **Platforms** (Scala.js core, 6a-X): JVM, GraalVM native image without reflection configuration, Scala.js (in the
  support promise), Scala Native (published and linked, no support promise).
- **Performance** (6b): every budget of 14.4 measured; the registry can be initialised at native-image build time as an
  opt-in of the application ([user guide, section 7](docs/guide/user-guide.md#7-native-images-and-jvm-start-up)).
- **The 1.0 freeze** (6c): `ClassRegistry.warnings` (Q-42); the test kit `scala-ee-reflection-testkit` with `Stubs`;
  the plugin's keys, task order, generator options and diagnostic codes are a public contract; Scaladoc on every public
  element; result types as final classes and overloads instead of default arguments, so that 1.x can grow without
  breaking; api and runtime checked to be of one release; a reader that skips what later 1.x writers add; MiMa and
  TASTy-MiMa against the published releases in CI; the user guide, framework-author guide, compatibility matrix and API
  inventory in `docs/guide/`.

### For users of development builds

- The generated-code ABI is 4. Modules generated by builds before the generated proxies (ABI 3 and earlier) are
  rejected with `MetadataAbiException`; rebuild them. Modules of ABI 4 builds load unchanged.
- `ClassKind.JavaAnnotation` is removed: no build ever produced it (Java annotations are not modelled, ADR-022).
- `ScalaEeReflectionPlugin.MainClass` (deprecated) is removed: the generator's entry point is
  `com.anjunar.scalaee.reflection.compiler.Main`.
- Phase 5's `ProxyTesting` was removed with the JDK proxies; `scala-ee-reflection-testkit` replaces it.
- The second compilation pass no longer reports deprecation warnings for generated code that calls deprecated members
  of the application (`-Wconf:cat=deprecation:s` in the pass only, Q-37); the application's own compilation still does.
- The package is `com.anjunar.scalaee.reflection` since the rename of Q-1; the artifacts are `scala-ee-reflection-*`.

Changes of the 1.0 freeze review (docs/phase6/freeze.md, review findings F1 to F11), with the migration:

- **Result classes are final classes, no longer case classes**: `Modifiers`, `MethodModifiers`, `ParameterList`,
  `ModuleInfo`, `SubtypeCandidate`, `SourcePosition`, `TypeInfo.ClassInfo` and the test kit's `RecordedCall`. Their
  accessors, `equals` and `toString` are unchanged, `hashCode` is consistent with `equals` (its values are not those of
  the case classes; nothing should store them); gone are `copy`, `unapply` (constructor patterns) and
  public construction. Replace `case ModuleInfo(id, abi, classes) =>` with `case m: ModuleInfo =>` and `m.id`;
  `case TypeInfo.ClassInfo(s, k, ...) =>` with `case c: TypeInfo.ClassInfo =>`; `call.parameters` instead of
  `case RecordedCall(member, parameters)`. `Modifiers` and `MethodModifiers` are bit sets; a test that built one uses
  `Modifiers.Empty` or a descriptor's own.
- **`TypeInfo` is a sealed abstract class**, no longer an enum: `TypeInfo.ClassInfo` (a final class) and the case
  classes `OpaqueInfo`, `AliasInfo`, `ValueInfo`. A `match` over the four stays exhaustive; `ordinal` and
  `TypeInfo.values`-style enum members are gone.
- **`TypeAlgebra.builtIn` is a lookup**: `TypeAlgebra.builtIn(symbol): Option[TypeInfo]` instead of the map
  (`TypeAlgebra.builtIn.get(s.value)` becomes `TypeAlgebra.builtIn(s)`).
- **No default arguments on evolving entry points**: `ProxyFactory.newProxy(shape, source, interceptors)` and
  `newProxy(shape, source, interceptors, objectMethods)` (positional calls compile unchanged), with the new
  `ProxyOptions` for the options a later release adds; `newTargetless` and `newIntercepted` the same;
  `InterceptorChain.run(member, parameters, interceptors)(terminal)` and the overload with `target`;
  `TypeLookup.of(infos)` and `TypeLookup.of(infos, parameters)`. A call with a named argument `objectMethods = ...` passes it
  positionally or through `ProxyOptions`. `@proxied` keeps its defaults (an annotation).
- **The specification codec is internal**: `SpecCodec`, the specification classes of `Specs.scala` and `TypeFactory`
  moved from `spi` to `internal`. Generated code never called them; code that did (tests of earlier builds) imports
  `com.anjunar.scalaee.reflection.internal.*` or, better, uses the API.
- **One release for api and runtime**: the runtime fails at start-up with a `ReflectionException` naming both
  versions when `scala-ee-reflection-api` is of another release, and the plugin fails the build when the resolved api
  or runtime is not of `reflectionVersion`.
- **A registry initialised at native-image build time** (review finding F9): a registry error fails the image build
  instead of being thrown when the image runs, and the strict property is the build's: a conflict of adopted
  duplicates fails the build unless it sets `-Dcom.anjunar.scalaee.reflection.strict=false`.
- **The sbt plugin's internals** (`GeneratorRunner`, `OutputArchive`, `ReflectionReport`, `PluginInfo`, `FirstRead`) moved to
  `com.anjunar.scalaee.reflection.sbt.internal`, and `reflectionBench` left `autoImport`: neither is public.
- **The test kit** has `Stubs`, hand-built annotations, methods, properties and parameters for tests; implement none of
  the API's traits in a test.
