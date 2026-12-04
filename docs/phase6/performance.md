# Phase 6b: performance and native optimisation

| | |
|---|---|
| Date | 2026-12-04 |
| Scope | Session 6b of phase 6 (row "6b" of 18, criteria of 19): every benchmark of 14.4, megamorphic call sites, the JVM registry bootstrap on a quiet machine (open point 7 of 6a-T), the type-document decode on the first `typeInfo` (11.3 point 4 of the phase-4 report); the proxy handler (11.8, decision (4) of 11.7, 8(b) of phase 5); the alternatives of 10.8 and a recommendation for 16.5; build-time initialisation (13.4, CDI RR-14); the native-image notes of 13.2; Q-2, CDI RR-5 and Q-39 |
| Environment | Windows 11 Pro, Intel i7-14700KF (28 logical CPUs), 32 GiB, shared with other sessions; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the static set) |
| Branch | `claude/phase6b-performance-d8816b`, cut from `master` at `a5ecf08` (ABI 4); commits in section 13 |
| Status | **TBD** |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/performance/`](evidence/performance/) as `.txt`
files. `docs/ARCHITECTURE.md`, every earlier report and its evidence, `spikes/**` and the other repositories were not
changed. Nothing was merged into `master`; only this branch was pushed. `publishLocal` ran only into a scratch Ivy home.
Every decision below was taken as recommended, by the owner's instruction of 2026-12-03 ("nimm bei jeder Entscheidung
deine eigene Empfehlung und frag nicht nach"); each names the alternative it rejects.

**ABI.** No ABI version changed, no format changed, the SPI is unchanged. The runtime's invocation context (section 3.1)
is internal; the generated code is unchanged.

## 6. The native-image notes of 13.2

Both notes come from GraalVM 25.3.4.1 on Windows itself, not from the framework, the generated code or the Scala
library **[V]** (`native-image-notes.txt`).

**"Binary includes Java deserialization."** The security report of a native image of a Java hello world
(`System.out.println`, no option at all) says it, as do the same program under each option set the repository's builds
use (`--exact-reachability-metadata`, `-H:+ReportExceptionStackTraces`, both, `--verbose`) and a Scala hello world with
the Scala library. The JDK's own reachable code makes it; nothing in the framework serialises. Nothing to change.

**"The build process encountered 2 warnings."** Every build of this GraalVM ends with it, including the Java hello world
without options, and no output shows a warning, neither redirected to files nor on an interactive console. The builder
reports the sum of its own warnings, each printed when it occurs, and a count the driver hands it as the builder option
`-H:DriverWarningsCount` (`ProgressReporter.printWarningsCount` in `lib/svm/builder/svm.jar`). The driver
(`lib/svm/bin/native-image.exe`, `--dry-run --verbose`) passes `-H:DriverWarningsCount=2` for every program and option
set, and still 2 when it really warns: with `NATIVE_IMAGE_DEPRECATED_BUILDER_SANITATION=true` it prints "Warning: The
NATIVE_IMAGE_DEPRECATED_BUILDER_SANITATION environment variable is deprecated …" and passes 2. The two are a constant
of this driver, not warnings of the build; there is no text to show. Nothing to change in the framework.

Proposed correction to 13.2 in section 11.

## 3. The proxy handler

### 3.1 A context form C2 can scalar-replace (decision 8(b) of phase 5)

**Cause.** Before 6b every position of a chain had one context class, `Invocation`, with seven fields; the contexts
after the first referred to the first, which held the attributes. Phase 5 and milestone 6 measured that C2 allocates
these contexts on every call with three interceptors (11.8: 200 bytes per call for a trait proxy over `Exotic`), while
the Graal JIT removes them. The replica `p5.jmh.ContextFormBenchmark` (forms A to D, the runtime's chain outside the
runtime, so that the forms run in one build) shows why **[V]** (`context-forms.txt`): two limits of C2 stop the inlining
of the chain, and a context passed to a call that is not inlined escapes.

* C2 inlines a method at most twice into one inline chain (`MaxRecursiveInlineLevel` = 1). With one context class, each
  interceptor's `proceed` and the shared `next` are the same methods at every position, so the third position is never
  inlined.
* An inline chain is at most 15 calls deep (`MaxInlineLevel`). Each interceptor added three levels (`aroundInvoke`,
  `proceed`, `next`) below the generated override, the handle's `invoke`, `run` and the chain's first call.

Smaller contexts alone (form B, a shared attribute cell; form C, one shared state object and three-field contexts) do
not help: C2 still allocates 72 to 104 bytes per call with two or three interceptors. Raising `MaxInlineLevel` to 40 or
`MaxRecursiveInlineLevel` to 3 did not help forms A to C either.

**Form D, built.** Positions 0, 1 and 2 have context classes of their own, `Invocation0` to `Invocation2`, whose
`proceed` calls the next position's interceptor itself and creates the next position's context; from position 3 on the
generic `InvocationN`. The call's member, target, chain, handle and attributes (created on first use) are one
`InvocationState`; a context holds the state and the arguments. An interceptor now adds two levels and no method of the
runtime occurs twice in the chain of a call (`ProxyRuntime.scala`, the scaladoc of `Invocation`). C2 then
scalar-replaces every context and the state for chains of up to three interceptors of different classes. Three
interceptors of one class still allocate: that class's `aroundInvoke` occurs three times in one inline chain, which
C2's recursion limit forbids whatever the context looks like; CDI's chains are of different classes (its gate, the
interceptors' own classes, decorators).

The API is unchanged: `InvocationContext` is the same trait, `proceed` works from any thread and any number of times,
the attributes are shared by every context of a call (A-15); the phase-5 checks and the runtime's proxy tests pass
unchanged **[V]**.

### 3.4 The 56 bytes per call of a trait proxy over `Exotic` on C2

A trait proxy over `Exotic` allocates 56 bytes per call on C2 with any number of interceptors, and 0 bytes on the
Graal JIT. The 56 bytes are the generated override's argument array (24 bytes for one element) and two boxes of 16
bytes, the argument's and the result's (`++(x: Int): Int`). They escape because C2 does not inline the generated
dispatcher: `Exotic$$Reflection.invoke` is 457 bytes of bytecode, a `tableswitch` over the trait's 20 members
(`exotic-dispatcher.txt`), and C2 inlines a hot method only up to `FreqInlineSize` (325 bytes on x86-64); a context
handed to it, or an array, escapes. A trait with fewer members has a dispatcher under the limit. Decided as recommended:
**accepted**, the allocation is what criterion (3) of 11.7 allows, "nothing beyond the generated override's argument
array and boxes". Rejected: splitting large dispatchers into methods of a few cases each, which would add a method per
group to every large class's class file against the class-file budget's margin of 102 bytes, for an allocation the
criterion accepts.

## 4. The alternatives of 10.8, and the experimental features of 16.5

Each alternative was measured by what it would call, without building it (`perf.jmh.AlternativesBenchmark`): its gain
over the descriptor is the most it can bring **[V]** (`jmh-alternatives-*.txt`).

**1. Primitive-specialised entry points (`getInt`, `setLong`, …).** TBD

**2. Call-site handles derived by macro (7.6).** TBD

**3. Function views (`property.getter: T => V`).** Not built. `property.get` eta-expands to a function of type
`T => V` (`p.get`), and that of a typed view (`typed[W]`, 7.6) to `T => W`; a view allocated on demand is that function,
and calling it costs what `get` costs (`getter_function` against `getRef_descriptor`, TBD). An API method would add a
name for what the language already gives. Rejected: a `getter` member on `Property`.

**4. `invokeUnchecked`.** TBD

## 7. Q-2, CDI RR-5 and Q-39

### 7.1 Q-2: the default discovery scope

**Measurement [V]** (`q2-scope.txt`). The realistic module as the budgets measure it (`ap0Realistic`, scope `All`) and
the same sources under `reflectionScope := Annotated` (`ap0RealisticAnnotated`, `GenerateRealistic --annotated`), in
which the framework marks its two root concepts once, as 9.1 expects of a framework: `@reflect` on the annotation class
`Entity` (so `Customer` and `Order` of every package are roots) and on the trait `Repository[T]` (so every
`CustomerRepository` is one, by inheritance, 8.7). The same `real.Main` runs on both.

| Realistic module, 90 packages | `All` | `Annotated` (`@Entity`, `Repository`) |
|---|---|---|
| Described classes | 1,088 | 542 (546 left out, one R122 info) |
| Encoded specifications | 1,508,475 bytes | 941,911 bytes |
| Native executable with metadata | 44,204,032 bytes | 33,820,672 bytes |
| Native executable without metadata | 15,872,000 bytes | 15,867,904 bytes |
| Growth by metadata | 28,332,032 bytes (26,040 per class) | 17,952,768 bytes (33,123 per class) |
| Native registry bootstrap, median of five | 1.91 ms | 1.46 ms |
| JVM registry bootstrap, median of five (loaded machine) | 126 ms | 105 ms |

`Annotated` takes 37 % off the growth (10.4 MB) on this module. What it leaves out is what no entity or repository
signature names: the services, the ledgers with private state (`derives PrivateAccess`), the event hierarchies, the
companions and `Audited`. Its growth per class is higher because the roots are the module's largest classes. `real.Main`
shows the cost to a caller: "Event children None", the sealed `Event` has no descriptor under `Annotated`, while
`Customer` and `Order` work as before.

**Decision [D]: `All` stays the default** (ADR-018), decided as recommended. `Annotated` is the size option for a
framework that knows its roots and marks its annotations once; CDI sets it in its own build already
(`scala-ee-cdi/build.sbt`), and RR-5 (7.2) makes its discovery follow CDI's. Reasons: under `Annotated` a class that no
root reaches has no descriptor, and the caller learns it at run time (`UnknownTypeException`, R122 only as a build
info), which contradicts "the user must not register anything" for the libraries that work on any user class:
scala-ee-property documents `@reflect` on a domain class as needed "only when a module narrows" the scope, and
validation and serialisation libraries have no roots of their own. The saving depends entirely on what the frameworks
mark (37 % here, with two root concepts that reach half the module). Rejected: `Annotated` as the default, which would
make every such library ask its users for annotations; and a third, size-driven default (for example `Annotated` only
for native builds), which would make the JVM and the native image describe different classes.

## 5. Build-time initialisation (13.4, CDI RR-14)

**Limited to the framework and the generated classes: not possible [V]** (`build-time-init.txt`). With
`--initialize-at-build-time=com.anjunar.scalaee.reflection` (the API, the runtime and the generated `Module` classes,
which live in `com.anjunar.scalaee.reflection.generated`), the image builder runs `ProviderHolder`'s initialiser, so the
registry is assembled while the image is built, and then rejects the image: "An object of type
'scala.collection.immutable.Vector1' was found in the image heap … marked for initialization at image run time", reached
from the registry's module list. The registry is made of Scala collections, and GraalVM keeps the Scala library's
classes for run-time initialisation unless told otherwise; no option limited to the framework's packages can change
that.

**With the Scala library: it works [V].** `--initialize-at-build-time=com.anjunar.scalaee.reflection,scala` builds and
runs every program tried, with its lines unchanged: the start-up harness at 100 and 1,000 classes and the realistic
module, whose main reads private state through `derives PrivateAccess`, sealed children and annotation values. The
registry is then assembled once, in the image builder, from the modules on the image's class path, as `Discovery`
would find them at run time (dynamic class loading is unsupported anyway, 16.6).

| Native image, median of five cold processes | 100 classes | 1,000 classes | Realistic module (1,088) |
|---|---|---|---|
| Registry bootstrap, run-time initialisation | 0.97 ms | 1.49 ms | 1.93 ms |
| … initialised at build time | 0 | 0 | 0 |
| First descriptor, run-time initialisation | 1.05 ms | 1.56 ms | 2.17 ms |
| … initialised at build time | 0.14 ms | 0.14 ms | 0.32 ms |
| Executable, run-time initialisation | 15,745,024 bytes | 18,124,800 bytes | 44,187,648 bytes |
| … initialised at build time | 15,286,272 bytes (−459 KB) | 18,264,064 bytes (+139 KB) | 43,106,304 bytes (−1,081 KB) |

The first descriptor still decodes its class specification on first use (9.3); only the bootstrap moves into the
build. The executable loses the bootstrap's code (discovery, the index decoder: −0.3 MiB of code area at 100 classes)
and gains the decoded registry in the image heap instead of the encoded index, about 660 bytes per class on the
start-up harness, whose classes have few members; on the realistic module the loss outweighs the gain.

**Decision [D]: an opt-in of the application, verified in CI; not the default**, decided as recommended. Built:
`Ap0.BuildTimeInit`, the option line, and `ap0Native/nativeCompareBuildTimeInit`, the conformance main in an image
built with it, its lines compared with the JVM's, a step of CI's `checks` job **[V]** (`build-time-init-conformance.txt`);
the start-up harness and the realistic measurement build a fourth image with the options given in
`SCALA_EE_STARTUP_BUILD_TIME_INIT` and `SCALA_EE_MEASURE_BUILD_TIME_INIT`. No runtime change was needed. Reasons: the gain
is the bootstrap, 1 to 2 ms of a native start of about 30 ms at these sizes, and the image is not larger; but the
options initialise the whole Scala library at build time, which is the application's decision, not the framework's:
GraalVM rejects an image in which a build-time-initialised object holds a `java.util.Random` (`scala.util.Random`), a
thread or an open resource, and an application object reached from them would need its own run-time initialisation.
CDI's container bootstrap at build time (RR-14, CDI phase C5) builds on exactly this: its own state is Scala collections
too, and it needs the registry in the image heap first. Rejected: the default, through a `native-image.properties` in
the runtime JAR, which would impose build-time initialisation of the Scala library on every image; a list of the
individual Scala classes the registry holds, which depends on the module (`Vector1` to `Vector6`, the map sizes) and
breaks silently with a new Scala library; and removal, which would leave RR-14 without its foundation for no saving.
