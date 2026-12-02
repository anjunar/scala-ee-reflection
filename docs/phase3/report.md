# Phase 3: build integration and the published sbt plugin

| | |
|---|---|
| Date | 2026-12-02 |
| Scope | Phase 3 of `docs/ARCHITECTURE.md` (18, 19 "Phase 3"): the plugin as its own module (milestone 1), generated sources without the synchronous action-cache write (2), manifests and module lists (3), correctness (4), build modes and BSP (5), scopes and the report (6), the link check for Scala.js and Scala Native (7), evidence for Q-3, Q-13, Q-17 and Q-18 (8) |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 (3.10.1 where named), Scala.js 1.23.0 with Node.js 26.4.0, Scala Native 0.5.13 with LLVM 23.1.6 |
| Branch | `claude/phase3-8eaccc`, cut from `master` at `00a4d67`; commits in section 13 |
| Status | ⟨STATUS⟩ |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/`](evidence/) as `.txt` files.
`docs/ARCHITECTURE.md`, every earlier report and its evidence under `docs/`, and `spikes/**` were not changed. Nothing was
pushed; `master` was merged into this branch (13), nothing into `master`. `publishLocal` wrote only `com.anjunar:sbt-scala-ee-reflection`, `com.anjunar:scala-ee-reflection-api_3`,
`-runtime_3` and `-compiler_3` (version `0.1.0-SNAPSHOT`) and, from the scripted test `publish`, `scalaee.scripted:lib_3`
(`0.1.0`) to the local Ivy repository; none of the owner's other artifacts there was touched. Nothing was published to
a remote repository.

## 1. Result: the criteria of phase 3 and the requirements of every phase

| Criterion (section 19) | Result | Evidence |
|---|---|---|
| An external sample build consumes the published plugin with one line of configuration; sbt scripted tests cover it | **Met** **[V]**: `samples/hello` has one `addSbtPlugin` line and `enablePlugins(ScalaEeReflectionPlugin)` on its project, nothing else; copied to a fresh directory and built with a private action cache, it finds its module through `ServiceLoader`, constructs, reads, writes and invokes through generated code. Eight scripted tests cover the published plugin. Reading of "one line": see 11.1 | 2; `m1-sample.txt`, `scripted.txt` |
| Every scenario of 14.3 passes, incremental equal to clean; scenario 9 has a defined and tested behaviour; Q-17 is decided | **Met for the scenarios** **[V]**: all 27 steps of scenarios 1 to 9 of the fixture (`verify-incremental.ps1 -FreshCache -Batch`), the five of scenario 10 and the four of scenario 11 pass, every incremental build equal to a clean one except scenario 9. Scenario 4 in an upstream module ran for the first time. **Scenario 9** has a defined behaviour, asserted by the script: every stale TASTy file is reported as R111 with the repair, nothing stale is described, a clean build of the module repairs it. **Q-17 is not decided**: deciding is the owner's; proposal in 10.3 | 5; `m4-incremental.txt`, `m4-annotations-incremental.txt`, `m4-private-incremental.txt` |
| `exportJars := false`, publishing and a remote cache are covered by scripted tests (A-18) | **Met** **[V]** with one restriction: the remote cache is a second disk store in a directory of its own (`cacheStores`), restored with an empty local store; sbt's gRPC remote store was not tried | 6.1 to 6.3; scripted `export-jars-false`, `publish`, `cache` |
| IDE behaviour is documented from a test with an IDE that imports the build through BSP (A-11) | **Met at the protocol level** **[V]**: sbt's BSP server, started from `.bsp/sbt.json` as an IDE starts it, lists no build target for the hidden configurations, lists the generated sources in no target, and its `buildTarget/compile` runs the generator and the second pass. An IDE itself (IntelliJ IDEA, Metals) was not driven | 6.4; `m5-bsp.txt` |
| A three-level multi-module build and a build with adopted dependency classes pass the conformance suite; the duplicate rules of 9.6 are tested | **Three levels and adoption met on the JVM** **[V]** (scripted `three-levels`: seven checks, and an annotation change two modules up followed incrementally; scripted `adopt`). **Duplicate rules not met**: at build time a class that a manifest lists is not adopted (R123), tested; the run-time rules of 9.6 (owning over adopted, equal fingerprints, a warning outside strict mode) are not built: any class described twice stops the registry with `RegistryConflictException`, tested. What they would take: 12 | 5.3, 5.4; scripted `three-levels`, `adopt` |
| Generated sources and resources are byte-identical across two runs and across Linux and Windows | **Two runs: met** **[V]** (the golden test runs the generator twice, sources and resources, manifests included; regeneration after `clean` is byte-identical, s8r). **Linux and Windows: not verified**: the CI job `determinism` compares digests of every generated file from both runners and has not run (nothing pushed) | 5.5; `final-static.txt`, `m4-incremental.txt` |
| `reflectionScope := Annotated` with `@reflect` on a framework annotation describes exactly the expected set, including the reachable signature types | **Met** **[V]** (scripted `scope-annotated`: roots by an annotation marked `@reflect`, by inheritance and by `@reflect` itself; the classes their signatures reach, transitively; an enum's case; `@unreflected`; include and exclude globs) | 7.1 |
| `reflectionReport` lists described classes, skipped members with reasons and metadata size | **Met** **[V]**; it also lists the Java annotations the generator reports (R103), to which phase 2 adds | 7.2; `m6-report-phase1.txt` |
| With no metadata module on the class path the registry is empty on both platforms, and a failed lookup says that no module was found and names the plugin | **Met** **[V]** on the JVM and in a native image (`noModuleLookup`, also in CI) | 7.3; `m6-no-module-lookup.txt` |
| Build overhead is measured against the budget with the generated sources stored without the synchronous cache write (Q-22); Q-3, Q-13 and Q-18 are decided and recorded; the manifest carries hashes of copied annotations (Q-24) | **Measured** **[V]** (3.3, 9); **manifest hashes met** **[V]** (4.2); **Q-3, Q-13, Q-18 not decided**: proposals with evidence in 10, for the owner | 3, 4, 9, 10 |
| The link check for Scala.js and Scala Native runs in CI (13.7, Q-29) | **Built and run locally** **[V]**: one program linked with `fastLinkJS` and `nativeLink`, run on the JVM, Node.js and natively, 164 lines identical; CI job `link-check` added, **not run** (nothing pushed) | 8; `m7-link-check.txt` |
| Every phase: the conformance suite green on the JVM and in a native image | **Met on Windows** **[V]** with Scala 3.9.0: every step of `verify-static.ps1` (unit tests of api, runtime and generator; golden test; scans; the 1,000-member class; agent trace; conformance and registry dumps of the fixture and the synthetic module; calls over every member; no-module checks; extension corpus; effective annotations; phase-1 checks; concurrency; allocation; isolation; link check) passes, JVM and native lines compared where the tasks compare them | `final-static.txt` |
| Every phase: on Linux and Windows | **Not verified for phase 3**: CI is changed (jobs `plugin`, `link-check`, `determinism`, steps in `checks` and `scenarios`) and has not run | 11.4 |
| Every phase: for Scala 3.9 LTS and the current Next release | **Met locally for the static checks** **[V]**: the whole static set with Scala 3.10.1 on the merged code, phase 2's checks included; not run with 3.10.1: the scripted tests, the scenarios, the link check (Scala.js and Scala Native for 3.10.1 not tried) | `final-static-3.10.1.txt` |
| Every phase: no new forbidden-API finding | **Met** **[V]**: the scans of framework, fixture and synthetic generated classes pass; phase 3 adds no runtime or generated code except the Scala.js and Scala Native variants of `Discovery`, which the JVM scan does not see and the link check links | `final-static.txt` |
| Every phase: every unsupported construct of the phase covered by a negative test | **Met** **[V]**: an unreadable manifest (R121, unit test), a copied annotation from another version (R120, scripted), strict mode failing a run (scripted), a class not adopted because its module owns it (R123, scripted), a class adopted twice (scripted), classes outside the scope (R122, scripted), no metadata module (JVM and native image) | 4, 5, 7 |

**Verdict.** ⟨VERDICT⟩

**Order of the milestones.** 1 first, because every other milestone changes the plugin and is tested through it. 2 next,
because it rewrites the plugin's central task, which the scripted tests of later milestones restore from caches. 7 came
before the rest of 3: the decision on Q-29 ties the link check to the plugin extraction's project structure, and the module
list of 9.3 can only be tested by a linked program, so 3 and 7 were built and committed together, followed by 5 (build
modes, which test the archive and the manifests), 6 (scope and report, generator options of the same kind as 3's) and 4
(correctness: scenarios, three levels, adoption), which needs all of them. 8 gathers evidence along the way.

## 2. Milestone 1: the plugin as its own module

### 2.1 What was built (`caa9815`)

* **Module** `sbt-scala-ee-reflection/` (project `sbtScalaEeReflection`, `enablePlugins(SbtPlugin)`, Scala 3.9.0, the
  Scala of sbt 2.1's metabuild), AutoPlugin `com.anjunar.scalaee.reflection.sbt.ScalaEeReflectionPlugin`
  (`noTrigger`). Published as `com.anjunar:sbt-scala-ee-reflection` (artifact `sbt-scala-ee-reflection_sbt2_3`). It was
  moved out of `project/ReflectionPlugin.scala` with `git mv`, so its history continues **[V]**.
* **What enabling it does.** It adds `scala-ee-reflection-api` to the compile classpath (generated code and the
  directives `@reflect`, `@unreflected`, `derives PrivateAccess` need it), `scala-ee-reflection-runtime` to the run-time
  classpath (12.2), and resolves `scala-ee-reflection-compiler_3` with the TASTy Inspector of the project's Scala version in
  the hidden configuration `ReflectTool`, all in the plugin's own version (`reflectionVersion`, generated into
  `PluginInfo` from `version.sbt`) **[V]**. A build that compiles the framework itself, as this repository does, turns that
  off with `reflectionManagedDependencies := false` and supplies the generator through `reflectionGeneratorClasspath`.
* **Where it is developed is where it is tested.** The repository's metabuild compiles the module's sources
  (`project/plugins.sbt`: `Compile / unmanagedSourceDirectories`), so every fixture build runs the plugin as it is
  developed; `project/ReflectionPluginAlias.scala` keeps `enablePlugins(ReflectionPlugin)` working for fixture blocks
  written before the extraction (the phase-2 branch adds such blocks) **[V]**.
* **Runner.** `GeneratorRunner` moved with it; it now unwraps an exception that escapes the generator (12.1, the open issue
  of `docs/ap0/sbt-wiring.md` 9) and no longer prints "error: error:" for the generator's own errors **[V]**.
* **Scripted tests** under `sbt-scala-ee-reflection/src/sbt-test/reflection/`, each a build of its own in a temporary
  directory with a private, empty action cache (`-Dsbt.global.localcache`, 14.1 L3): `basic`, `cache`,
  `annotation-hash`, `export-jars-false`, `publish`, `scope-annotated`, `adopt`, `three-levels`. `scripted` publishes the
  plugin and the three framework artifacts locally first **[V]** (`scripted.txt`).
* **Sample** `samples/hello` with `scripts/verify-sample.ps1` (publish, copy to a fresh directory, `run` with a private
  action cache, check the lines) **[V]** (`m1-sample.txt`).

## 3. Milestone 2: generated sources stored as one archive (Q-22)

### 3.1 Why the cost was there

sbt 2.1.2 packs every declared output directory into `<dir>.sbtdir.zip` with a manifest that hashes each file, stores the
zip as one blob, and on a hit unpacks it with sync semantics (`ActionCache.packageDirectory`, `DiskActionCacheStore`,
sources of `util-cache_3` 2.1.2) **[D]**. For the 1,014 generated sources of the synthetic module that synchronous packing
was 9.7 s of a clean build on Windows (`docs/phase1/abi2.md`, 7.2) **[D]**.

### 3.2 What was built (`caa9815`)

* The generator writes everything it generated, sources, resources and its diagnostics, into one deterministic archive
  (`--archive`; entries sorted, a fixed local time stamp, deflated) from the texts it already holds; it writes the
  directories as before (`Archive.scala`) **[V]**.
* The cached task `reflectionGenerate` declares that one file (`Def.declareOutput`) instead of three directories and
  returns its reference. A marker next to the archive records the archive's hash and whether the generator wrote the
  directories (`generated`) or they were extracted (`restored`) **[V]**.
* An uncached task `reflectionOutputs` brings the directories to the archive's content after a cache hit, with the sync
  semantics sbt used (missing written, changed replaced, extra deleted, unchanged untouched so that Zinc sees nothing),
  and does nothing while the marker names the current archive (`OutputArchive.scala`) **[V]**.
* **Restore behaviour kept** **[V]** (scripted `cache`): returning to a state built before restores the generated sources
  from the archive (a generated file of the newer state is deleted, nothing regenerated); a build with no class or
  generated directories and an empty local store restores everything from a second store; `clean` makes the generator run.

### 3.3 Measured

⟨M2⟩

## 4. Milestone 3: manifests, copied-annotation hashes, module lists

### 4.1 The build manifest (`28b5dc5`)

Every module with described classes carries `META-INF/com/anjunar/scalaee/reflection/<module id>.manifest` among its
resources (9.2), in a versioned text format read at build time only (5.4) **[V]**:

```text
scala-ee-reflection-manifest 1
m com_anjunar_ap0_ann_app 3
d ann.app.C
...
h ann.lib.Audited 4fa185142fc5f057
z 844D2CF9
```

`m` names the module and its ABI, `d` each described class by its JVM binary name, `h` each ancestor without descriptor
whose annotations the module copied (8.7) with a hash of them, `z` a CRC-32 of everything before it; fields escape `%`,
space and non-ASCII; an unknown record tag is skipped. **The `$$Reflection` probe is gone**: a dependency class has a
descriptor exactly when a manifest on the classpath lists it (9.1) **[V]**. An unreadable manifest is reported (R121) and its
classes count as undescribed **[V]** (unit test). Every golden oracle gained its manifest; nothing else in them changed **[V]**.

### 4.2 Hashes of copied annotations (Q-24, R23)

The hash is the first 16 hex digits of SHA-256 over a canonical text of the ancestor's inheritable annotations: those of
the class, of its public and protected declared members and of their parameters by position, without `@notInherited`
ones. It depends on the ancestor alone, so the downstream generator computes it from the ancestor on its own classpath and
compares; a difference is warning **R120**, naming the module, the ancestor and both hashes, an error with
`reflectionStrict` **[V]** (scripted `annotation-hash`: a module generated against version 1 of a library trait, an
application with the module's JAR next to version 2, as after eviction). A downstream module whose generator does not run
(no TASTy of its own) does not compare **[A]**.

### 4.3 The module list of a linked program (9.3)

The generator's second mode `--module-list` writes `com.anjunar.scalaee.reflection.generated.Modules` (an `spi.ModuleList`)
from the manifests of a class path, every module once, in id order. The plugin compiles it in the hidden configurations
`ReflectLink` and `ReflectLinkTest`, whose classpath is the base configuration's exported products and dependencies, and
adds their products to `Compile / fullClasspath` and `Test / fullClasspath`, the class path the Scala.js and Scala Native
linkers read, on those platforms only (`reflectionModuleList`, true where sbt's `platform` is not `jvm`). Nothing is
exported or packaged: the link check finds no `Modules` class in any of the four JARs of its programs **[V]**
(`m7-link-check.txt`). On the JVM nothing is generated and `ServiceLoader` stays (ADR-005).

## 5. Milestone 4: correctness

### 5.1 The scenarios of 14.3

All with one sbt process per call (`-Batch`, as CI runs them) and, for 1 to 9, a private, empty action cache **[V]**:

| Scenario (14.3) | Steps | Result | Evidence |
|---|---|---|---|
| 1 to 3, 5 to 8 of the fixture | s1a to s3r, s5a to s7r, s8, s8r | every step passes, incremental equal to clean; s8: a no-op compile runs neither generator nor compiler and touches no file; s8r: `clean` and `compile` regenerate byte-identical sources, resources and class files | `m4-incremental.txt` |
| 4 in the same module | s4a | passes | `m4-incremental.txt` |
| **4 in an upstream module** (new) | s4c: `AdminRepository` in `ap0-app` extends `UserRepository` of `ap0-domain`; s4d: a member added to `UserRepository`; s4e: restore | pass: the app module's generator runs because the domain JAR changed and writes nothing (declared members only, ADR-012); incremental equal to clean | `m4-incremental.txt` |
| 9 (R20) | s4b | passes **as defined** (5.2): R111 for `User.tasty` with the repair, `User` not described in the incremental state, 23 differences to the clean build, which is the repair. The run of all steps first reported FAIL because the script checked the file system after the clean build instead of the incremental snapshot; corrected, the step was rerun alone | `m4-incremental.txt`, `m4-incremental-s4b.txt` |
| 10 | a1, a2, b1 to b3 | pass | `m4-annotations-incremental.txt` |
| 11 | p1, p2, stale pairs s1, s2 | pass; both stale pairs fail with the layout message | `m4-private-incremental.txt` |

The run with the archive of milestone 2 is also the evidence that restores from it are correct: the steps that return to
an earlier state (s1c, s2r, s3r, s4r, s4e, s5r, s6r, s7b, s7r) are cache restores, and each equals the clean build.

### 5.2 Scenario 9 and R20: the defined behaviour

When the constructor of an annotation class changes, Zinc recompiles the annotation class only; the TASTy of the classes
that use it still holds an annotation tree for the old constructor, and the TASTy Inspector cannot read it **[D]**
(E-21, E-34). The behaviour is now defined and asserted by `verify-incremental.ps1` (s4b) **[V]**: the incremental build
reports every TASTy file it cannot read as R111 with the repair ("a clean build of the module repairs it"), the classes of
those files are not described (nothing stale is described), and a clean build of the module gives the clean result.
Under sbt 2 the repair must be `clean`, not a second `compile`: the action cache holds the incremental compiler's stale
output under the current inputs and would restore it **[V]** (sbt 2.1.2 source: `ActionCache` invalidates a scope only on
`clean`). Q-17 proposal: 10.3.

### 5.3 Three levels

Scripted `three-levels`: modules `a`, `b`, `c`, each with the plugin, `c.Leaf` extends `b.Middle` extends `a.Base` with
`b.Ranked`. Seven checks pass: three modules found; `subtypesOf[a.Base]` across modules; inherited properties of `b` and
`a` read through `Leaf`; a method of `a` invoked on `Leaf`; an override of `b`'s member in `c`; `Leaf`'s effective
annotations from two modules up with their source; `annotatedWith` across modules. After an annotation argument in `a`
changes, an incremental build gives `Leaf` the new value **[V]**. JVM only.

### 5.4 Adopted classes and duplicates

`reflectionAdopt := Seq("lib.money.*", ...)` (generator `--adopt`, globs over full names) copies the TASTy files of the
matching top-level classes out of dependency JARs and class directories and describes them in the module **[V]** (scripted
`adopt`: a case class and an object of a library without the plugin, constructed, invoked and updated through the
adopting module's generated code; a class of the library outside the glob not described). Generated metadata classes are
never adopted: the first run of the test adopted `owner.Thing$$Reflection`, whose TASTy is in its module's JAR (evidence
for Q-18). A class a manifest lists is not adopted (R123): its own module describes it (9.6, owning module first, at build
time). Two modules adopting the same class: the registry does not start, `RegistryConflictException` names the class and
both modules, and on the JVM it reaches the caller as the cause of `ServiceConfigurationError`, because the runtime
assembles while `ServiceLoader` instantiates its provider **[V]**. The run-time rules of 9.6 are not built (12).

### 5.5 Determinism

Two runs: the golden test runs the generator twice through its command line, sources, resources and the decoded model,
for every fixture and the synthetic module's edge cases, byte-identical to each other and to the committed oracles **[V]**;
`clean` then `compile` regenerates byte-identical sources, resources and class files (s8r) **[V]**. Across systems:
`scripts/generated-digest.ps1` writes the SHA-256 of every generated source, resource and second-pass class file of the
modules built in the CI job `checks`, and the job `determinism` compares the Linux and Windows digests (class files
reported, not required to match) **[A]**: not run.

## 6. Milestone 5: build modes and BSP

### 6.1 `exportJars := false` (A-18)

The pass's products (its class directory and resources) are now products of the base configuration. sbt derives from
`products` both the JAR mappings and, with `exportJars := false`, the exported directories. Until now the pass appended its
JAR mappings, which a directory classpath never saw (12.1: "not wired yet") **[V]** (scripted `export-jars-false`: the
run-time classpath holds `lib`'s generated class directory and no JAR of the build; a forked main finds both modules).

### 6.2 Publishing (A-18)

Scripted `publish`: `publishLocal` and `publish` to a Maven repository in a local directory; the JAR holds the generated
classes, the service file and the manifest; the POM depends on `scala-ee-reflection-api_3` (compile) and `-runtime_3`
(runtime) and names neither the generator nor the inspector of the hidden tool configuration; a consumer resolves the
module from that directory, finds it at run time, and its generator reads the published manifest (a subclass refers to the
published class's descriptor instead of copying its annotations) **[V]**.

### 6.3 Remote cache (A-18)

sbt 2.1.2's `cacheStores` takes any number of stores, writes to all and reads from the first that has an entry
(`AggregateActionCacheStore`) **[D]**. Scripted `cache` builds with the local store plus a second disk store in a directory
of its own, deletes every class and generated directory, switches to an empty local store, and builds again: everything
comes from the second store, the generated sources are extracted from the restored archive (marker `restored`), the
program runs **[V]**. Restriction: the same build directory; sbt's gRPC store (Bazel remote API) was not tried **[A]**.

### 6.4 IDEs and BSP (A-11)

`scripts/verify-bsp.ps1` runs `bspConfig` in a copy of the sample, then `scripts/BspProbe.java` starts the BSP server from
`.bsp/sbt.json` as an IDE does and sends `build/initialize`, `workspace/buildTargets`, `buildTarget/sources`,
`buildTarget/compile`, `buildTarget/resources` **[V]** (`m5-bsp.txt`, exchange in `m5-bsp-exchange.txt`):

* targets: `hello/Compile`, `hello/Test` and the metabuild; **no target for `Reflect`, `ReflectTest`, `ReflectTool` or
  `ReflectLink`** (`bspEnabled := false` holds; the spike's notification of `lib/Reflect` tasks, sbt-wiring 4.9, is now a
  task-progress message of the compile, nothing more);
* the generated sources (`src_managed/reflect`) and resources are in **no target's** sources or resources, before or after
  a compile, so an IDE indexes no generated code; user code never refers to it (12.4);
* `buildTarget/compile` of the targets **runs the generator and the second pass** (the progress notifications name
  `reflectionGenerate[hello_hello]` and "Compiling hello-reflect"), status 1 (ok).

What remains assumed (A-11, narrowed): that IntelliJ IDEA and Metals present the build this way and run a build through
BSP rather than their own builder; an IDE-native builder skips the generator **[A]**.

## 7. Milestone 6: scopes, report, no module

### 7.1 Scope (9.1, 12.2)

`reflectionScope := ReflectionScope.Annotated` (generator `--scope annotated`): roots are the admitted classes that carry
`@reflect`, or an annotation whose class carries `@reflect`, written on them or inherited from a base class (8.7, without
`@notInherited` ones); to them come, transitively, the admitted classes of the module that the public members' signatures
name (types, type arguments, aliases dealiased, objects); an enum brings its cases with parameters. `reflectionInclude` and
`reflectionExclude` (globs: `*` within a segment, `**` across) admit classes by full name in either scope; `@unreflected`
keeps a class out in every scope. The classes left out are one info R122 **[V]** (scripted `scope-annotated`). New
directives `com.anjunar.scalaee.reflection.annotation.reflect` and `.unreflected` (5.3); `@unreflected` on members has
no effect yet. Ancestors of a root are not added; their members and annotations reach the root as those of an ancestor
without descriptor (7.4, 8.7).

### 7.2 `reflectionReport` (12.2)

Writes `target/.../reflection-report/<configuration>/<module id>.txt`: described classes with their encoded size; classes
not described with the reason (R104, R111, R113, R114, R122); members described but not invocable, readable, writable,
updatable or without defaults, with the reason (R101, R105, R108 to R110, R112); Java annotations (R103); other
diagnostics; metadata size (encoded text, generated sources, generated class files per described class); the decoded
model **[V]** (`m6-report-phase1.txt`). It runs the generator once more into a scratch directory with `--report`.

### 7.3 No metadata module

`noModuleLookup` runs `ap0.dump.NoModule` with api and runtime and no metadata module, on the JVM and in a native image:
an empty registry, and `Reflection.of[UUID]` fails with `UnknownTypeException` whose message says that no metadata module
was found and names `sbt-scala-ee-reflection` and `enablePlugins(ScalaEeReflectionPlugin)`; the lines are identical
**[V]**. The message with modules present names the scope settings as well (9.4, R12).

## 8. Milestone 7: the link check (13.7, Q-29)

* `scala-ee-reflection-api`, `-runtime` and `ap0/registry-dump` are `projectMatrix` builds for the JVM, Scala.js and Scala
  Native; the JVM rows keep their project ids, so scripts and CI are unchanged (`scalaEeReflectionApi` is a
  `LocalProject` reference in `build.sbt`) **[V]**.
* The api gains the Scala.js and Scala Native variants of `internal.Discovery` and `spi.ReflectivelyInstantiable` from the
  platforms spike (`src/main/scalajs`, `src/main/scalanative`) **[V]**.
* `linkCheck` links `ap0LinkCheck` (a library row with the AP0 domain fixture's sources and a program row, both with the
  plugin) with `fastLinkJS` and `nativeLink`, runs it on the JVM, Node.js and natively and compares the lines: 164 lines,
  identical on all three; Scala.js identical as printed, Scala Native after replacing the one array class name the
  registry dump prints (13.7: array class names are not compared) **[V]**. The generated metadata was compiled to Scala.js
  IR and Scala Native IR by the plugin's pass, with the platform's compiler option inherited from the project, and the
  program's module list named both modules from their manifests.
* Once, `nativeLink` failed with "Boxed Exception" right after a `reload` and passed on the next call **[V]**; not
  understood (11.5).

## 9. Budgets of 14.4, before and after

Method as in 14.4 and the phase-1b report: `scripts/measure-phase1.ps1` on detached snapshots in the scratchpad, master
`00a4d67` before and the branch's final code after, each with a freshly started sbt server, a private, empty action cache,
every measured state never built before (a random comment marker for a clean build, a random property for an edit), the
median of five runs; the native part builds three executables of the same program and runs each five times. The
machine load at the start of each run is in the evidence. Phase 3 changes no generated code (the golden oracles gained
only the manifest) and of the runtime only the text of one exception; the native figures are expected unchanged **[A]**,
and were measured to check that.

⟨BUDGETS⟩

## 10. Proposals for the open questions (the owner decides)

### 10.1 Q-3: sbt 1.x

Facts:

* An sbt 1 plugin is compiled with Scala 2.12 and published as `_2.12_1.0`; the plugin is Scala 3 source of sbt 2's
  metabuild (668 lines in four files, with an `enum`, `then` and indentation syntax throughout) **[V]**. A cross-built
  plugin means a second source tree, not a second build setting.
* It uses sbt 2's action cache directly: the cached generator task, `Def.declareOutput` of the archive, 12 `Def.uncached`
  inputs and tasks, `HashedVirtualFileRef` inputs and results (11 uses), the `platform` key for the module list **[V]**.
  sbt 1 has none of the action cache: the task would be an sbt 1 `Tracked`/`FileFunction.cached` over explicit input
  stamps (class directory, dependency classpath, generator, settings), which reruns the generator instead of restoring
  when a build returns to an earlier state (E-20) **[D]**. `Classpaths.analyzed` (the class directory with its Zinc
  analysis, 12.1) exists in sbt 1.4 and later **[A]**.
* sbt 1's `exportJars` defaults to `false`, so the products wiring of 6.1 is what sbt 1 builds would use **[D]**.
* The generator and its command line need nothing new: they run on the JVM in an isolated class loader whatever runs them
  (12.1, 12.4) **[V]**.
* sbt 1 is maintained (1.12.15 is in the local Coursier cache; the owner's other builds may use it) **[V]**.

Estimate **[A]**: a second plugin source tree of about 500 lines of Scala 2.12 with its own scripted tests, two to three
days, and every later change to the wiring made twice.

*Proposal:* no sbt 1 support in 1.0. sbt 2 is where sbt's caching, remote cache and `projectMatrix` live, which phase 3
uses; the generator's command line is the integration point for other build tools (N7), sbt 1 included, and a thin sbt 1
plugin can be added on demand without touching the generator.

### 10.2 Q-13: partial extraction

**Probe** (`project/Q13Probe.scala`, task `q13Probe`; `q13-probe.txt`): the generator in a warm, cached class loader, as
the plugin runs it, over the synthetic module's class directory and over copies holding 1, 10 and 100 of its TASTy files
spread over the module, the rest of the module on the inspector's class path. A run over k files is the floor of a
partial run that re-extracts k classes: it pays the inspector's start, reads k files and describes k classes, but
neither merges with the results of the previous run nor finds the classes a change affects beyond the recompiled ones.

| TASTy files inspected (of 1,012; 1,112 classes) | Generator's own time, median of 5 (range) |
|---|---|
| all | 2,127 ms (1,862 to 2,200) |
| 100 | 1,101 ms (947 to 1,120) |
| 10 | 717 ms (701 to 773) |
| 1 | 69 ms (61 to 109) |

**[V]** (`q13-probe.txt`; the machine was not quiet: other sessions built at the time, so the absolute figures are high
against E-24's 1.6 s; the ratios are what matters). One file costs 69 ms, so the inspector's start in a warm loader is
cheap; ten files cost ten times more than one, because each extracted class loads the classes it refers to from the
class path. An edit of one class therefore pays at most about 0.1 to 0.7 s of generator time instead of about 2 s: of the
edit cycle of 9 (⟨EDIT⟩), about ⟨SAVE⟩ would go **[A]**, an estimate, not a prototype, because a partial run must also do
what the next paragraph lists.

**What a correct partial run would have to find** besides the recompiled classes, so that an incremental build still
equals a clean one: the module's subclasses of a changed class (their override references name its members, 8.7); the
classes a changed signature makes array element types (`newArray`, 7.2); with `Annotated` scope, the classes whose
reachability changed; every class when the dependency classpath changed (copied annotations, flattened members of
ancestors without descriptor); and the classes whose TASTy Zinc left stale (R20). The plugin knows only what Zinc
recompiled, and R20 shows that this is not the set of changed classes.

*Proposal:* ⟨Q13PROP⟩

### 10.3 Q-17: mitigation for R20

What the four options of Q-17 meet under sbt 2 **[V]** unless marked:

| Option | Finding |
|---|---|
| Automatic recompilation of the affected sources | Not possible from the plugin. The stale output is Zinc's result for the current inputs, and sbt 2's action cache stores it under them: deleting the stale class files makes the next `compile` restore them. Only `clean` invalidates a scope (`ActionCache.invalidateScope`, `private[sbt]`, sbt 2.1.2) **[D]**. A plugin cannot add the annotation class to Zinc's dependencies of the classes that use it. |
| Degradation per annotation in the generator | The inspector rejects the whole TASTy file, and every file that refers to its classes (s4b: `User.tasty`, `UserRepository.tasty`, and in the downstream module `AuditEntry.tasty` and `Conformance.tasty`); the stale annotation cannot be skipped alone without changes to extraction, and the result would still differ from a clean build. |
| Only a diagnostic | What is built, and now defined and tested (5.2): R111 per unreadable file with the repair, nothing stale described, `clean` repairs. Its weakness: a warning, and a plain `compile` succeeds (11.3), so a build that runs only `compile` passes with classes missing from the registry; `run`, `test` and `package` then work with a registry that lacks them. |
| Upstream report | Zinc (sbt's `zinc` with the Scala 3 bridge) does not invalidate the classes that use an annotation when the annotation class's constructor changes. Not filed (no network action taken); a minimal reproduction is scenario s4b with two files. |

*Proposal:* keep R111 for classes of libraries (the corpus, adopted classes), and make an unreadable TASTy file of the
module's own class directory an **error** of the plugin's generator task by default (message unchanged: the files, the
cause, `clean`), so that `package`, `run`, `test` and downstream builds stop instead of running with a registry that lacks
classes; plus the upstream report. The error does not stop the generator (R4 holds: it describes the rest and writes its
output), it stops the build.

### 10.4 Q-18: TASTy of generated classes in the JAR

Facts **[V]** (`q18-sizes.txt`): the TASTy files of the generated classes are the largest part of a described module's
JAR. Compressed, in the JARs of the merged build: 37.0 % of the synthetic module's (3.43 of 9.28 MB), 37.2 % of `ap0-phase1`,
45.6 % of `ap0-domain`, 41.6 % of `ap0-ann-app`, 42.2 % of `ap0-phase2`; uncompressed, on the synthetic module, 6.43 MB of `$$Reflection.tasty` against 4.89 MB of
generated class files and 5.13 MB of the application's own class files, 5,778 bytes per class. Nothing reads them at run
time (JVM, native image) or when downstream modules compile, since no code refers to generated classes; the module list
of Scala.js and Scala Native refers to `generated.<id>.Module` only, and the Scala 3 compiler needs that class's TASTy to
compile the list. Tools that scan TASTy do see them: the first run of the adoption test adopted `owner.Thing$$Reflection`
because the glob matched it (5.4); IDE indexers and TASTy-MiMa (phase 6) would see them as well **[A]**.

*Proposal:* leave the `$$Reflection` TASTy files out of the JAR (one filter on the base configuration's `packageBin`
mappings), keep `Module.tasty`; keep them in the class directory, where `exportJars := false` puts them on the classpath
anyway. Not built: the owner decides.

## 11. Deviations from the architecture document and proposed corrections

1. **12.1 "Cost of declaring the outputs"** describes the synchronous store of the directory of generated sources.
   Correct to: the generator writes one archive of its output, the cached task declares that file, an uncached task
   extracts it after a cache hit (3).
2. **12.1 "Packaging"**: "The pass's packageBin mappings are appended to those of the base configuration ... With
   `exportJars := false` ... not wired yet [A] A-18". Correct to: the pass's products are products of the base
   configuration; JAR mappings and exported directories both follow; A-18 verified (6).
3. **12.1 "Trigger"**: "a plain `compile` runs generation and the second pass and reports errors in generated code" holds,
   but sbt does not fail the command for a failed triggered task: `compile` prints the error and succeeds; `package`,
   `run`, `test`, `publish` and downstream builds fail **[V]** (scripted `annotation-hash`, strict mode). Add this sentence.
4. **9.1 and 9.2**: the manifest exists; correct "until the manifest exists (phase 3), the generator takes a generated
   `$$Reflection` class next to a dependency class as the sign" to the manifest rule, and give its format (4.1), with the
   hash of 4.2 for 8.7's last bullet.
5. **9.3 and 13.7**: generating the module list is built; the mechanism is the hidden configurations `ReflectLink` and
   `ReflectLinkTest` and `fullClasspath` (4.3); the Scala.js and Scala Native variants of `Discovery` are in the api.
   "the platform variants of `Discovery` and the generation of the list are not in the build yet" is obsolete.
6. **9.6**: the run-time resolution rules are not built; any class described twice is a `RegistryConflictException`,
   which on the JVM arrives as the cause of `ServiceConfigurationError` (5.4). Either mark the rules as not built or
   amend 7.5: the registry's own exceptions are thrown inside the provider's constructor.
7. **12.2 Plugin surface**: built as described, with these differences and additions: `reflectionScope` takes
   `ReflectionScope.All` or `ReflectionScope.Annotated`; `reflectionProxyShapes` is not built (phase 5); new keys
   `reflectionVersion`, `reflectionManagedDependencies`, `reflectionModuleList`, `reflectionOutputs`, `reflectionArchive`;
   `reflectionReport` writes a file per configuration; the plugin also adds `scala-ee-reflection-api` to the compile
   classpath (not only the runtime to the run-time classpath), because the directives live there.
8. **12.4**: replace A-11's "not tested yet" with 6.4's findings; A-11 narrows to the IDEs themselves.
9. **12.5**: diagnostics R120 (copied annotations from another version), R121 (unreadable manifest), R122 (outside the
   selection), R123 (not adopted, owned elsewhere); phase 2 uses R115 and R116.
10. **5.1**: the plugin's artifact is `sbt-scala-ee-reflection_sbt2_3`; it is compiled with Scala 3.9.0 whatever the build's
    Scala version.
11. **9.1**: `@unreflected` exists for classes, not yet for members.
12. **14.3, scenario 9**: replace "the failing step" with the defined behaviour of 5.2.
13. **"One line of configuration"** (19): read as one `addSbtPlugin` line in `project/plugins.sbt` plus `enablePlugins`
    on the project that is described; an `allRequirements` trigger would describe every project of a build, the
    framework's own included, and was not chosen. If the owner wants literally one line, a second AutoPlugin with
    `allRequirements` for single-project builds is a small addition.

## 12. Open issues

* **9.6 at run time** (criterion not met): an index flag for adopted entries and a structural fingerprint per class (an
  extension record of the index, format 2), the rules owning over adopted, first of equal fingerprints in id order,
  `RegistryConflict` otherwise, and a strict switch for the runtime (a system property, since the runtime has no build
  settings); plus throwing registry errors outside `ServiceLoader`'s instantiation. Codec, model and runtime are phase 2's
  files at present; about a day of work with tests on both platforms **[A]**.
* **CI has not run** with any of phase 3's jobs and steps (nothing pushed); Linux, the determinism job and the link
  check on Linux are unverified.
* **`@unreflected` on members**, and member-level narrowing generally, need extraction changes.
* **A failed triggered pass does not fail `compile`** (11, item 3).
* **`nativeLink` failed once** with "Boxed Exception" right after `reload` and passed on the next call (8).
* **The gRPC remote cache and the IDEs themselves** are untested (6.3, 6.4).
* **The alias `ReflectionPlugin`** (`project/ReflectionPluginAlias.scala`) is still used by phase 2's fixture block; it can
  go once that block says `ScalaEeReflectionPlugin`.
* **Private access and the current generated form on Scala.js and Scala Native**: the link check links the AP0 domain
  fixture; the private-access delegation (ADR-027) and the phase-1 fixture were not linked for those platforms (13.7).

## 13. The merge with phase 2, and the owner's decisions P6 and P7

Phase 2 reached `master` (`7a682cf`) while this phase was being measured; as the session that finished second, this
branch merged `master` (`fa1c635`, a merge commit) **[V]**:

* **Conflicts** in `Extractor`, `Generator`, `Model` and `annotation/reflect.scala` (both sides added the same class;
  phase 2's text kept). The `Extractor` takes phase 2's Java classes and phase 3's selection and adoption root;
  `describeAll` applies the selection of 9.1 to Scala and Java classes (globs admit Java classes; in the `Annotated`
  scope they come in only when a root's signatures reach them, since they carry no Scala annotations, ADR-022);
  `copiesOf` keeps phase 2's `site` and phase 3's `copiedFrom`; while the copied-annotation hash is computed,
  phase 2's `annotation()` reports nothing and the per-class state it records (`currentUses`, `currentVarargs`,
  `blockers`) and the diagnostics are put back afterwards.
* **`hasDescriptor`** no longer excludes Java classes: a Java class that a dependency's manifest lists has a descriptor.
  The manifest of phase 2's Java fixture lists its Java classes and statics companions (`p2j.Bean$`) **[V]**.
* **P6** (Java-only modules, phase 2's D11): a module with Java classes and no TASTy of its own gets one small TASTy file
  of `scala-ee-reflection-api` (`annotation/notInherited.tasty`, copied from the class path) as a carrier for the
  inspector; the extractor describes only TASTy files under the class directory or the adoption directory, so the
  carrier is never described; without the api on the class path R116 is reported as before. `phase2NegativeCheck` now
  expects the Java-only copy of phase 2's Java fixture described: 12 classes, no R116 **[V]**. Its copy had kept the
  class files of the fixture's one Scala class with their TASTy deleted, which the inspector, now running, rejects; the
  copy drops them, as a Java-only module has none (`d150d58`).
* **P7** (phase 2's D15): the phase-2 fixtures are in the root's `ap0GoldenTest`, `ap0GoldenUpdate` and
  `forbiddenApiCheck`; `phase2GoldenTest`, `phase2GoldenUpdate` and `phase2ForbiddenApiCheck` are gone, and CI calls the
  remaining phase-2 tasks. The phase-2 oracles gained their manifests; no other oracle changed in the merge, the
  manifests of phase 3 included **[V]**.
* `build.sbt` imports `GeneratorRunner` from the plugin's package for phase 2's negative check.
* **Checks after the merge**, on the merged code **[V]**: the static set of `verify-static.ps1` with Scala 3.9.0
  (`d150d58`) and with Scala 3.10.1 (`5794494`; link check skipped, the platforms' artifacts for 3.10.1 were not tried),
  every step green; phase 2's checks, registry dump and negative check (JVM and native image, both Scala versions); the
  eight scripted tests, `scope-annotated` failing after the merge until the follow-up below; all 27 steps of
  `verify-incremental.ps1`, the five annotation scenarios and the four private-access scenarios.
* **Follow-up** (`5794494`): phase 2's R115 rejected `@reflect` on any class that does not extend `StaticAnnotation`,
  which made a root of 9.1 written as `@reflect class C` an error. R115 now applies to annotation classes (those that
  extend `scala.annotation.Annotation`), which is what phase 2's negative fixture tests. It reads 8.2 and 9.1 together;
  the owner should confirm it.
* **Not run here: the corpus run**, red on `master` since `7a682cf` (CI run 46933626640: generated code for
  scala-library's `Product1`, `Tuple2` and others, from phase 2's annotation instances). Phase 2 fixes it on its side;
  this branch takes the fix with the next merge of `master`.

## 14. Commits

⟨COMMITS⟩

## 15. How to reproduce

From PowerShell in the project root (the thin client works only there on this machine); on a shell started before LLVM
was installed, set `$env:LLVM_BIN = "C:/Program Files/LLVM/bin"` for Scala Native.

```powershell
sbt --client "sbtScalaEeReflection/scripted"
```

```powershell
scripts/verify-sample.ps1
```

```powershell
scripts/verify-bsp.ps1 -SkipPublish
```

```powershell
sbt --client "linkCheck; noModuleLookup; scalaEeReflectionCompiler/test; q13Probe; ap0Phase1/reflectionReport"
```

```powershell
scripts/verify-incremental.ps1 -FreshCache -Batch
```

```powershell
scripts/verify-static.ps1 -Evidence target/evidence/static -FreshCache
```

```powershell
scripts/measure-phase1.ps1 -Tag phase3-after -Root <detached snapshot> -Parts clean,edit,static,native,bench
```

`scripts/generated-digest.ps1 -Out <file>` writes the digests the CI job `determinism` compares.
