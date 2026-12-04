# Phase 6c: the API and ABI freeze, and 1.0

| | |
|---|---|
| Date | 2026-12-04 |
| Scope | Session 6c of phase 6 (row "6c" of `docs/ARCHITECTURE.md` 18, the 6c criteria of 19): the API inventory and freeze (1), the experimental features of 16.5 (2), the ABI of 1.0 and the compatibility rule after it (3), MiMa and TASTy-MiMa in CI and the archived generated JARs (4), a test kit instead of `ProxyTesting` (5), the guides, compatibility matrix, README and changelog (6), Q-41 (7), version 1.0.0 and the publishing set-up without publishing (8), the items left "for 6c" by 6a-T, 6a-P, 6a-X and 6b, and Q-6, Q-36, Q-37, Q-42 (9) |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3 (JDK 25), sbt 2.1.2, Scala 3.9.0 (and 3.10.1), Scala.js 1.23.0 with Node.js, Scala Native 0.5.13 |
| Branch | `claude/nervous-brahmagupta-f48b91`, cut from `master` at `0edbb13` (revision 13, 6a-P folded in); commits in section 17 |
| Status | **Section A done** (no build: the machine measured for 6b): inventory, decisions, code, test kit, build wiring, guides, this draft (`f88b1ee`). **The review of `f88b1ee` applied** (14.1: findings F1 to F11 and the nits, decided by the main session; edits only, still no build). **Section B pending**: merge of `master` with 6b, builds, every check, CI (sections 11 and 12 are filled in then). Not merged into `master`; nothing published; no tag |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/freeze/`](evidence/freeze/) as `.txt` files.
`docs/ARCHITECTURE.md`, `docs/architecture-0.9-decisions.md`, every earlier report and its evidence, `spikes/**` and the
repositories `scala-ee-cdi`, `scala-ee-property` and `scala-ee-validation` were read only; contradictions with the
architecture document are in section 15 with proposed corrections. Every decision of this report was taken by this
session as recommended, on the owner's instruction of 2026-12-03 ("decided as recommended, owner's instruction of
2026-12-03"); they are listed with the rejected alternative in section 14. The findings of the review of `f88b1ee`
(written **Fn**, without a hyphen, to keep them apart from this report's decisions **F-n**) were decided by the main
session and are in 14.1. `publishLocal` writes only into scratch Ivy homes; nothing was uploaded, signed with a real
key or tagged.

## 1. Result

| Work item | Result | Where |
|---|---|---|
| 1. API inventory and freeze | **Done** in A: [docs/guide/api-1.0.md](../guide/api-1.0.md) lists every public name of api, test kit, SPI, plugin, generator options, annotations, diagnostic codes, resources and system properties; Scaladoc on every public element of the api, the test kit and the plugin's contract; naming decisions F-1 to F-4, F-6; two removals and one addition (2.4). After the review: the codec moved to `internal` (F3), result types final classes (F5), overloads instead of defaults (F6), a release handshake (F1) and a forward-reading codec (F2), plugin internals out of the contract (F11) (14.1). Compiled and checked in B | 2 |
| 2. Experimental features of 16.5 | **Decided** in A: build-time initialisation of the registry promoted to a documented opt-in, a verified configuration outside the 1.x promise (F9); the other four removed from the 1.0 scope (never built) | 3 |
| 3. ABI for 1.0; the rule after 1.0 | **Decided**: ABI 4 is the ABI of 1.x; semantic versioning with the rules of [compatibility.md](../guide/compatibility.md) | 4 |
| 4. MiMa, TASTy-MiMa, archived JARs | **Built** in A: MiMa (api and test kit JVM rows, plugin) and TASTy-MiMa (api and test kit JVM and Scala.js rows, plugin) against the baseline set of `project/compatibility-baselines.txt` (1.0.0), the script `scripts/verify-compatibility.ps1`, which no longer compares with itself once the version is above the baseline (F7), and the CI job `compatibility`; section E of `scripts/verify-abi-compat.ps1` loads the modules of the first ABI 4 build on this runtime and runs their generated code (E3, F8). Run in B | 5 |
| 5. Test kit | **Built** in A: `scala-ee-reflection-testkit` for every platform, with `Stubs` (F4), its suite on the JVM and Scala.js, and three runtime tests with proxies in generated form. Run in B | 6 |
| 6. Documentation | **Written**: [user guide](../guide/user-guide.md), [framework authors](../guide/framework-authors.md) with the RR-10 contract, [compatibility](../guide/compatibility.md), [API 1.0](../guide/api-1.0.md), [release](../guide/release.md), [README](../../README.md), [CHANGELOG](../../CHANGELOG.md) | 7 |
| 7. Q-41 | **Decided: no triggered plugin** | 8 |
| 8. Version, POM, signing, release | **Prepared**: version `1.0.0-SNAPSHOT` until the release commit, which the main session makes and tags `v1.0.0` (F10); POM metadata from the repository, sbt-pgp and the Central Portal set-up, the owner's release guide. Not published, no tag; the licence is the owner's (Maven Central requires one), the first step before the release commit | 9 |
| 9. Items "for 6c"; Q-6, Q-36, Q-37, Q-42 | **Handled or deferred with a reason** (table in 10); Q-6 no extension point, Q-36 `JavaAnnotation` removed, Q-37 deprecation warnings silenced in the pass, Q-42 `ClassRegistry.warnings` | 10 |
| Checks of 19, CI | **Pending (B)** | 11 to 13 |

## 2. Work item 1: the API inventory and the freeze

### 2.1 Inventory

The inventory is the file [docs/guide/api-1.0.md](../guide/api-1.0.md), the basis for MiMa's and TASTy-MiMa's
baseline. It classifies each trait as implemented by the library (it may gain members in a minor release) or by
frameworks (`Interceptor`, `TargetSource`, `ProxyHandler`: never an abstract member before 2.0), and names what is not
API: the runtime, `internal`, the generator's classes, message texts. The SPI (`spi`) is listed as SPI: binary-stable
within 1.x because generated code calls it, not an API for applications.

### 2.2 Names

| Question | Decision | Reason |
|---|---|---|
| `Property` collides with Property Framework's own type (its Q-P2) | **F-1: keep `Property`**; the Scaladoc and the user guide show `import com.anjunar.scalaee.reflection.{Property as MemberProperty, *}` | Scala 3's renaming import solves a collision at the use site, at no cost to anyone else; the API's member names follow one scheme (`Property`, `Method`, `Constructor`, `Field`, `Parameter`) |
| Flatten the registry onto `Reflection` (`Reflection.annotatedWith[A]` instead of `Reflection.registry.annotatedWith[A]`) | **F-2: no** | `Reflection` has the five entry points an application needs; a framework works with `ClassRegistry`, which a test can also pass around. Adding the registry's 19 members twice doubles the surface to freeze |
| An extension `x.reflect` | **F-3: not in 1.0** | `Reflection.ofInstance(x)` is the same; an extension on `AnyRef` enters every scope that imports the package. Additive later |
| Renames for consistency | **F-4: none for taste**; the deprecated `ScalaEeReflectionPlugin.MainClass` removed (the entry point is `compiler.Main`) | Every rename before 1.0 costs every consumer (CDI, Property, Validation) a migration for no behaviour; the inventory found no misleading name |

### 2.3 Scaladoc

Every public element of `scala-ee-reflection-api` (`com.anjunar.scalaee.reflection`, `.annotation`, `.intercept`,
`.spi`), of the test kit and of the plugin's public contract has Scaladoc. Notable corrections in passing: the
`ClassDescriptor` documentation no longer calls itself a phase-1 subset or lists proxies as not yet API; `TypeParameter`
says how higher-kinded parameters are described (their bounds are `Type.Lambda`); `typed[W]` says it compares canonical
types for equality, not conformance; `ClassRegistry` no longer calls itself an AP0 subset; the user-implemented traits
state their compatibility promise; `MetadataModule`'s ABI documentation states the 1.x rule. The generator's `Main`
documents its options as a public contract and fixes the garbled description of `--signature-skeletons`. Whether
`doc` and `packageDoc` accept all of it is checked in B by `publishAllLocal` into a scratch Ivy home.

### 2.4 Changes to the API

| Change | Kind | Why |
|---|---|---|
| `ClassKind.JavaAnnotation` removed; `SpecCodec` no longer decodes the word | removal (Q-36, F-5) | no build ever produced it: Java annotation interfaces are not described (ADR-022); an unused case in a closed enum is a promise of something that never comes |
| `ScalaEeReflectionPlugin.MainClass` removed | removal (F-4) | deprecated since phase 3 |
| `ClassRegistry.warnings: Seq[String]` added, default `Nil`; the runtime fills it with `RegistryConflict: <message>` | addition (Q-42, F-15) | 2.5 |
| `AnnotationSite.Type` kept, documented as reserved | none (Q-36, F-5) | type annotations are carried structurally by `Type.Annotated`; typed instances for them are an addition after 1.0, and removing the case now would make that addition a new case of a closed enum |

**`private[reflection]` candidates (F-6), corrected by review finding F3.** The draft kept `SpecCodec` and the `Specs`
records in `spi`, on the grounds that moving them would be binary-incompatible with generated code of earlier builds.
That ground was wrong: generated code never links to them. The emitter writes calls to `ClassMetadata`,
`MetadataModule`, `ProxyModule`, `ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`, `ByNameCall` and
`DefaultArguments` (and `PrivateAccess`, outside `spi`; the module list of Scala.js and Scala Native extends
`ModuleList`) and passes the specifications as encoded text. So `SpecCodec`,
`Specs.scala` and `TypeFactory` (which only the codec and the runtime use) moved to `internal`, which MiMa and
TASTy-MiMa exclude; the runtime, the generator, the fixtures' probes and the golden test import them from there. A
`javap` scan of the generated classes for references to `internal` confirms it in B.

### 2.5 Q-42: the registry's warnings through the API

`ClassRegistry.warnings` gives the warnings of registry assembly in the order they arose, each as
`"<kind>: <message>"`; in 1.0 the only kind is `RegistryConflict` (a class adopted by several modules in different
versions, outside strict mode, 9.6). The runtime still writes each to standard error. The addition is a method with a
default, so a registry of another implementation needs no change; the runtime keeps the entries in a `Vector` built
with the builder type it already uses (`ReusableBuilder`), so that `collectionUsageCheck` sees no new collection call
**[A]** (checked in B). Rejected: a logger SPI (an interface for one message kind), and a typed warning class (an API
type for one kind; the string with a stable kind prefix leaves room for more kinds without a new type).

## 3. Work item 2: the experimental features of 16.5

| Feature | Decision | Tests and documentation |
|---|---|---|
| Registry initialisation at image build time | **Promoted** to a documented opt-in of the application: `--initialize-at-build-time=com.anjunar.scalaee.reflection,scala`, with its restriction (the Scala library is initialised at build time; a `scala.util.Random`, a thread or an open resource reachable from such an object makes GraalVM reject the image). A verified configuration for the versions of the compatibility matrix, not part of the 1.x compatibility promise (review finding F9) | 6b's `Ap0.BuildTimeInit` and `ap0Native/nativeCompareBuildTimeInit`, a CI step of `checks` **[D]** (docs/phase6/performance.md, section 5), extended in B to the proxy program (F9); [user guide, section 7](../guide/user-guide.md#7-native-images-and-jvm-start-up) |
| One registry per class loader on the JVM | **Removed** from 1.0 | never built; a container with several class loaders is outside the closed world (16.6, dynamic class loading) |
| Call-site typed handles derived by macro | **Removed** from 1.0, a candidate after it | never built; 6b measured its bound and found it additive, no ABI change (performance.md 4.2, 4.3) **[D]** |
| `invokeUnchecked` | **Removed** from 1.0, a candidate after it | as above **[D]** |
| Opt-in accessors for qualified-private members | **Removed** from 1.0 | never built; `private[pkg]` stays unsupported through `PrivateAccess` (16.6); no consumer asked |

6b recommended keeping build-time initialisation as "experimental". The 6c criterion of 19 asks for each feature to be
promoted or removed; it is promoted because CI checks it on every push and its restriction can be stated exactly, and
because CDI's build-time bootstrap (RR-14) builds on it. "Promoted" means supported as documented, not a default, and
(F9) verified for the matrix versions rather than promised across 1.x: a later GraalVM or Scala may need more
`--initialize-at-run-time` options. Two defects the review found are fixed in B **[V]** (11):

- A registry error during the image build was stored in the image heap and thrown only when the program ran.
  `ProviderHolder` (`Reflection.scala`) now rethrows it when it runs in the native-image builder (the system property
  `org.graalvm.nativeimage.imagecode` is `buildtime`, read by the new internal `ImageBuild`), so the image build fails
  and names the error; on the JVM and in an image initialised at run time nothing changed.
- The strict property was read when the registry was assembled, which in such an image is the image build. Assembly
  in the builder now applies strict mode unless the build sets `-Dcom.anjunar.scalaee.reflection.strict=false`: the
  value the program would set when it runs cannot be known, and the image must not carry a conflict the run would have
  refused. The error says that the registry is assembled while the image is built and how to accept the conflict; with
  `false` the build prints the warning and the image keeps it in `registry.warnings`. Rejected: reading the property
  as on the JVM (an image built without it would silently carry the conflict, whatever the run sets), and checking the
  run's property against the build's at first access (a run-time cost and a second way to fail for one opt-in).

`ap0Native/nativeCompareBuildTimeInit` (CI job `checks`, Linux and Windows) now builds three programs with the option
line: the conformance main and the phase-5 proxy program, each compared line by line with the JVM, and the
duplicate-conflict program of 9.6, whose image build must fail without the property and must build, start and keep the
warning with it (`Ap0.buildTimeInitConflict`).

## 4. Work item 3: the ABI of 1.0 and the rule after it

**ABI 4 is the ABI of 1.x (F-8).** Nothing in the freeze changes the generated code's contract: `spi.Abi.Version`
stays 4, the format versions stay, and every addition since the generated proxies was an `x` record that older readers
skip. A new ABI only with a new major release.

**The rule after 1.0 (F-9)**, written out in [compatibility.md](../guide/compatibility.md): patch releases fix bugs and
add nothing; minor releases add API, plugin keys, generator options, diagnostic codes and additive format records;
major releases may break, after a deprecation of at least one minor release. Traits the library implements may gain
members in a minor release; traits frameworks implement never gain an abstract member before 2.0; API enums are closed
within 1.x (`Type.Unsupported` and `AnnotationValue.Unevaluated` exist for forms 1.x cannot represent); the SPI is
binary-stable within 1.x; a 1.x runtime reads every module of a 1.y generator with y ≤ x; api and runtime come from one
release; plugin keys, configurations, task order, generator options and diagnostic codes are versioned as the API.

The review of `f88b1ee` (14.1) made the rule enforceable where the draft only stated it: members added to public traits
always have an implementation (F4); results are final classes that can gain fields (F5); evolving entry points take
overloads, not default arguments (F6); a 1.0 reader skips what later 1.x writers add, and a module that needs a newer
reader says so in its index (`x r`, F2); the runtime refuses an api of another release, and the plugin fails the build
first (F1).

## 5. Work item 4: MiMa, TASTy-MiMa and the archived generated JARs

**MiMa** (`sbt-mima-plugin` 1.2.1, which exists for sbt 2) checks `scala-ee-reflection-api` and
`scala-ee-reflection-testkit` (JVM rows) and `sbt-scala-ee-reflection` against every baseline; the api's package
`internal` is excluded (macro implementations the compiler runs, the specification codec since F3, and the platform
seam of discovery, used only by the api and by the runtime and generator of the same release), and so are the plugin's
`sbt.internal` and `reflectionBench` (F11). The runtime is not checked: it is no API, and its contract with generated
code is the ABI.

**TASTy-MiMa.** `sbt-tasty-mima` exists for sbt 1 only. `project/TastyMima.scala` ports its task to sbt 2 on the
library `tasty-mima-interface` 1.4.1, which the metabuild has: the analyser `tasty-mima_3` 1.4.1 is resolved into its
own class loader with `tasty-query_3` 1.10.0 instead of its own (the plugin's `tastyMiMaTastyQueryVersionOverride`),
and `tastyMiMaReportIssues` compares the current classes with the previous artifact, with `internal` artifact-private.
After the review it also checks the Scala.js rows of api and test kit (their artifacts `_sjs1_3`; a nit of the review)
and the plugin (F11; the previous plugin's class path gets the current one's provided dependencies, sbt, through the
setting `tastyMiMaPreviousWithProvided`). The Scala Native rows are not checked by either tool, and
[compatibility.md](../guide/compatibility.md) says so.

**The baseline.** The baselines are a set of published versions, `project/compatibility-baselines.txt` (1.0.0), read
by `build.sbt` and the script (F7). 1.0.0 is not published. `scripts/verify-compatibility.ps1` checks out each baseline
from its tag `v<version>` into a worktree, sets its version, publishes api and test kit (JVM and Scala.js rows) and the
plugin with `publishLocal` into a scratch Ivy home, prints the commit it built, and runs the eight checks in this
checkout against them. Without the tag it compares with the last commit only while `version.sbt` is not above the
baseline (`1.0.0-SNAPSHOT`), and says "no released baseline yet": that proves the wiring, not the freeze. Once the
version is above the baseline, a missing tag fails the check; before F7 the draft fell back to the last commit for
ever, which would have passed every later incompatible change unnoticed. The CI job `compatibility` runs it on Linux
with Scala 3.9.0. *Result: pending (B).* B also runs one deliberate incompatible change (a removed public method) to
show that both tools fail on it, and checks whether either reports a concrete member added to a public trait (F4).

**Archived generated JARs (19: "still load, or are rejected with the ABI message").** `scripts/verify-abi-compat.ps1`
already showed for every earlier generator that its modules are not found (before the rename of Q-1, `2a6ab68`) or
rejected with the ABI message (ABI 3, `607d1e6`). Section E adds the remaining case: the synthetic, ext, phase-1 and
domain modules of `0d22ece` (the merge of the generated proxies, the first ABI 4 build) on this build's api and
runtime: E0 their own runtime accepts them (control), E1 this runtime accepts them and decodes every class, E2 every
class has the member counts their own runtime gave, and E3 (F8) their generated code runs on this runtime:
`scripts/AbiExercise.java`, compiled against this build's api, calls every invocable constructor, method and readable
property of every archived class with placeholder arguments, and creates and calls target-less, delegating, class and
intercepted proxies of every shape and class the modules register; handler and interceptors throw a marker, so a call
that reaches them proves the generated proxy linked. What the called code throws is counted; a `LinkageError` fails.
Once the tag `v1.0.0` exists it is the default archived build (`-Abi4Commit`), before that `0d22ece`; the summary
names which. The CI steps of both `scenarios` jobs got longer time limits for the fourth build. *Result: pending (B).*

## 6. Work item 5: the test kit

`scala-ee-reflection-testkit` (package `com.anjunar.scalaee.reflection.testkit`), a project matrix row for the JVM,
Scala.js and Scala Native that depends on the api only. It replaces the test seam `ProxyTesting` of phase 5, which the
generated proxies removed (`666a4cd`), with test doubles of the interception API:

| Name | Purpose |
|---|---|
| `InterceptorChain.run(member, parameters, interceptors, target)(terminal)` | a chain with the semantics of 11.6, without a proxy: order, `proceed` more than once, `proceedWith` validated as the runtime validates it (count; class of each argument, primitives through their boxes, `null` only for references; property read none, write one), `proceedToTarget`, shared thread-safe attributes, exceptions unchanged |
| `RecordingInterceptor` | records each call and proceeds |
| `StubHandler` | a `ProxyHandler` from a partial function (`byName` for name-to-function answers); records each call; an unanswered one fails naming it |
| `SwitchableTargetSource` | a `TargetSource` a test switches, counting resolutions; fails without a target |
| `RecordedCall`, `TestKit.member`, `TestKit.describe` | the recorded value and helpers |
| `Stubs` (F4) | hand-built annotations, methods, properties and parameters, so that tests never implement the API's traits, which gain members in minor releases |

Tests: `TestKitSuite` (eight tests on the kit's own stubs: chain order, replacement and its validation messages,
property reads and writes, `proceedToTarget`, attributes, exceptions, the doubles, the stubs), on the JVM and, after a
nit of the review, on Scala.js (Node.js, CI's Scala.js jobs), and three tests appended to the
runtime's `ProxyRuntimeSuite`, which run the kit against the hand-written proxy in generated form: a recording
interceptor and switchable source behind a proxy; a target-less proxy with `StubHandler`; `InterceptorChain` and a
proxy giving the same result and the same validation message. The runtime depends on the test kit in `test` only.
`scripts/verify-static.ps1` and CI's unit-test steps run `scalaEeReflectionTestkit/test`. *Result: pending (B).*

## 7. Work item 6: documentation

| Document | Content |
|---|---|
| [docs/guide/user-guide.md](../guide/user-guide.md) | how it works, setup, reading the registry, what is described, annotations, types, native images (with the build-time opt-in), Scala.js and Scala Native, diagnostics, testing, limits |
| [docs/guide/framework-authors.md](../guide/framework-authors.md) | dependencies, framework annotations and the proxy requests, discovery queries, proxies and interception semantics, **the sbt plugin as a public contract (RR-10)** with the rule CDI asked for, Q-6, the generator outside sbt, the test kit, platforms |
| [docs/guide/compatibility.md](../guide/compatibility.md) | the matrix (Scala, JDK, GraalVM, sbt, Scala.js, Scala Native, operating systems) with what CI really checks, the promise from 1.0 on, how it is checked |
| [docs/guide/api-1.0.md](../guide/api-1.0.md) | the inventory (2.1) |
| [docs/guide/release.md](../guide/release.md) | the owner's release steps (9) |
| [README.md](../../README.md), [CHANGELOG.md](../../CHANGELOG.md) | the repository's front page; 1.0.0 with the notes for users of development builds |

**The RR-10 contract.** Public: the `autoImport` keys but `reflectionBench`, the five configurations,
`reflectionBaseCompile`, `moduleIdOf`, and the task order `reflectionBaseCompile → Reflect / reflectionGenerate →
Reflect / compile → products`. The rule CDI's plugin learned the hard way (its E-C11) is stated as a rule for
downstream tasks: a task that needs the finished module must never become a dependency of `packageBin`, `products`,
`exportedProducts` or of anything the pass needs, because the project's JAR contains the pass's output and the passes
of downstream projects compile against it; sbt does not detect the cycle behind `Def.taskDyn`. The plugin's Scaladoc
names the contract.

**The compatibility matrix** claims only what CI checks: Scala 3.9.0 everywhere and 3.10.1 in the three Scala Next
jobs; JDK 25 only (class files target 17, untested below 25); GraalVM for JDK 25; sbt 2.1.2; Scala.js 1.23.0 on Linux
and Windows; Scala Native 0.5.13 linked on both and checked on Linux, without a support promise; Linux and Windows, no
macOS.

## 8. Work item 7: Q-41

**Decision: no second, triggered plugin (F-12).** "One line of configuration" (19) is met by `addSbtPlugin` and
`enablePlugins` on the projects to describe. A plugin with an `allRequirements` trigger would describe every project of
a build, including projects that must stay undescribed (a framework's own modules, build tooling), and a single-project
build gains one line. The plugin documents that it is not triggered. Rejected: an `allRequirements` companion plugin
for single-project builds.

## 9. Work item 8: version, POM, signing, release

- `version.sbt`: `1.0.0-SNAPSHOT` (the draft had `1.0.0`; F10), the samples' fallback version the same; the release
  commit sets `1.0.0` and is tagged `v1.0.0` by the main session (release.md, section 3). Scripts that named
  `0.1.0-SNAPSHOT` JARs find them by pattern (`verify-abi-compat.ps1`, `measure-phase1.ps1`).
- POM (`build.sbt`): description, home page and SCM from the repository's GitHub remote, developer `anjunar` with the
  name from the repository's `git config user.name`, no e-mail address, `versionScheme := "early-semver"`. **No
  licence**: the repository has none and none was invented; Maven Central requires one, so it is the owner's first
  release step.
- Signing and upload: `sbt-pgp` 2.4.0; `publishTo` is sbt's `localStaging` for releases and Central's snapshot
  repository for snapshots; `sonaUpload`/`sonaRelease` upload with the owner's token. Aliases `publishAllLocal` and
  `publishAllSigned` cover the eleven published projects (api, runtime, test kit on three platforms; generator; plugin).
- [docs/guide/release.md](../guide/release.md): what the owner does once (licence first, namespace, token, key), the
  release commit and tag (the main session), and per release what the owner does (publish from the tag, upload, check
  from Central).
- Not done, by the rules of this phase: publishing, uploading, signing with a real key, the tag.

## 10. Work item 9: items left for 6c

| Source | Item | Handling |
|---|---|---|
| 6a-P 11.3.1 | RR-28: protected primary constructors | **Deferred**: CDI uses a public `@Inject` constructor with `@proxiedConstructor` (met); listing protected constructors would widen the descriptor at the freeze for no request. Additive after 1.0 |
| 6a-P 11.3.4 | positions of parameters (RR-12) | **Deferred**: an additive `p` record per parameter, no API change beyond new `SymbolId`s in `SourcePositions` |
| 6a-P 11.3.5 | serializable proxies (P-15) | **Deferred** to CDI's request (its phase C4); R151 reports it |
| 6a-P 11.3.6 | JDK interfaces on Scala.js without diagnostic (P-19) | **Documented** (user guide 8, framework guide 8); a diagnostic is additive (a new code) |
| 6a-P 11.3.7 | self-invocations in inherited bodies (P-8) | **Documented** as a limit (framework guide 4) |
| 6a-T 14.1 | milestone 5 of phase 4 | after 1.0 (decision P7 of phase 4) **[D]** |
| 6a-T 14.2 | refinements and related forms | stay unsupported (16.6) |
| 6a-T 14.7 | JVM bootstrap on an idle machine | measured by 6b (performance.md 2.1: the index adds 10 to 16 ms, budget 30 ms) **[D]** |
| 6a-X 10.3 | `@static` field read on Scala Native; the Windows LLVM step; Scala.js IR of applications | **Kept open**, none blocks 1.0: Scala Native has no support promise; the LLVM step is CI maintenance; application IR is not the plugin's business |
| 6b 9, 16.5 | build-time initialisation; call-site handles; `invokeUnchecked` (performance.md 4.3) | as decided in 3 (F9): a documented opt-in, a verified configuration outside the 1.x promise, not "experimental"; the other two leave 16.5 as candidates after 1.0. The check `ap0Native/nativeCompareBuildTimeInit` is extended in B to the proxy program, and the two defects of F9 are fixed (11) |
| 6b 9, native guide | the option line of build-time initialisation with its restriction; JDK 25's AOT cache; `-H:NeverInline` of the proxy handle with `-H:+UnlockExperimentalVMOptions` as an application's own size option | **Documented** in [user guide, section 7](../guide/user-guide.md#7-native-images-and-jvm-start-up), the size option marked experimental and GraalVM-version dependent, with the sizes of performance.md 3.5, and outside the 1.x promise (it names runtime classes) |
| 6b 9, framework guide | scope `Annotated` with the roots of RR-5 as a size option, `All` the default; `subtypesOf` with type arguments computed on every call | **Documented** in [framework-authors.md, sections 2 and 3](../guide/framework-authors.md#2-annotations-a-framework-defines), in user guide 4, and in the Scaladoc of `subtypesOf` |
| 6b 14, open points 1 and 4 | a cache for `subtypesOf` with type arguments; the 48 bytes of `invoke` with four arguments on C2 | **After 1.0** (main session), neither needs an API change; for 1.0 only the guide sentence on `subtypesOf` |
| 6b 14, open points 2 and 3 | the generator's 0.2 s more on clean builds; the native inlining of the proxy handle depending on the whole program | no 1.0 action: the budget is met, and point 3 is what the guide's size option documents; a GraalVM way to mark a method not inlined would let the runtime do it after 1.0 |
| 6b 9, 11.8 and 14.4 | the values of performance.md 2.6, 2.7 and section 11 replace 11.8's tables and form 14.4's 6b column | the architecture document's; listed in 15 for the main session |
| Q-6 | generator extension point | **No extension point in 1.0 (F-13)**; the framework guide documents the pattern CDI built (a validation task after the pass, over `Runtime / fullClasspath`, in a forked JVM). Rejected: a generator plug-in SPI, which would freeze the generator's model as API. Additive later |
| Q-36 | `ClassKind.JavaAnnotation` | removed (2.4) |
| Q-37 | deprecation warnings in generated code | **`-Wconf:cat=deprecation:s` in the second pass only (F-14)**: the warnings are about the application's deprecated members, which its own compilation already reports; generated TASTy gains nothing. Rejected: `@nowarn` on every generated class (an annotation in every generated TASTy file, E-40's cost) and silencing the base configuration (which would hide the application's own warnings) |
| Q-42 | registry diagnostics through the API | `ClassRegistry.warnings` (2.5); `Property.getAny` (raised with it) deferred: `setAny` exists because a value's static type is unknown when writing; reading has `get` with `V` of `Property[T, ?]`, and a typed read goes through `typed[W]` |

## 11. Verification

*Pending (B).* Planned, each in a fresh `sbt --server -batch` or through the scripts, with evidence files in
`evidence/freeze/`: the merge of `master` with 6b; `scripts/verify-static.ps1 -FreshCache` with Scala 3.9.0 and
3.10.1 (and `SCALA_EE_SCALA_VERSION` checked afterwards); `ap0Corpus/corpusRun`; `jsConformance`; the Scala Native
suites; the scripted tests and the three samples; `scripts/verify-compatibility.ps1` with the negative experiment;
`scripts/verify-abi-compat.ps1` (sections A to E); `publishAllLocal` into a scratch Ivy home (Scaladoc of every
published module, POMs inspected); a scan of the generated classes for references to `internal`; `collectionUsageCheck`;
CI with the new job.

Added by the review (14.1), also in B: the goldens and digests the codec changes touch regenerated by their tasks,
never edited by hand (F2, F5); `project/collection-usage.txt` updated for removed uses only (F5 removed case-class
code); `Reflection.scala` and `RuntimeProvider.scala` fixed for build-time initialisation and
`ap0Native/nativeCompareBuildTimeInit` extended to the proxy program (F9); MiMa and TASTy-MiMa on a concrete member
added to a public trait (F4); the plugin's TASTy-MiMa and the Scala.js rows' (F11, nit); `scalaEeReflectionTestkitJS/test`
(nit); the release check of the plugin with a mismatched `reflectionVersion` in a scripted test or by hand (F1).

## 12. The budgets of 14.4

*Pending (B).* The runtime changed (2.5): native metadata alone per member ≤ 450 bytes and the class-file size per
generated class ≤ 4.5 KB are measured again; generated code did not change.

## 13. Criteria of 19 (6c)

| Criterion | State |
|---|---|
| Each experimental feature of 16.5 promoted, with tests and documentation, or removed | Decided (3); the promoted one's test is 6b's CI step, checked again in B |
| API and ABI frozen; MiMa and TASTy-MiMa in CI; archived generated JARs load or are rejected with the ABI message | Frozen (2, 4); the tools and section E built, run in B |
| A test kit replaces `ProxyTesting` | Built (6), run in B |
| User guide, framework-author guide with RR-10, compatibility matrix | Written (7) |
| Version 1.0 released | **Prepared, not released**: publishing needs the owner's credentials and licence (9); the tag is the main session's after the merge |
| Requirements of every phase | Pending (B) |

## 14. Decisions

Each decided as recommended, owner's instruction of 2026-12-03.

| Id | Question | Decision | Rejected alternative |
|---|---|---|---|
| F-1 | `Property` collides with the Property Framework (Q-P2) | keep the name; renaming import documented | `PropertyMember`, `PropertyDescriptor`, or an alias (two names for one type) |
| F-2 | flatten the registry onto `Reflection` | no | the registry's members duplicated on `Reflection` |
| F-3 | `x.reflect` | not in 1.0 | an extension on `AnyRef` |
| F-4 | renames | none; `MainClass` removed | renaming for consistency before 1.0 |
| F-5 | Q-36 | `ClassKind.JavaAnnotation` removed; `AnnotationSite.Type` reserved | stating the case unused; removing `AnnotationSite.Type` |
| F-6 | `private[reflection]` for `SpecCodec`, `Specs` | **corrected by review finding F3**: moved to `internal` with `TypeFactory` (generated code never links to them) | the draft's "none; documented as SPI", whose reason (binary compatibility with generated code) was wrong |
| F-7 | 16.5 | build-time initialisation promoted; the other four removed | keeping a feature "experimental" in 1.0 (6b's recommendation for the first) |
| F-8 | ABI for 1.0 | ABI 4 | a new ABI 5 for 1.0 (no generated-code change asks for it) |
| F-9 | compatibility after 1.0 | semantic versioning, rules of compatibility.md | binary compatibility only, without TASTy; or no promise for the SPI |
| F-10 | how to check it | MiMa (api, test kit, plugin) and TASTy-MiMa (api and test kit with their Scala.js rows, plugin) against the baseline set, published into a scratch Ivy home from the tags until the release; section E of the ABI run with E3 (F7, F8, F11) | MiMa only; checking the runtime with MiMa (no API) |
| F-11 | test kit | the module above | keeping test doubles in each framework |
| F-12 | Q-41 | no triggered plugin | an `allRequirements` companion plugin |
| F-13 | Q-6 | no generator extension point in 1.0 | a generator plug-in SPI |
| F-14 | Q-37 | `-Wconf:cat=deprecation:s` in the pass | `@nowarn` per generated class |
| F-15 | Q-42 | `ClassRegistry.warnings`; `getAny` deferred | a logger SPI; a typed warning class |
| F-16 | version and publishing | `1.0.0-SNAPSHOT` until the release commit (F10), POM from the repository, sbt-pgp and Central Portal configured, no licence invented, nothing published | a `0.x` release first; inventing a licence; `1.0.0` in the branch before the release commit (the draft) |
| F-17 | where the guides live | `docs/guide/`, README and CHANGELOG at the root | a separate documentation site |

### 14.1 Review findings F1 to F11 (Fable review of `f88b1ee`), decided by the main session

A review of the section-A commit `f88b1ee` (by a Fable session of the main session, 2026-12-04) found eleven points and
some nits. The main session decided each; this session applied them as edits without a build (6b was measuring), on
top of `f88b1ee`. Each is recorded as "review finding Fn (Fable review of f88b1ee), decided by the main session".
Where the main session left a choice to this session, the row says so.

| Finding | Decision and what was done | Reason | Rejected alternative |
|---|---|---|---|
| **F1** api and runtime of different releases | A release handshake in 1.0.0: `spi.Abi.release`, a non-inline method of the api that returns the api's release (the generated constant `internal.ReleaseInfo.Version`); the runtime compares it with its own (`RuntimeRelease.Version`) first thing at registry assembly and throws a `ReflectionException` naming both versions and the fix. The sbt plugin fails the build when a resolved `scala-ee-reflection-api_*` or `-runtime_*` is not of `reflectionVersion` (`releaseMismatch`, in the pass's `compile`, with managed dependencies only); this session chose failing over pulling the runtime along. framework-authors.md, section 1, corrected: scala-ee-cdi depends on the runtime in compile scope (its `build.sbt`, line 106), so "a framework never depends on the runtime" was false; the guide now states the one-release rule for frameworks that do. Test: `RegistryAssemblySuite` | compatibility.md promised "api and runtime come from one release" without anything enforcing it; a framework that requires a newer api and an application that keeps the plugin's older runtime would fail later and obscurely (`NoSuchMethodError` in `internal`), which no MiMa run can catch | no check, documentation only; the plugin silently raising the runtime to the api's release (hides a version decision in the build; the user should see it and set `reflectionVersion`); an inline constant in the api (inlined into the runtime at compile time, it would compare the runtime with itself) |
| **F2** forward reading | The reader is forward compatible: `decodeTypes` skips `x` records between declarations; unknown modifier words are ignored in type information (`m`) and class specifications (`x m`); the index has an optional record `x r <major.minor>`, the release whose reader a module needs, written first after the header and never by the 1.0 generator; a 1.0 reader rejects a later release there with `MetadataAbiException` naming both releases. Tests: `ForwardCompatibilityCodecSuite` (new), `SpecCodecSuite`, `EntryPointCodecSuite`. Goldens and digests are regenerated in B by their tasks, never edited by hand | compatibility.md said a newer minor generator's module is read "as far as that runtime knows the format", but the 1.0 reader failed on an unknown `x` record in type information and on unknown modifier words; and an addition an older reader cannot skip safely needs a way to say so before 2.0 | a new ABI for every unskippable addition (one ABI per major release, F-8); the generator writing `x r` always (a 1.0 reader then pays for a record no 1.0 module needs) |
| **F3** codec in `spi` | `SpecCodec`, the `Specs.scala` records and `TypeFactory` moved to `internal` (TypeFactory with them: this session's extension, since only codec and runtime use it); the runtime, generator, tests, ap0 fixtures (`internal.Results` gives the ap0 oracle, outside the package, the one constructor it needs) and `scripts/BootstrapProbe.java` import them from there. Generated code links only to `ClassMetadata`, `MetadataModule`, `ProxyModule`, `ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`, `ByNameCall`, `DefaultArguments` and `PrivateAccess`, and the module list generated for Scala.js and Scala Native to `ModuleList` (found while applying F3: the emitter's `Spi` references and `ModuleListGenerator`). F-6 corrected (2.4, 14) | the draft froze the codec and every specification record as binary-stable SPI for 1.x on a wrong premise; frozen, they would have blocked every format change that is not a pure addition | keeping them in `spi` with a "not API" note (MiMa would still check them) |
| **F4** traits gaining members | The rule "members added to public traits in 1.x always have an implementation" in compatibility.md and api-1.0.md; the test kit's `Stubs` (annotations, methods, properties, parameters) so that tests do not implement the API's traits. B checks whether MiMa or TASTy-MiMa report a concrete member added to a public trait, and if so documents the rule's filters | scala-ee-cdi implements `Annotation` in production code (`CodeAnnotation`) and tests implement `Member`; an abstract addition would break both | declaring the traits sealed (breaks existing implementations now); no rule (an abstract addition in 1.1 would be allowed by the letter of "may gain members") |
| **F5** case classes as results | `Modifiers` and `MethodModifiers` are final classes over a bit set; `ParameterList`, `ModuleInfo`, `SubtypeCandidate`, `SourcePosition`, `TypeInfo.ClassInfo` and the test kit's `RecordedCall` final classes with accessors, `equals`, `hashCode`, `toString` and package-private constructors (`TypeInfo` became a sealed abstract class for it). The `Type` cases, `TypeParameterInfo`, `AnnotationData` and `AnnotationValue` stay case classes, documented as closed in api-1.0.md (the TypeToken macro embeds them). Migration in the CHANGELOG | a case class cannot gain a field without breaking `copy`, `apply`, `unapply` and every pattern; results are what a later release most likely extends | final case classes with `private` `copy`/`apply` (still frozen arity in `unapply`); leaving them and adding fields only in 2.0 |
| **F6** default arguments | No default parameters on evolving entry points: `ProxyFactory.newProxy` (three overloads: without, with `ObjectMethods`, with the new `ProxyOptions`), `newTargetless` and `newIntercepted` aligned (a variant without and one with `ProxyOptions`, which must keep `Identity`), `InterceptorChain.run` (with and without `target`), `TypeLookup.of` (with and without parameters). `@proxied` keeps its defaults, the main session's decision: named arguments are the annotation idiom; a later parameter must add a secondary constructor of the 1.0 arity, because generated code calls `new proxied(a, b, c)` for typed instances; MiMa checks it | a default argument is compiled into the caller (`newProxy$default$4`); adding a parameter with a default later is binary-incompatible | default arguments kept everywhere; secondary constructors for `@proxied` now (no parameter needs one yet) |
| **F7** compatibility check failing open | `scripts/verify-compatibility.ps1`: without a tag it compares with HEAD, visibly ("no released baseline yet"), only while the version is not above the baseline; after that a missing tag fails; the baseline commit is always printed; the baselines are a set of published versions (`project/compatibility-baselines.txt`, also read by `build.sbt`) | the draft compared with the last commit whenever the tag was missing, so a checkout without tags (a shallow CI clone, a fork) would have passed any incompatible change | keeping a single baseline in `build.sbt`; failing without a tag even before the release (the check could not run before 1.0.0 exists) |
| **F8** archived JARs only decoded | `scripts/AbiExercise.java` in section E (E3): constructs, invokes, reads and proxies (target-less, delegating, class, intercepted) over the archived modules of `0d22ece`, compiled against the current api; a `LinkageError` fails. `v1.0.0` becomes the default archived build once tagged (`-Abi4Commit`; documented in the script and compatibility.md) | decoding proves the metadata, not that the generated code still links against the 1.x api and runtime; that is what an ABI promise is about | decoding only (E1, E2); a hand-written list of calls (misses classes the modules add) |
| **F9** build-time initialisation | Wording: "verified configuration for the matrix versions, not part of the 1.x compatibility promise" (compatibility.md, user guide, framework guide, 3); the user guide no longer says CI builds the program "with exactly this option" until B makes it true. In B: `nativeCompareBuildTimeInit` extended to the proxy program; the registry error stored in the image heap and the strict property read at build time fixed, so that the build fails on an error | the option depends on GraalVM's and Scala's initialisation behaviour, which this project does not control; and the two defects make a broken image build pass | promising it for 1.x; removing it from 1.0 (CDI's build-time bootstrap, RR-14, builds on it) |
| **F10** version before the release | `version.sbt` is `1.0.0-SNAPSHOT` until the release commit; the main session sets `1.0.0` and the tag `v1.0.0`; release.md updated (licence first, release commit and tag, then the owner publishes from the tag) | a branch that says `1.0.0` before the release would publish snapshots as the release and make the compatibility check compare 1.0.0 with itself | `1.0.0` in the branch (the draft) |
| **F11** plugin internals | `reflectionBench` out of `autoImport` (a `private[sbt]` key of the plugin object; the scripts run it by name); `GeneratorRunner`, `OutputArchive` (with `Synced`), `ReflectionReport` and the generated `PluginInfo` moved to `com.anjunar.scalaee.reflection.sbt.internal` (the build and `project/` import `GeneratorRunner` from there), excluded from MiMa and artifact-private for TASTy-MiMa, which the plugin gets too | public objects of a published plugin are frozen by MiMa whether documented or not; the build needs them, so `private[sbt]` (which `build.sbt` cannot reach) is not an option for those four | `private[sbt]` for all (the build and `project/` call `GeneratorRunner`); leaving them public with a "not API" note |
| Nits | The test kit's tests run in CI's Scala.js jobs (`scalaEeReflectionTestkitJS/test`), so "runs on every platform" is true where checked; TASTy-MiMa for the Scala.js rows of api and test kit (cheap: the same task on the `_sjs1_3` artifacts), compatibility.md says what is and is not checked (not the Scala Native rows); api-1.0.md lists `=:=` and `<:<` (not `<`) and `Arguments.Omitted`; `TypeAlgebra.builtIn` is a lookup method, with a CHANGELOG migration; the CDI repository stays untouched (`TypeAlgebra.builtIn.get(s.value)` there becomes `TypeAlgebra.builtIn(s)` when CDI moves to 1.0) | — | — |
| Unchanged | The licence stays the owner's, with the Central namespace, credentials and upload; release.md names the licence as the first step before the upload. The main session makes the release commit and the tag `v1.0.0`; the owner publishes | — | — |

## 15. Deviations, and proposed corrections to `docs/ARCHITECTURE.md`

| Section | Old sentence (or content) | New sentence |
|---|---|---|
| 11.6, "As built" | "`ProxyTesting`, a public object of the runtime with a factory of another creation function, used by unit tests, stays as a documented test seam until the test kit of 6c replaces it (decision 6 of phase 5); production code never reaches it." (The object was removed with the JDK proxies in `666a4cd`.) | "Tests of interceptors and proxies use the test kit `scala-ee-reflection-testkit` (6c); phase 5's `ProxyTesting` was removed with the JDK proxies (`666a4cd`)." |
| 16.4, decisions on the phase-5 report, item 6 | "A documented test seam until phase 6; replaced by a test kit in 6c (18)" | "Removed with the JDK proxies; replaced by `scala-ee-reflection-testkit` (6c)" |
| 7.6 | "Fully static handles through a call-site macro, for example `Reflection.property[User](_.name): Property[User, String]` with unboxed access, are planned for phase 6 **[E]**." | "Fully static handles through a call-site macro ... are not in 1.0; with `invokeUnchecked` they are additive candidates after it (6b, performance.md 4.3; 6c, F-7)." |
| 5.5 | row "`ClassRegistry.load(classLoader)` — A registry per class loader on the JVM, for container-style isolation **[E]** — 6" | row removed, or its phase "not in 1.0 (6c, F-7)" |
| 5.5 | "Deliberately not an extension point: the generator has no user-supplied plug-ins in 1.0. Downstream frameworks consume the registry at run time or run their own build step that reads the manifest **[Q-6]**." | "... run their own build step after the second pass (decision on Q-6, 6c; docs/guide/framework-authors.md, section 5)." |
| 16.5 | "Registry initialisation at image build time; one registry per class loader on the JVM; call-site typed handles derived by macro; `invokeUnchecked`; opt-in accessors for qualified-private members." | "None in 1.0. Registry initialisation at image build time is a documented opt-in of the application (13.4), a verified configuration for the versions of the compatibility matrix, not part of the 1.x compatibility promise (6c, F-7, review finding F9); call-site typed handles and `invokeUnchecked` are candidates after 1.0 (6b, performance.md 4.3), the other two were removed from 1.0 (6c, F-7)." |
| 13.4, 13.6 | build-time initialisation described as experimental; the AOT cache without a figure | "... a documented opt-in (`--initialize-at-build-time=com.anjunar.scalaee.reflection,scala`), checked in CI with the conformance and the proxy program (6b, 6c) ..."; 13.6: "about half off a cold JVM start with metadata, 64 % off the first use of a proxy shape (6b, performance.md 2.1, 3.3)" |
| 7.3 | the listing of `TypeParameter` names a member `typeParameters` | the API has none: the parameters of a higher-kinded parameter are in its bounds as `Type.Lambda`; "`TypeParameter`: `name`, `index`, `variance`, `lowerBound`, `upperBound`, `ref`." (A member would be additive.) |
| 7.2 | `ClassKind` lists `JavaAnnotation` | "`ClassKind`: `Class`, `Trait`, `Object`, `Enum`, `EnumCase`, `JavaClass`, `JavaInterface`, `JavaEnum`, `JavaRecord` (`JavaAnnotation` removed at the freeze, Q-36)." |
| 12.2 | "Whether "one line of configuration" (19) asks for a second, automatically triggered plugin for single-project builds is open **[Q-41]**." | "The plugin is not triggered; one `addSbtPlugin` line and `enablePlugins` per project are the configuration (decision on Q-41, 6c)." |
| 12.2 | the key table names `reflectionStrict` as making "registry conflicts" errors | "Generator warnings become errors; registry conflicts at run time are made errors by the system property `com.anjunar.scalaee.reflection.strict` (9.6)." |
| 16.4 | Q-6, Q-36, Q-37, Q-41, Q-42 open | decided as in section 14 (F-13, F-5, F-14, F-12, F-15) |
| 5.4, generated-code ABI row | "... and the runtime accepts exactly 4 until 1.0 ..." | "... and the runtime accepts exactly 4; 1.x keeps ABI 4, and a new ABI comes only with a new major release (6c, F-8) ..." |
| 5.4, public API row | packages `com.anjunar.scalaee.reflection`, `.intercept`, `.annotation` | add "and the test kit's `.testkit`" |
| 18, 19 (6c) | "Version 1.0 is released." | "Version 1.0 is prepared for release; the release commit and the tag are the main session's, publishing is the owner's (docs/guide/release.md)." |
| 5.4, SPI row | the SPI includes the specification codec and records | "The SPI is what generated code links to (`ClassMetadata`, `MetadataModule`, `ProxyModule`, `ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`, `ByNameCall`, `DefaultArguments`, `ModuleList`; `PrivateAccess`); the specification codec and its records are internal since 1.0 (6c, review finding F3)." |
| 5.4, ABI row | additions are records an older reader skips | add: "A 1.0 reader skips unknown records and modifier words everywhere; a module that needs a newer reader names its release in the index record `x r` (6c, review finding F2)." |

*Further rows may follow from B (6b's merge, the checks).*

## 16. Open points

1. **Release.** The licence, the Central namespace and credentials and the upload are the owner's; the release commit
   and the tag `v1.0.0` are the main session's (release.md, F10). Until the tag exists, the compatibility job compares
   with the last commit and says so; once `version.sbt` is above 1.0.0 it fails without the tag (F7).
2. **TASTy-MiMa on sbt 2** is this repository's port of the sbt-1 plugin's task; it depends on the library
   `tasty-mima-interface` and on `tasty-query` reading the TASTy of Scala 3.9 (checked in B). If the TASTy-MiMa
   project publishes an sbt-2 plugin, the port should be replaced.
3. The items deferred in section 10.
4. The B items of the review (11): goldens and digests regenerated, collection-usage removals, F9's fixes, MiMa and
   TASTy-MiMa on trait additions (F4), the plugin's and the Scala.js rows' TASTy-MiMa, E3's first run (F8).
5. scala-ee-cdi, when it moves to 1.0: `TypeAlgebra.builtIn(s)`, type patterns for `TypeInfo.ClassInfo`, api and runtime
   of one release (F1). Not changed from here: another repository.
6. *Section B results.*

## 17. Commits

*Filled in at the end.*
