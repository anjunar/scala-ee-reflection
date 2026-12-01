# AP0-R prototype: a dynamic (Java-reflection) backend behind the SPI, compared with the static backend

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | A second implementation of the generated-code SPI (`ClassMetadata`, `MetadataModule`) that executes through cached Java reflection, selected at build time; parity with the static backend (ABI 2); the members only reflection executes; a persistence-like scenario; a comparison of both backends on functional scope, Persistence, the JVM development build, and run-time cost and memory |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0, JMH 1.37 (sbt-jmh 0.4.8) |
| Branch | `claude/reflection-prototype-15ee32`, cut from `master` at `5de97ca`; commits in section 9 |
| Status | Built and verified on Windows, JVM and native image. CI workflow extended for both backends; it runs once pushed (not run). Measured in three sittings on a machine that other workloads shared (5.1). |

Markers: **[V]** verified in this prototype, with the evidence file named; **[Doc]** taken from documentation or an
earlier report of this repository; **[A]** assumed. Evidence is in [`docs/ap0r/prototype-evidence/`](prototype-evidence/)
(`README.txt` lists every file); `docs/ARCHITECTURE.md`, `docs/ap0/**`, `docs/phase1/**`, `docs/ap0r/prestudy.md`,
`docs/ap0r/decision-rule.md` and `spikes/**` were not changed.

## 1. Result

**The dynamic backend works as a second implementation of the existing SPI.** Without the opt-in it executes exactly
what the static backend executes and refuses the rest with the same reasons: the conformance program, the registry
dumps of the fixture and of the synthetic module and 16,136 differential calls give identical results on the JVM and in
native images, apart from the backend's name **[V]** (section 3). With the opt-in it executes every dynamic-only
category of the brief except defaults (which neither backend has), and both persistence scenarios **[V]** (section 4).
The SPI changes are additive and small (section 2.1). Static builds contain no dynamic code, also in the native image
**[V]**.

### 1.1 The four criteria

| Criterion | Static backend (generated dispatchers, ABI 2) | Dynamic backend (cached Java reflection) |
|---|---|---|
| **1. Functional scope** | 14,132 of the synthetic module's 14,141 members; never private or protected members (ADR-008); refuses opaque types, F-bounded and higher-kinded type parameters and refinements in signatures, top-level definitions ("at first", 10.5, 16.6) **[V]** | The same 14,132 by default (parity). With the opt-in also: opaque types in parameters and results, F-bounded and higher-kinded type parameters, refinements, top-level definitions, and private and protected constructors, properties and methods of classes whose author opts in (`@privateAccess`) **[V]**. Neither backend: inline methods, by-name parameters (the shared model's class token, 4.2), constructors of abstract classes, defaults (no SPI entry point, so "more than 64 defaults" does not arise) |
| **2. Scala EE Persistence** | Hydration through a public primary constructor: yes. Private state: no (needs Q-10's companion-derived route, not built) | Both: (a) public constructor; (b) private constructor and private `var` fields with the author's opt-in, JVM and native image; a private `val` (final field) is read-only, never written, no JVM flag needed **[V]** |
| **3. JVM development build** | Second pass and 1,013 generated sources (49,000 lines), 1,113 generated classes | No second pass, no generated source or class; 1,115 resources. Edit cycle (sbt total, add one `val`, synthetic module): dynamic 8.6 to 11.5 s against static 10.9 to 14.1 s (medians of four measurements in three sittings), **16 to 21 % shorter**; per interleaved pair 0.82 and 0.83 **[V]**; clean build: the backend's own phases 0.5× plain compilation instead of 2.2× **[V]**; one more JAR on the run-time classpath (103 KB) |
| **4. Run time and memory** | Through the SPI 1 to 6 ns per operation on HotSpot and in the image; executable 26.08 MiB, peak working set 14.3 MiB; first invocation in the image 2.2 ms; heap + metaspace of the registry 29.4 MB **[V]** | Through the SPI 6.5 to 15.4 ns on HotSpot (Graal JIT) and about 17 to 24 ns in the image, 2 to 15 times the static backend; through the public API both cost the same (median ratio 1.03 on HotSpot, 1.10 in the image) because the shared descriptor layer costs 12 to 750 ns per call; executable 29.99 MiB (+15 %), peak working set 17.2 MiB (+20 %); first invocation in the image 3.2 ms; heap + metaspace 27.9 MB **[V]** |

### 1.2 Orientation values of `docs/ap0r/decision-rule.md`

| Value | Threshold | Measured | Met |
|---|---|---|---|
| D, edit cycle | dynamic at least 30 % shorter | dynamic **16 to 21 %** shorter (medians of four measurements in three sittings; per interleaved pair 0.82 and 0.83, that is 17 to 18 %): about 2 s, the second pass **[V]** | **no** |
| P1, native executable | static at least 20 % smaller | static 26.08 MiB, dynamic 29.99 MiB: static **13.0 %** smaller; growth per class 11.75 KB against 15.4 KB (13.4 KB without the backend's fixed 1.77 MiB) **[V]** | **no** |
| P2, synthetic bulk workloads | static at least twice the throughput (median over workloads, HotSpot or native) | Through the public API: median ratio **1.03** (HotSpot, Graal JIT) and **1.10** (native image). Through the SPI, the backend alone: **7.3** and **2.8** **[V]** | **no** through the API as it stands; yes for the backends themselves. The API level is decided by the shared descriptor layer (open issue 2), not by the backend |
| P3, a property reflection demonstrably cannot provide | one reproducible case | (i) No reflective invocation at all: the forbidden-API scan proves it for every static artifact and cannot for the dynamic backend, which is reflection by definition **[V]**. (ii) A native image executes described members without any reflection registration: static image 340 registered methods (JDK and Scala internals), dynamic image 14,477; a missing registration is a failure only the native image shows (pre-study 4.5) **[V]**. (iii) Scala.js and Scala Native, decided goals after 1.0, have no `Method.invoke` **[Doc]**, not reproduced here | **yes** (i, ii) |

The rule keeps both backends for users only if D and P hold. P holds through P3; **D does not**. By the rule users get
one backend; the owner has made the thresholds orientation only.

### 1.3 Recommendation

*My assessment, kept apart from the facts above.*

1. **Keep the static backend as the one production backend and the default.** It is the portable path (Scala.js,
   Scala Native), its native image needs no registrations for execution, it is faster where the backend matters, and
   it is smaller and leaner in the image.
2. **Do not introduce the dynamic backend as a development backend.** Its gain is the second pass, about 2.0 to 2.6 s of
   an edit cycle of 11 to 14 s on this machine in its slow state, about 1 s of 8 s in its quiet state; the generator,
   which both backends run, and sbt's fixed costs dominate. The gain does not reach the 30 % of the orientation value in
   any of three sittings, and it is smaller than what the machine's state moved the cycle by (5.1).
3. **Its real argument is capability, not speed.** Of the dynamic-only categories, most are "at first" limits of the
   static renderer rather than of generated code **[A]**: opaque types need only a class token for the underlying type
   (which the dynamic generator already derives from TASTy), F-bounded and higher-kinded parameters and refinements need
   erased casts, top-level definitions need their `$package` path rendered. Closing them in the static backend is
   phase 1 and phase 4 work. **Private and protected members are the one category that needs either reflection or
   Q-10's companion-derived route.** That is a Persistence question: decide Q-10 with this prototype's scenario (b) as
   its test case.
4. **If two backends are wanted anyway**, the form that this prototype supports: static as the default and for
   production; dynamic as an opt-in, JVM and native-image only, selected per application build; parity enforced by the
   differential run in CI on both platforms; the opt-in categories reported by the build as here. The cost is about
   1,900 lines of dynamic-only code (section 6: 1,188 in the generator, 616 in the backend, about 75 in the build), a scoped exception to ADR-007 and G3 (section 7), twice the conformance
   steps in CI, and the 2 to 15 times higher backend cost and 15 % larger image for the applications that choose it.
5. **Independently of the decision, fix the descriptor layer's per-call cost** (open issue 2): it costs 10 to 100
   times the backend itself, allocates 40 to 1,056 bytes per call for both, and until it is fixed no API-level
   comparison of the backends (P2) is informative.

## 2. What was built

| Part | Where | Lines | Content |
|---|---|---|---|
| Backend selection | `project/ReflectionPlugin.scala` | +78 | `reflectionBackend := ReflectionBackend.Static` (default) or `.Dynamic`; `reflectionDynamicExtensions` (opt-in, default `false`); both also from the environment (`SCALA_EE_REFLECTION_BACKEND=dynamic`, `SCALA_EE_REFLECTION_EXTENSIONS=true`) for CI and scripts. With `Dynamic`: the generator gets `--backend dynamic`; `Reflect / compile` returns an empty analysis after running the generator, so the compiler is never invoked; the base JAR receives only the generated resources, never the pass's class directory. The backend name is part of the generator's cache key. |
| Generator, dynamic mode | `reflection-compiler`: `JvmDerivation.scala`, `JvmModel.scala`, `DynamicGenerator.scala`, `ClassFileCheck.java`, extractor additions | +1,190 | Same extraction, same model, same validation as the static backend, so the dispatch indices are the same. Per member the JVM reference derived from TASTy (ported from the pre-study: owner chain, `@targetName` or encoded name, `Symbol.signature` parameters, own erasure for parameterless results and `Array[ValueClass]`), checked against the class file by `ClassFileCheck` (Java, `java.lang.classfile`). Writes the ABI 2 index (byte-identical to the static backend's), per class the ABI 2 specification followed by the JVM binding, the module list, `reachability-metadata.json` and an availability report. |
| Binding format | `reflection-backend-dynamic/.../Binding.scala` | 238 | `anjunar-jvm 1`: its own header, version and end record; ASCII; one record per member (`k`, `g`, `s`, `m`), value-class adapters (`u`, `w`), refusals with reason (`x`), annotation instances (`n`). Shared by generator (writing) and backend (reading). |
| Dynamic backend | `reflection-backend-dynamic/.../DynamicBackend.scala` | 378 | `DynamicModuleSource` (discovery), `DynamicModule` (one per module), `DynamicClassMetadata` (one per described class, the reflective `ClassMetadata`). |
| Extension fixture | `ap0/dynamic-ext`, `ap0/dynamic-ext-app` | 321 | One class per dynamic-only category, persistence entities, the benchmark target; checks program and benchmark main. |
| Differential and measurement programs | `ap0/synthetic-diff` | 174 | `synth.diff.Calls` (every member of the registry), `synth.diff.Memory` (heap and metaspace of the registry). |
| Scripts, CI | `scripts/differential-ap0r.ps1`, `scripts/measure-phase1.ps1`, `.github/workflows/ci.yml` | +294 | |

### 2.1 Changes to the SPI and the bootstrap (all additive)

| Change | Where | Why |
|---|---|---|
| `abstract class MetadataModuleSource { def modules: Array[MetadataModule] }` | `reflection-api`, package `spi` | The dynamic backend has no class per module. Its single `ServiceLoader` provider returns one `MetadataModule` per module it finds in resources. |
| Registry assembly also loads `MetadataModuleSource` providers and merges their modules before sorting, the ABI check and the duplicate check; the runtime names an anchor provider for the new service (`NoMetadataModuleSourceAnchor`) | `reflection-runtime` | Same reason as the F10 anchor: under `--exact-reachability-metadata` `ServiceLoader` fails for a service without any registered service file. |
| `MetadataModule.backend: String = "static"` (overridden by the dynamic module), `ModuleInfo.backend` (default `"static"`) | api | The backend name is the one part of the results allowed to differ; conformance check 07 and the registry dump print it. |
| `anjunar.reflection.annotation.privateAccess` | api | The class author's opt-in for private and protected members (stand-in for Q-10). Read at build time only. |

`ClassMetadata`, the descriptors, the validation and the error model of `reflection-runtime` are unchanged. The
dynamic backend implements exactly the six operations the SPI has today (`construct`, `get`, `set`, `invoke`,
`instance`, `annotationInstance`) plus `encoded` and `classes`.

### 2.2 How the dynamic backend works

**Build.** With `Dynamic`, `reflectionGenerate` runs the same extraction and validation as for `Static` (so both
backends see the same model and the same dispatch indices), then, per class, checks every derived JVM reference with
`ClassFileCheck` against the class directory, the dependency classpath and the JDK, and writes:

| Resource | Content | Synthetic module |
|---|---|---|
| `META-INF/scala-ee-reflection/modules` | the module id; one per JAR, every JAR uses this name | 1 line |
| `META-INF/scala-ee-reflection/<id>/index` | the ABI 2 module index, the text the static module class holds as string constants (3.1) | 82 KB |
| `META-INF/scala-ee-reflection/<id>/<slot>` | the ABI 2 class specification, the same text as in the static metadata class (3.1), then the JVM binding (`anjunar-jvm 1`) | 1,112 files; 1,049 KB specifications, 890 KB bindings |
| `META-INF/native-image/scala-ee-reflection/<id>/reachability-metadata.json` | one `type` entry per class the backend names, one `methods` entry per executable member, `fields` for `MODULE$` and opted-in fields, every resource by its exact name | 1.09 MB: 1,121 types, 14,238 members, 1,113 resources |
| `reflect-diagnostics/<id>-availability.txt` (not packaged) | per member: `both`, `static`, `dynamic`, `neither`, with reasons | |

The binding of `synth.p5.C0534` (`dynamic-sample-resource-com.acme.domain.User.txt` has the fixture's `User`):

```text
anjunar-jvm 1
c synth.p5.C0534 -
t synth.p5.C0534
t long
...
k 0 p (JLjava/lang/String;Lscala/collection/immutable/Map;Lscala/Option;)V
g 0 p m - name ()Ljava/lang/String;
s 0 p m - name_$eq (Ljava/lang/String;)V
...
m 2 p greet (Ljava/lang/String;I)Ljava/lang/String;
n 0 synth.base.Tag (Ljava/lang/String;I)V s c0534 i 534
z 049C8E99
```

**Encoding addition (the brief's question).** None inside ABI 2: the specification and the index are unchanged ABI 2
text, read by the unchanged `SpecCodec`. The JVM binding is a separate text with its own header and version
(`anjunar-jvm 1`), its own end record and checksum, owned by `reflection-backend-dynamic` and shared with the generator.
An ABI 2 reader never reads it; the static backend never writes it. The `x` extension record of ABI 2 was not used: it
would have changed the specification text between backends, and parity is easiest to show when the specification is
byte-identical **[V]**.

**Run time.** `RegistryAssembly` asks `ServiceLoader` for `MetadataModuleSource` providers; the dynamic backend's
`DynamicModuleSource` reads every `META-INF/scala-ee-reflection/modules` through `ClassLoader.getResources` (no
scanning), sorts the ids and refuses an id found twice (the runtime then sorts and checks all modules again, static and
dynamic together). A `DynamicModule` serves the index from its resource; `load(slot)` reads the slot's resource and
returns a `DynamicClassMetadata`. That class implements the SPI as the pre-study's rules require **[V]** for what the
fixtures exercise:

* classes only through `Class.forName(name, false, loader)`: resolution initialises nothing; `MODULE$` is read where a
  direct access would read it (`instance`, default getters of annotation companions);
* members only through `getDeclaredMethod`/`getDeclaredConstructor`/`getDeclaredField` with the binding's name and
  parameter classes on the declaring class, never by enumeration; a resolved method whose result type differs from the
  binding raises `MetadataAbiException` (bridges);
* one plan per dispatch index, resolved on first use and published through an `AtomicReferenceArray`;
* `InvocationTargetException` unwrapped, `IllegalAccessException` and an unexplained `IllegalArgumentException` mapped to
  `MetadataAbiException` (section 3.3 for the explained one);
* value classes unboxed through their accessor and boxed through their constructor; `void` results as `()`;
* `setAccessible(true)` only for members the class file shows as non-public, and those exist in the binding only with
  the author's `@privateAccess` and the build's opt-in; a setter through a `final` field is refused at build time and
  at run time;
* the argument array is passed to `Method.invoke` unchanged unless a value class needs unboxing (checked in the
  bytecode of `invoke`).

## 3. Parity

### 3.1 What "parity by default" means here

Without the opt-in, the dynamic backend gets the static backend's validated model unchanged: the same index entries,
the same specifications, the same dispatch indices, the same reasons; both are written by the same `SpecCodec`, so the
texts are the same as well (checked for `com.acme.domain.User`: the specification in the dynamic resource equals the
string constant of the static golden oracle, 579 characters **[V]**; for the rest it follows from the equal models,
which the registry dumps show, and the deterministic writer **[A]**). A member with index `-1` is refused by the shared runtime before either
backend is called, with the same `NotInvocableException` text. A member with an index that the class file does not
confirm would be refused by the dynamic backend with the reason in the binding (diagnostic R107); none occurred in the
fixture, the synthetic module or the extension fixture at the measured commit.

Per member, the generator writes which backend can execute it (`<module>-availability.txt` next to the diagnostics;
evidence `dynamic-availability-*.txt`): `both`, `static`, `dynamic` (with "refused without the opt-in" or "enabled by
the opt-in") or `neither`, with both reasons.

| Module | Members (constructors, getters, setters, methods) | both | static only | dynamic only | neither |
|---|---|---|---|---|---|
| `ap0-domain` | 11 | 11 | 0 | 0 | 0 |
| `ap0-app` | 5 | 5 | 0 | 0 | 0 |
| synthetic module (1,112 classes) | 14,141 | 14,132 | 0 | 4 (refused without the opt-in) | 5 |
| extension fixture, with the opt-in | 46 | 22 | 0 | 24 (enabled) | 0 |

The synthetic module's four dynamic-only members are the edge cases `Edge.refined` (refinement in a parameter),
`Edge.bounded` (F-bounded), the constructor of `Ranked[T <: Comparable[T]]` and `Ranked.better`; its five
"neither" are two inline or by-name methods (`Edge.twice`, `Edge.lazily`) and three constructors of abstract classes
(`Base`, `Template`, the enum `Color`). **[V]** (`dynamic-availability-*.txt`)

### 3.2 Differential results

`scripts/differential-ap0r.ps1`, both backends in one sbt server, at commit `9197090`; every file in
`docs/ap0r/prototype-evidence/`, summary in `differential-summary.txt`. All rows **[V]**.

| Comparison | Static | Dynamic | Lines that differ | With the backend name masked |
|---|---|---|---|---|
| Conformance main, JVM (10 checks) | 10 passed | 10 passed | 2 (checks 07 and 10 name the backend) | 0 |
| Conformance main, native image (`--exact-reachability-metadata`, no hand-written metadata) | 10 passed | 10 passed | 2 | 0 |
| JVM against native image, same backend | identical | identical | 0 | — |
| Fixture registry dump, JVM (162 lines) | class-section digest `f0208f5a` | `f0208f5a` | 2 (`module` lines: `backend=`) | 0 |
| Fixture registry dump, native image | identical to the JVM | identical to the JVM | 2 | 0 |
| Synthetic registry dump, JVM (61,361 records) | | | 1 (`module` line) | 0 |
| Synthetic registry dump, native image | identical to the JVM | identical to the JVM | 1 | 0 |
| Differential calls over the synthetic module, JVM: 16,136 calls (every constructor, getter, setter, getter after set and method of 1,112 classes), 16,125 results and 11 exceptions | | | 1 (header) | 0 |
| Differential calls, native image | identical to the JVM | identical to the JVM | 1 | 0 |

The 11 exceptions of the differential calls are the same on both backends and both platforms: 9
`NotInvocableException` with the same reasons, 2 `ArgumentTypeException` for a method of a trait and of an abstract
class (no instance to call it on).

**Static, Dynamic, Static in one server** (`SWITCH` lines of `differential-summary.txt`) **[V]**: after each switch the
conformance main passes 10 of 10 with the expected backend in check 07; the `ap0-domain` JAR contains 5 generated
class files and the service entry with Static, none of them and 6 resources with Dynamic, and again the 5 classes and
the service entry with Static. The dynamic build leaves the pass's class directory untouched but never packages it;
the generator removes the other backend's outputs from its own directories on every run; the backend is part of the
generator's cache key, so a switch is never a cache hit of the other backend.

**Every existing check with the static backend** (`log-checks-static.txt`) **[V]**: golden test PASS
(`static-golden-test.txt`), the ten conformance checks on the JVM and in a native image with identical lines, both
forbidden-API scans PASS (now also scanning the dynamic module, section 2), agent trace (three provider resources,
deviation R6), no-module check PASS, unit tests (`reflectionApi/test`, `reflectionRuntime/test`) pass, and
`scripts/verify-incremental.ps1 -FreshCache` gives the result it gives on `master`: every scenario identical to a clean
build except s4b, the known F1 of docs/ap0/report.md (`static-verify-incremental-summary.txt`; run in the measurement
snapshot, because the script writes into `docs/phase1/evidence`).

**The static native executable contains no dynamic backend** **[V]**: the conformance executable of the static build
contains no occurrence of `anjunar.reflection.dynamic` (83 of `anjunar.reflection.runtime`, for comparison; the
dynamic one contains 38), and the dynamic backend is not on its classpath (`ISOLATION` lines). `backendRuntime` in
`build.sbt` adds the backend's JAR to a program's run-time classpath only when `reflectionBackend` is `Dynamic`; the
forbidden-API scan fails any static target that refers to `anjunar.reflection.dynamic`.

### 3.3 Differences found, and their causes

| # | Difference | Cause | State |
|---|---|---|---|
| 1 | The dynamic backend could not read `Ids.UserId`, an object nested in an object, described as a property of `Ids` (R107 in the first build of the extension fixture) | The derivation assumed an accessor method; the back end emits none for an object nested in an object, only the nested class's static `MODULE$` (pre-study 3.3, "object member of an object") | Fixed: such a getter reads `MODULE$` of the nested class; the binding names that class. Now `both` |
| 2 | An argument that passes validation but not the JVM parameter type (possible where the class token is less precise than the erasure, e.g. a union erasing to `CharSequence`) would fail with `IllegalArgumentException` from `Method.invoke`, where the static backend's cast throws `ClassCastException` | `Method.invoke` checks the arguments itself | The backend maps it to a `ClassCastException` with the JVM's wording (`class X cannot be cast to class Y`); the message lacks HotSpot's module suffix. Not reached by the fixtures, so not observed |
| 3 | Stack traces of application exceptions contain `Method.invoke` and accessor frames with the dynamic backend | Reflective call | Inherent; exception class, message and cause are identical (pre-study 3.5 point 4) |
| 4 | `null` for a value-class parameter fails with `NullPointerException` in both backends, but at different places (generated unboxing vs. the accessor call) | Validation accepts `null` for value classes (10.3 rejects it: an existing gap of the runtime) | Not reached by the fixtures; same exception class expected **[A]** |

No other difference: every fixture, synthetic and differential result line is identical once the backend name is
masked.

## 4. Extensions and the persistence scenario

### 4.1 Opt-in

Members only the dynamic backend can execute are executable only when both hold:

1. **The build opts in**: `reflectionDynamicExtensions := true` (or `SCALA_EE_REFLECTION_EXTENSIONS=true`), with the
   dynamic backend selected. Without it the dynamic backend refuses them with the static backend's reason (section 3).
2. **For private and protected members, the class author opts in**: `@anjunar.reflection.annotation.privateAccess` on
   the class. Without the annotation the generator does not describe them at all, with or without the build's opt-in.

The build reports every such member as diagnostic **R106** (info), with the static backend's reason; the availability
report lists each with `dynamic ... enabled by the opt-in`.

### 4.2 The dynamic-only categories

`ap0/dynamic-ext` has one class per category of the brief; `ext.app.Checks` exercises each through the public API.
Evidence: `{static,dynamic,dynamic-optin}-ext-checks-{jvm,native}.txt`; JVM and native lines identical in every
configuration **[V]**.

| Category | Fixture member | Static backend | Dynamic, no opt-in | Dynamic with opt-in (JVM and native image) |
|---|---|---|---|---|
| Opaque type in a parameter | `Accounts.describe(id: Ids.UserId)` | refused: `parameter id: UserId is outside the renderable subset` | refused, same reason | `"user#41"`; an `Integer` argument is refused by validation (`expects long`), not widened |
| Opaque type in the result | `Accounts.next(id: Ids.UserId): Ids.UserId` | refused | refused | `42 (Long)` |
| F-bounded type parameter | `Ranking.max[A <: Comparable[A]](a: A, b: A)` | refused: `type parameter bound Comparable[max()#0] is outside the renderable subset` | refused | `"pear"` |
| Higher-kinded type parameter | `Ranking.sizeOf[F[_] <: Iterable[?]](items: F[Int])` | refused: bound is a type lambda | refused | `3` |
| Top-level definitions | `ext.shout`, `ext.answer` in `TopLevel.scala` | not described (`UnknownTypeException`) | not described | `"HELLO!"`, `42` through `ext.TopLevel$package` |
| Private constructor, private `var` | `Vault private (private var secret, val owner)` | not described | not described | constructed; `secret` read, written, read |
| Private secondary constructor | `private def this()` | not described | not described | constructed |
| Private method, protected member | `reveal(times)`, `protected def hint` | not described | not described | `"open-bobopen-bob"`, `"o"` |
| Private `val` (final field) | `private val created` | not described | not described | read `7`; not writable, `set` raises `ReadOnlyPropertyException` |
| More than 64 default parameters | none | — | — | **not built**: the SPI has no entry point for defaults in either backend (`…WithDefaults` of 10.1 is phase 1 work, architecture 10.1 **[Doc]**), so the 64-parameter limit of the static bit mask does not arise yet. With all arguments given, a method with many defaulted parameters is an ordinary method for both backends **[A]** |

The synthetic module's edge cases give four more, with the opt-in (`dynamic-optin-synthetic-calls-jvm.txt`):
`Edge.refined(x: Shape { def extra: Int })` (refinement), `Edge.bounded[A <: Comparable[A]]`, the constructor of
`Ranked[T <: Comparable[T]]` and `Ranked.better(other: T)`.

Categories that stay **neither**: inline methods (absent from the class file), constructors of abstract classes, and
by-name parameters. For by-name, the shared model is the obstacle, not reflection: the parameter's class token is the
value's class (`int` for `=> Int`), so validation accepts the value and rejects the `Function0` that 10.3 says the
caller passes; executing it would need the model to carry `scala.Function0` for by-name parameters.

### 4.3 Persistence-like scenario

Rows as a JDBC driver delivers them: arrays of boxed column values (`Long`, `String`, `Double`, `Boolean`).

* **(a) Public primary constructor** (`final class Order(val id: Long, val customer: String, val amount: Double, val
  paid: Boolean)`), `Constructor.newInstance(row*)` per row: runs with the static backend, the dynamic backend and the
  dynamic backend with the opt-in, with identical results (sum of 1,000 amounts 249,750.0) on the JVM and in the native
  image **[V]**. Throughput: section 5.5.
* **(b) Private constructor and private `var` fields** (`OrderRecord private ()` with `private var id, customer,
  amount, paid` and `private val version`), the way an ORM hydrates an entity whose author keeps its state private:
  dynamic backend with `@privateAccess` and the opt-in only, JVM and native image **[V]**. Per row one constructor call
  and four `setAny` calls through the field; the result is checked through a public property (`total`). The private
  `val version` is a `final` field: the generator binds no setter for it (a setter through a final field is refused at
  build time) and the backend refuses at run time as well; the API reports `isWritable = false` and `set` raises
  `ReadOnlyPropertyException` **[V]**. No final field is ever written, so JEP 500's restrictions on final-field
  mutation do not apply; the runs used no JVM flag **[V]** (JDK 25; JDK 26 not tried).
* With the static backend, scenario (b) is not possible: the class has no public constructor and no public state
  (ADR-008). What Persistence would need for (b) there is Q-10's companion-derived route, not built.

## 5. Measurements

### 5.1 Conditions and method

* **Snapshot.** Both backends from one detached worktree in the session's scratch directory, so that nothing in the
  working checkout could touch a running build. Sitting 1 at `354bdb9` (static 14:43 to 15:07, dynamic 15:07 to
  15:20); sitting 2 at `0669524` (static 15:22 to 15:42, dynamic 15:42 to 15:56; `0669524` differs from `354bdb9` only
  in `build.sbt`, the JAR classpath of `Jmh/run`, and in a parameter of the script); sitting 3, the interleaved edit
  cycle, at `0669524` (15:56 to 16:20). Everything by `scripts/measure-phase1.ps1 -Backend static|dynamic` (the ABI 2 script, extended,
  method of docs/phase1/abi2.md 6) and `scripts/measure-edit-interleaved.ps1`: a freshly started sbt server with a
  private, empty action cache; one warm-up build; one discarded cold clean build and five measured ones, each a state
  never built before; five edits that each add a `val` with a random name to `C0500`; medians with range. "sbt total"
  is sbt's own `Total time` of the command, the measure of decision rule D.
* **Native.** `ap0Synthetic/measureNative` as in docs/phase1/abi2.md 6: three executables of `synth.Main` built with
  `-J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces`, one at a time: with metadata; without
  metadata (module JAR replaced by its class directory); without metadata but with every member the dispatchers call
  reachable (`synth.reach.Main`). Five runs of each and five cold JVM processes with and without metadata. For the
  dynamic backend "with metadata" means its resources and registrations; the reachable executable is the same program
  for both backends. Peak working set of each executable: five runs, `GetProcessMemoryInfo` on the process handle
  after exit.
* **Calls.** HotSpot: JMH (`ap0/jmh`), Graal JIT (Oracle GraalVM's default) and C2 (`-XX:-UseJVMCICompiler`), one
  fork, 5 × 1 s warm-up and 5 × 1 s measurement, `-prof gc` (`jmh-*.txt`). Native image: `ext.app.Bench`, timed loops
  as in the pre-study (rounds of at least 100 ms, 5 warm-up, 9 measured, median and range; the loop calls each workload
  through a `Function0`, which costs about 7 ns in the image and about 13 ns on HotSpot, visible in the `direct` rows).
  Three levels per workload: `direct` (the compiled call), `descriptor` (the public API: validation in
  `reflection-runtime`, then the backend), `spi` (the backend alone: the class's `ClassMetadata`, found through the SPI
  as the runtime finds it, called with prepared arguments).
* **Memory.** `synth.diff.Memory` on HotSpot with `-XX:+UseSerialGC -Xmx1g`: used heap and metaspace after full
  collections before the registry exists, after bootstrap, and after materialising all 1,112 descriptors and
  executing one member of each class (its primary constructor or object instance).
* **Load.** Not quiet. A foreign project's test suite (`com.anjunar.stack.adventure`, not this repository) ran
  repeatedly during all three sittings; `load-timeline.txt` samples the CPU load (4 to 20 % on average per ten
  minutes, 28 CPUs) and those processes every 10 s from 14:51 to 16:20; every run's process list is in its
  `load-*.txt`. A second, larger effect: after the first builds of each sbt server, the build slowed down by about a
  factor of two, for both backends (plain compilation of the edited file 0.8 s in the first edit, 1.8 s in the
  following ones; the generator alone 1.2 s, then 2.5 to 3 s; the generator benchmark 3.6 to 3.9 s warm against 1.36 s
  in docs/phase1/abi2.md). Sitting 3 therefore interleaves the backends pair by pair, so that the state affects both
  alike, records the server's GC, and repeats with a 3 GiB heap: the slow state stayed, so it is not heap pressure;
  its cause was not found. JMH runs in forked JVMs outside the sbt server; their `direct` rows show the machine's state
  per run.

### 5.2 Build (synthetic module, 1,112 described classes)

**Edit of one class** (add a `val` to `C0500`, `ap0Synthetic/compile`), medians of five:

| Sitting | Static: sbt total | Dynamic: sbt total | Dynamic shorter by | Static: plain / generator task / second pass | Dynamic: plain / generator task (of which class-file check) |
|---|---|---|---|---|---|
| 1, one backend after the other | 13,125 (8,152 to 13,359) | 11,040 (10,814 to 11,434) | 15.9 % | 1,823 / 3,592 / 2,013 | 1,827 / 3,991 (190) |
| 2, one backend after the other | 10,906 (8,669 to 13,927) | 8,626 (7,770 to 9,146) | 20.9 % | 1,152 / 3,205 / 2,053 | 1,458 / 2,083 (98) |
| 3, interleaved pairs, 1 GiB server | 13,602 (12,949 to 14,590) | 10,982 (10,670 to 11,337) | 19.3 %; per pair 0.82 (0.75 to 0.84) | 1,839 / 4,293 / 2,001 | 1,793 / 3,984 |
| 3, interleaved pairs, 3 GiB server | 14,104 (12,781 to 15,789) | 11,457 (10,632 to 32,541) | 18.8 %; per pair 0.83 (0.76 to 0.86, one outlier 2.31) | 1,834 / 4,017 / 1,983 | 1,912 / 4,156 |

ms, medians of five, range in parentheses **[V]** (`measure-*/summary.txt`, `measure-edit-interleaved-*/summary.txt`).
The difference is the second pass (1.9 to 2.1 s), less the dynamic generator's extra 0.1 to 0.4 s (class-file check,
more files). In the machine's quiet state (the first edit of sitting 1: sbt total 8,152 ms, second pass 911 ms; ABI 2
in docs/phase1/abi2.md: 7.9 to 8.0 s, second pass 0.9 s) every phase is about half as long, so the expected difference
is about 0.8 to 0.9 s, 10 to 12 % **[A]**; the dynamic backend was not measured in that state. The slow state (plain compilation of one file 1.8 s instead
of 0.8 s, the generator 2.5 to 3 s instead of 1.2 s) set in after the first builds of each server and was the same
for both backends; a 3 GiB heap did not remove it (the server's GC paused 11 to 14 s in about 10 minutes either way,
`sbt-server-gc.txt`), so it is not heap pressure; its cause was not found.

**Clean build**, medians of five, ms:

| | Sitting 1 static | Sitting 1 dynamic | Sitting 2 static | Sitting 2 dynamic |
|---|---|---|---|---|
| Plain compilation (`Compile / compileIncremental`) | 11,775 | 19,615 | 16,750 | 14,379 |
| Generator task (`Reflect / reflectionGenerate`) | 9,005 | 10,127 | 14,251 | 8,190 |
| of which the generator itself | 2,387 | 4,941 | 3,980 | 3,240 |
| of which the class-file check | — | 323 | — | 256 |
| of which sbt declaring the outputs (action cache) | 6,442 | 4,617 | 8,992 | 4,434 |
| Second pass (`Reflect / compileIncremental`) | 15,973 | 0 (does not run) | 26,381 | 0 |
| (generator + second pass) / plain compilation | 2.16 | 0.50 | 2.24 | 0.50 |
| sbt total | 41,770 | 35,525 | 62,455 | 26,402 |

Ranges in `measure*-*/summary.txt`; plain compilation, the same work for both backends, varied between 10.8 and 22.8 s,
which shows how much the machine's state moved the totals; the backend-specific phases are the comparable part
**[V]**. The dynamic generator writes 1,115 resources where the static one writes 1,014 sources, so sbt's storing of
the outputs in the action cache (P1-F3 of docs/phase1/abi2.md) costs about 4.5 s instead of 6.4 to 9.0 s. The
class-file check adds 0.2 to 0.4 s to a clean build and 0.1 to 0.2 s to an edit.

**Generated output and JARs** **[V]** (`measure-*/summary.txt`, `jars.txt`):

| | Static | Dynamic |
|---|---|---|
| Generated sources | 1,013 files, 48,999 lines, 4.75 MB (44.1 lines per class) | none |
| Generated class files and TASTy | 1,113 class files, 5.60 MB (5,036 bytes per class); TASTy 6.19 MB | none |
| Generated resources | 1 service file | 1,115 files, 3.11 MB: specifications 1.05 MB, bindings 0.89 MB, index 0.08 MB, `reachability-metadata.json` 1.09 MB |
| `ap0-synthetic` JAR | 9,925,596 bytes, 4,378 entries | 4,871,449 bytes, 3,266 entries |
| Framework JARs a program needs | `reflection-api` 397,957 + `reflection-runtime` 95,801 bytes | the same + `reflection-backend-dynamic` 102,792 bytes |

### 5.3 Native image (synthetic module, `synth.Main`)

Sitting 1, one build each, five runs each **[V]** (`measure-*/native.txt`, `native-image-*.txt`):

| | Static | Dynamic |
|---|---|---|
| Executable with metadata | **27,344,896 bytes (26.08 MiB)** | **31,449,088 bytes (29.99 MiB)** |
| without metadata (same program, module as class directory) | 14,274,560 (13.61 MiB) | 16,130,048 (15.38 MiB); includes the dynamic backend itself, which the runtime finds through its source: +1.77 MiB |
| without metadata, application reachable (`synth.reach.Main`, the same program for both) | 22,908,928 (21.85 MiB) | 22,921,216 (21.86 MiB) |
| Growth with metadata over the static backend's executable without metadata | 12.46 MiB, **11.75 KB per class** | 16.38 MiB, **15.4 KB per class**; 13.4 KB per class without the backend's fixed 1.77 MiB |
| of which application code made reachable (reachable − without) | 8.23 MiB (7.8 KB per class) | 8.25 MiB (the same) |
| of which metadata (with − reachable) | 4.23 MiB (3.9 KB per class): dispatch code and specifications | 8.13 MiB: 1.77 MiB backend, 6.36 MiB (5.9 KB per class) resources and reflection metadata |
| Code area / image heap, with metadata | 13.86 / 11.50 MiB | 14.53 / 14.69 MiB (2.11 MiB embedded resources) |
| Registered for reflection | 93 types, 340 methods (JDK and Scala internals) | 1,214 types, 159 fields, 14,477 methods |
| Image build with metadata: time, builder peak RSS | 73.2 s, 2.57 GiB | 56.6 s, 2.54 GiB |
| without metadata; reachable | 46.7 s, 1.86 GiB; 61.9 s, 3.02 GiB | 41.2 s, 2.09 GiB; 54.2 s, 2.68 GiB |
| Peak working set of a run, with metadata | **14.31 MiB** (14.30 to 14.32) | **17.19 MiB** (17.18 to 17.20) |
| without metadata; reachable | 12.15; 12.21 MiB | 13.34; 12.18 MiB |

The static executable is **13.0 %** smaller than the dynamic one. The static backend's growth matches ABI 2 exactly
(26.09 MiB and 11.8 KB per class in docs/phase1/abi2.md 7.4); the dynamic backend's is about a third less than the
pre-study's verbose spike format (23.9 MiB growth for 1,104 classes, 22.2 KiB per class), because it carries the ABI 2
encoding plus a binding instead of the spike's display text **[V]**. Image build times varied by 10 to 15 s between
otherwise equal builds on this machine; they are not a difference between the backends.

### 5.4 Start-up (synthetic module)

From the first line of `main`, five cold processes each, medians in ms **[V]** (`measure-*/native.txt`):

| | Static, JVM | Dynamic, JVM | Static, native | Dynamic, native |
|---|---|---|---|---|
| Registry bootstrap (1,112 classes) | 112.1 (105.9 to 132.6) | 103.4 (99.6 to 105.0) | 1.95 (1.82 to 11.75) | 2.48 (2.40 to 2.65) |
| First descriptor with members (`C0500`) | 144.3 | 133.2 | 2.05 | 2.93 |
| First invocation (construct `C0500`, call `greet(String, Int)`) | 153.6 | 147.9 | 2.21 | 3.16 |
| Same program without metadata: registry bootstrap | 104.4 | 80.6 | 1.13 | 1.57 |

On the JVM the two backends are within the noise of each other; the dynamic backend reads one resource for the index
and one per class, the static one loads the module class and one generated class per described class. In the native
image the dynamic backend adds 0.5 ms to the bootstrap (the source provider, `getResources`, reading the index
resource), 0.9 ms to the first descriptor and 1.0 ms to the first invocation (resource read, binding decoded, members
looked up).

### 5.5 Throughput and allocation, warm

ns per operation; HotSpot rows from JMH (`measure2-*/jmh-*.txt`), ± is JMH's 99.9 % error; native rows from the timed
loops (`measure-*/calls-bench.txt`), which include about 7 ns of loop overhead **[V]**.

**HotSpot, Graal JIT, sitting 2** (direct calls equal in both runs, so the runs are comparable):

| Workload | direct | static SPI | dynamic SPI | static descriptor | dynamic descriptor | dynamic / static, SPI | dynamic / static, descriptor |
|---|---|---|---|---|---|---|---|
| construct `Target(Int, String)` | 3.4 | 3.6 | 6.5 | 190.4 | 209.1 | 1.8 | 1.10 |
| get `name` | 0.6 / 0.3 | 1.1 | 10.2 ± 9.1 | 13.8 | 11.6 | 9.2 | 0.84 |
| set `name` | 0.9 / 1.4 | 1.0 | 15.4 | 14.3 | 42.0 | 14.9 | 2.93 |
| invoke `zero()` | 0.6 | 1.1 | 14.5 | 19.3 | 27.0 | 13.8 | 1.40 |
| invoke `one(Int)` | 0.7 | 1.7 | 12.3 | 101.5 | 104.5 | 7.3 | 1.03 |
| invoke `four(Int, Int, Int, Int)` | 0.7 | 3.1 | 14.7 | 326.9 | 322.4 | 4.8 | 0.99 |
| (a) hydrate `Order` from a row | 5.6 / 5.8 | 5.9 | 14.0 | 348.7 | 347.7 | 2.4 | 1.00 |
| **median** | | | | | | **7.3** | **1.03** |

Allocation per operation (JMH `gc.alloc.rate.norm`): through the SPI both backends allocate only what the call itself
allocates (24 B for a `Target`, 40 B for an `Order`), except the dynamic setter (24 B, its one-element argument array).
Through the descriptor API both allocate 40 to 1,056 B per operation, the same amounts for both backends: the
descriptor layer's argument `Seq`, its copied array and the message text it builds on every call (section 8, open issue 2).

**HotSpot, C2, sitting 2** (the runs were not in the same machine state: the static run's direct calls took 0.31 to
0.39 ns, the dynamic run's 0.60 to 0.73 ns): SPI static 0.6 to 3.9 ns, dynamic 12.4 to 14.7 ns; descriptor static 11.0
to 195.2 ns, dynamic 31.4 to 393.2 ns (`measure2-*/jmh-c2.txt`). Sitting 1 has static C2 and Graal runs only (the
dynamic JMH run of sitting 1 failed at setup, section 9); its static numbers agree with sitting 2 within the machine's
variation.

**Native image, sitting 1** (direct rows equal in both runs):

| Workload | direct | static SPI | dynamic SPI | static descriptor | dynamic descriptor | dynamic / static, SPI | dynamic / static, descriptor |
|---|---|---|---|---|---|---|---|
| construct | 5.9 / 5.1 | 11.5 | 25.5 | 222.3 | 230.4 | 2.2 | 1.04 |
| get | 6.9 / 7.0 | 9.3 | 27.2 | 66.4 | 85.1 | 2.9 | 1.28 |
| set | 2.4 / 2.4 | 4.5 | 23.8 | 132.7 | 147.1 | 5.3 | 1.11 |
| invoke 0 | 7.3 / 7.4 | 10.3 | 28.3 | 62.4 | 81.5 | 2.8 | 1.31 |
| invoke 1 | 7.4 / 7.4 | 10.7 | 29.4 | 198.4 | 217.7 | 2.8 | 1.10 |
| invoke 4 | 7.3 / 7.4 | 13.6 | 31.0 | 666.4 | 690.1 | 2.3 | 1.04 |
| (a) hydrate | 12.1 / 12.2 | 13.3 | 26.9 | 747.3 | 750.4 | 2.0 | 1.00 |
| **median** | | | | | | **2.8** | **1.10** |

With the loop overhead (the `direct` invoke rows, about 7.3 ns) subtracted, the backend alone costs about 1 to 6 ns
statically and 17 to 24 ns reflectively in the native image; `Method.invoke` alone costs 13 to 15 ns there
(pre-study 7.1).

**Persistence workload (a) as throughput**, rows per second through the public API: HotSpot Graal 2.9 million for both
backends (348 ns per row); native image 1.3 million for both (747 and 750 ns). Through the SPI: 170 and 71 million
per second on HotSpot (5.9 and 14.0 ns), 75 and 37 million in the native image (13.3 and 26.9 ns with the loop) **[V]**.

**Proxies** are out of scope (no `newProxyInstance` in the dynamic backend). For orientation **[Doc]**: AP0-P measured
the framework proxy of the static design at 7.2 ns (Graal JIT), 11.0 ns (C2) and 10.0 ns (native image) per proxied
call without interceptors (docs/ap0/proxy-poc.md, architecture 11.8); the pre-study showed a handler that calls
`method.invoke(target, args)` working in a native image with the proxy shape entry as its only registration (point 9),
and measured `Method.invoke` from a cached `Method` at 6 to 11 ns on HotSpot and 13 to 15 ns in the native image.

### 5.6 Memory

**Retained by the registry, HotSpot** (sitting 1, `measure-*/memory.txt`) **[V]**: 1,112 classes, 12,140 members
materialised, 1,106 classes with one member executed (the other six are traits and abstract classes):

| | Static | Dynamic |
|---|---|---|
| Heap after bootstrap | 1,028 KiB | 968 KiB |
| Heap after materialisation | 9,826 KiB (8.8 KiB per class) | 14,955 KiB (13.4 KiB per class) |
| Metaspace after materialisation | 19,611 KiB (17.6 KiB per class) | 12,990 KiB (11.7 KiB per class) |
| Heap and metaspace | 29,437 KiB (26.5 KiB per class) | 27,945 KiB (25.1 KiB per class) |
| Classes loaded | 2,613 | 1,617 |

The static backend's metadata is code: one generated class per described class (1,113 more classes loaded) in
metaspace. The dynamic backend's is data in the heap: the decoded bindings, the `Method`, `Constructor` and `Field`
objects and their plans; HotSpot's reflection accessors (method-handle based since JEP 416) are hidden classes for the
members actually called. Both end at about the same total.

**Native executables** (5.3): peak working set 14.31 MiB static, 17.19 MiB dynamic, for the same program and the same
work.

## 6. Maintenance cost

Lines of Scala and Java, comments included, at the measured commit **[V]** (`wc -l`):

| Area | Shared by both backends | Static only | Dynamic only |
|---|---|---|---|
| Generator (`reflection-compiler`) | 867: extraction (368 of the 433 lines of the extractor), model (70), validation and orchestration (`Generator.scala`, 250), command line (87), report (92); the codec in `reflection-api` (1,008) | 448: `Emitter` (241), `Renderer` (207; the validation also uses it to decide what the static backend can render) | 1,188: `JvmDerivation` (345), `JvmModel` (191), `DynamicGenerator` (427), `ClassFileCheck.java` (160), extractor additions (65) |
| Run time | `reflection-api` and `reflection-runtime`: descriptors, validation, registry, error model (506 lines in the runtime, 18 of them for module sources) | none hand-written; the generated code: 44 lines per class, 49,000 lines for the synthetic module (docs/phase1/abi2.md) | `reflection-backend-dynamic`: 616 (backend 378, binding codec 238, shared with the generator) |
| Build (`project/`) | 386-line plugin minus the parts on the right; `ForbiddenApiScan` | second pass: `Reflect` configuration wiring, analysis on the classpath, trigger, packaging of the pass (about 60 lines) | backend setting, generator options, skipped pass, resource packaging (about 40 lines); scan rules for the backend module (35) |
| Tests and checks | conformance main, registry dump, differential calls, memory, synthetic main, CI steps | golden test (`Ap0Golden`, 160, plus the committed oracle), scan of generated classes, agent trace | extension fixture (66) and checks (149), binding codec suite, dynamic CI steps |

**Shared, by construction.** Extraction, the model, validation, the index and specification codec, the descriptors,
validation and error model of the runtime, the registry, the conformance and differential programs. The dynamic
backend reuses the static backend's validation to decide what is executable without the opt-in; parity therefore
depends on one implementation, not two.

**What a change costs in each backend [A, from this prototype's code]:**

| Change | Static backend | Dynamic backend | Both |
|---|---|---|---|
| A new SPI operation (for example `update` through `copy`, `invokeWithDefaults`, `newArray`) | Emitter cases per member, rendering rules, a dispatch method in every generated class (class-file bytes, second-pass typing time, native code per class; docs/phase1/abi2.md 7.4 measured about 2.3 KB of machine code per class for the existing four) | A binding record or a use of an existing one (the `copy` and default getters are ordinary methods), resolution and execution in `DynamicClassMetadata`, registrations for the extra members (native size per member, not per class), a class-file check rule | the SPI method with its default, the descriptor API, validation, conformance and differential checks |
| A new member category | Renderability: source text and class literal for the type form; sometimes a helper (as `ByNameCall` for by-name) | A JVM derivation rule, its class-file check, adapters where the representation differs (value classes) | extraction into the model, the availability rule, fixture cases |
| A new Scala version | Generated source must still compile: checked by the second pass | The back-end conventions of the pre-study (3.2) must still hold: checked by the class-file check, which turns a changed convention into "not executable" at build time | the extractor's use of `Quotes` |
| Parity itself | — | — | the differential run (registry dumps, 16,136 calls) per change, in CI on both platforms and both operating systems, doubling the conformance steps (CI: four more steps) |

## 7. Deviations from the architecture document

All apply to builds with the dynamic backend only; a build with the static backend keeps every rule of draft 0.6, which
the checks of section 3 confirm.

| # | Document | Dynamic backend, as built | Marker |
|---|---|---|---|
| R1 | ADR-007, G3: no reflective invocation, `Class.forName` and `getDeclared…` forbidden everywhere | Allowed in the module `reflection-backend-dynamic` only, and there only: `Method.invoke`, `Constructor.newInstance`, `Field.get`/`set`, `setAccessible`, the three-argument `Class.forName`, `getDeclaredMethod`/`Constructor`/`Field`, `ClassLoader.getResources`/`getResourceAsStream`. Still forbidden there: enumeration of members, the one-argument `Class.forName`, `MethodHandles` lookups, `java.lang.reflect.Array` and `Proxy`, file system and JAR access. The scan (13.5) enforces exactly this, and fails any other target that refers to `anjunar.reflection.dynamic` | [V] |
| R2 | 13.1 rule 4 (no resources at run time), rule 5 (no class loading by name) | The index, the class specifications and the bindings are resources; the backend loads classes by name, never initialising them | [V] |
| R3 | ADR-005: `ServiceLoader` for `MetadataModule` and `ReflectionProvider` | A third provider type, `MetadataModuleSource`, with an anchor in the runtime; the dynamic backend finds its modules through `ClassLoader.getResources` of one well-known name | [V] |
| R4 | ADR-008, 10.6: private and protected members never executed | With the class author's `@privateAccess` and the build's opt-in, the dynamic backend executes them through `setAccessible`; final fields are never written | [V] |
| R5 | 9.1: top-level definition wrappers not described | Described for the dynamic backend with the opt-in | [V] |
| R6 | 13.5 JVM row: the agent records only the `ServiceLoader` resources of the two provider types | Three provider types (R3). For the static backend unchanged otherwise | [V] |
| R7 | 3.2: generated access type-checked by the compiler | For the dynamic backend the class file is the oracle (rule 1 of the pre-study), as the pre-study described | [V] |
| R8 | 7.2: the descriptor API has no visibility | Private and protected members described with the opt-in appear in `constructors`, `properties` and `methods` like public ones; nothing in the API tells them apart | [V], open issue |
| R9 | 10.3: the run-time class of an opaque-type parameter is `Object` | For members executable only by the dynamic backend, a parameter whose class token is `Object` while the JVM parameter is narrower gets the JVM class as its token (an opaque `Long` validates as `long`, so `Integer` is refused instead of widened by `Method.invoke`) | [V] |

## 8. Open issues

1. **Linux.** Everything ran on Windows 11; the extended CI workflow runs both backends on `ubuntu-latest` and
   `windows-latest` once pushed. Not run.
2. **The descriptor layer dominates the cost of a call through the public API**, for both backends: `invoke`,
   `newInstance` and `get` build the member's signature text on every call (`signature(...)` in
   `reflection-runtime/.../Descriptors.scala`), plus the varargs `Seq` and the copied argument array. Measured as the
   difference between the descriptor and the SPI rows of 5.5. Not changed here (the brief keeps the layer above the
   SPI as it is); it decides the API-level ratio of P2 and should be fixed for both backends before P2 is judged at the
   API level.
3. **Defaults** (`…WithDefaults`, and with them "more than 64 default parameters") are not in the SPI of either backend.
4. **By-name parameters** stay "neither": the model gives a by-name parameter the class token of its value, not of
   `Function0` (4.2). Both backends need that model change first.
5. **Visibility in the API.** Private and protected members described with the opt-in are indistinguishable from
   public ones (deviation R8). A real implementation needs `Member.visibility` or a separate accessor.
6. **Binding size.** The JVM binding adds about 800 bytes per class of ASCII text to the 940 bytes of the ABI 2
   specification (synthetic module: 890 KB against 1,049 KB). Most of it repeats names and descriptors the
   specification implies; a compact form (descriptors only where they differ from the erasure the specification
   implies) is possible and was not tried.
7. **Named modules and JEP 500 on JDK 26** (pre-study 9.3, 9.4): not tested; all classes were on the class path.
8. **Generic value classes, opaque types over value classes, `Array[ValueClass]` results**: the adapters exist but the
   fixtures exercise only primitives and references at the JVM boundary; the pre-study's corpus covered them, this
   prototype's fixtures do not.
9. **Annotation instances with class literals or of annotation classes in other modules**: supported by the binding
   (`y` literals, default getters on the companion); only the fixtures' `@Entity` and `@Tag` were executed.
10. **Proxies and interceptors**: out of scope. The dynamic backend does not implement `newProxyInstance`; for its
    cost see the pre-study, point 9 (handler with `Method.invoke`), and docs/ap0/proxy-poc.md.
11. **Packaging the backend as a dependency.** In this build, `backendOn` in `build.sbt` adds the dynamic backend's
    JAR to a program's run-time classpaths (both: `fullClasspath`, and the JAR classpath that sbt 2's `run` and
    `Jmh/run` use, which the first dynamic JMH run missed). The published plugin should add `reflection-backend-dynamic`
    as a run-time library dependency when the backend is `Dynamic`, as 12.2 plans for `reflection-runtime`.
12. **The slow state of the build on this machine** (5.1): after the first builds of a server, every build phase took
    about twice as long, for both backends and with 1 or 3 GiB of server heap. The backends were compared within the
    same state (interleaved pairs); absolute times on a quiet machine are the first edit of sitting 1 and
    docs/phase1/abi2.md. Not explained; a quiet machine or Linux CI should repeat the edit cycle.
13. **Measurements on Linux** and with an AOT cache (JEP 483) on the JVM: not done.

## 9. Commits, evidence, reproduction

| Commit | Content |
|---|---|
| `5981edf` | Milestone 1: SPI additions, runtime module sources, dynamic backend, generator dynamic mode with the class-file check, backend selection in the plugin |
| `c489997` | Milestone 2: opt-in members (top-level, private and protected), nested objects through `MODULE$`, extension fixture, differential and memory programs |
| `c25e50c` | Milestone 3: isolation in the forbidden-API scan; no `ClassTag` arrays in the backend |
| `5a8755e` | Differential script, measurement script for both backends, CI for both backends |
| `9197090` | JMH benchmark with SPI-level workloads, binding codec suite, one call per line in the differential output |
| `354bdb9` | Differential evidence (snapshot of sitting 1) |
| `0669524` | Dynamic backend also on the JAR classpath of `run`/`Jmh/run`: the first dynamic JMH run (sitting 1) found no dynamic backend in its forked JVMs and stopped at setup with an empty registry; nothing else changed (snapshot of sittings 2 and 3) |
| `7e8c360` | Measurement evidence of sittings 1 to 3, interleaved edit-cycle script |
| the commit that adds this file | This report |

Not pushed, not merged; `publishLocal` was not run.

**Reproduce** (PowerShell in the project root; the thin client does not start from Git Bash on this machine):

```powershell
scripts/differential-ap0r.ps1                                            # section 3, evidence into docs/ap0r/prototype-evidence
sbt --client "set ThisBuild / reflectionBackend := ReflectionBackend.Dynamic; set ThisBuild / reflectionDynamicExtensions := true; ap0DynamicExtApp/extChecks"
scripts/measure-phase1.ps1 -Tag ap0r-dynamic -Root <snapshot> -Backend dynamic -Parts clean,edit,static,jars,native,rss,bench,jmh,calls,memory -Evidence <dir>
scripts/measure-edit-interleaved.ps1 -Root <snapshot> -Evidence <dir> [-SbtHeap 3g]
```

From Git Bash or CI: `SCALA_EE_REFLECTION_BACKEND=dynamic sbt --server -batch ap0Native/nativeCompare` (and
`SCALA_EE_REFLECTION_EXTENSIONS=true` for the opt-in).
