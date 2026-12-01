# AP0 report: generator, build integration, verification and recommendation

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | AP0 of `docs/ARCHITECTURE.md` section 17, pieces 3 and 4: the generator `reflection-compiler`, its integration into the root build, verification against 17.6 and 14.3, the measurements of 17.5. Builds on piece 1 (`runtime-half.md`: API, runtime, conformance, hand-written metadata) and piece 2 (`sbt-wiring.md`: the sbt 2 wiring spike). Proxies are AP0-P and not part of this report (ADR-023). |
| Environment | Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2 (launcher 2.1.1, upgraded to 2.1.2 outside this session at about 09:18 during the measurements), Scala 3.9.0, MSVC 19.44, 28 logical CPUs |
| Status | All ten checks pass on the JVM and in a native image (Windows). Generated metadata is byte-identical to the hand-written oracle. Exit criteria 2 to 5 met; criterion 1 met on Windows, not run on Linux. 23 of 24 incremental scenario steps pass; the failing one is finding F1. On the synthetic module of 1,112 classes the second pass costs 2.6 to 18 times plain compilation and the metadata adds 45.6 MiB to the native executable. |
| Recommendation | **Go** for phase 1, with three conditions (section 1) |

Evidence (logs, snapshots, reports) is in [`docs/ap0/evidence/`](evidence/). File names below refer to that directory.

## 1. Result and recommendation

**Go**, on these conditions:

1. **Linux.** Exit criterion 1 asks for Windows and Linux. Only Windows was available. The first CI job of phase 1 must run `ap0GoldenTest`, `forbiddenApiCheck`, `ap0Native/agentTrace` and `ap0Native/nativeCompare` on Linux before the AP0 result is considered complete.
2. **Shrink the generated output before phase 1 builds on its shape.** Kill criterion 4 is the team's judgement; these are the numbers for it. On the synthetic module (1,112 described classes from 1,005 source files) the generator takes 2.9 to 9.8 s and the second pass 23 to 104 s, against 4.6 to 25 s of plain compilation: 2.6 to 18 times plain compilation, median about 7 times, on a machine shared with a parallel session (section 6.2). The metadata adds 45.6 MiB to the native executable, including the application classes it makes reachable (section 6.4). Both scale with what this AP0 layout generates per class: about 280 lines of source and 10 KB of bytecode, almost all of it the construction of `ClassSpec` as code (F6). ADR-017 anticipated exactly this ("a binary encoding fits behind `ClassMetadata.spec`"). Phase 1 should start by measuring a compact encoding of the specs, keeping only the dispatchers as code, against a budget the team sets (Q-14). Incremental builds are already cheap: about 1 s for the second pass and 3 s for the generator after editing one class.
3. **Finding F1 goes into phase 3 as a tracked risk with a mitigation.** After a change to the constructor of an annotation class, Zinc does not recompile the classes that use the annotation; their TASTy then no longer type-checks and the generator stops with an error. In the case tried the failure is loud and a clean build repairs it; variants that might go unnoticed (a renamed annotation parameter, for example) were not tested.

Reasons:

* **Every bet of AP0 holds for the slice.** Discovery from `.tasty` files with the TASTy Inspector and the shared `Quotes` conversion produces exactly the metadata that piece 1 wrote by hand, byte for byte (`m1-golden-test.txt`). `ServiceLoader` finds the generated modules in a native image built with `--exact-reachability-metadata` and no metadata file. The hidden `Reflect` configuration with the spike's amended wiring works in the real build.
* **Correctness under incremental builds** holds for every scenario of 14.3 the fixture allows, including the A-4 case (a value class becomes a class: same generated text, different bytecode) and deletion of a class by the generator itself. The one failure (F1) is outside the wiring: it is a gap in Zinc's tracking of annotation arguments that the generator makes visible.
* **No kill criterion is triggered** by a technical failure: `Quotes` supplied everything (with three documented quirks, F2, F4, F5); `ServiceLoader` works; the wiring works. Kill criterion 4 is a judgement. My assessment: the current output is too large to freeze, but its size is a layout decision the architecture already allows to change (ADR-017), not a property of the approach. That is a reason to change the encoding, not to revisit ADR-001.
* **The generator is small and testable**: about 1,330 lines of Scala, a command-line entry point, deterministic output, positioned diagnostics, and a golden test against the oracle.

## 2. What was built

### 2.1 The generator (`reflection-compiler`)

Package `anjunar.reflection.compiler`, Scala 3.9.0, depends on `reflection-api` and on `scala3-tasty-inspector` (`Provided`: the build supplies the inspector of the processed module's Scala version, 12.1, A-6).

| File | Stage of 4.1 | Content |
|---|---|---|
| `Extractor.scala` | 1 discover, 2 extract | TASTy `Inspector`. Walks package clauses and takes top-level `ClassDef`s; never enters method or value bodies, so local and anonymous classes are never seen. Skips `Synthetic` classes (synthesised companions), `<file>$package` wrappers and non-public classes; reports public nested classes (R104). Extracts kind, type parameters with bounds and variance, parents (from the `ClassDef` parent trees), base types (`This(cls).tpe.baseClasses.map(baseType)`), annotations, constructors (primary first, then public secondary ones), properties and methods in declaration order. All types go through the shared `TypeConversion` of `reflection-api`, with one override (F5). |
| `Model.scala` | 3 model | `ClassModel` and friends: the canonical `Type` values plus the fields of `ClassSpec`. Diagnostic codes. |
| `Generator.scala` | 4 validate, orchestration, output | Validation: a constructor or method whose dispatch cannot be rendered is kept as metadata, marked not invocable (index `-1`) and reported with its source position (R101); a property whose setter cannot be rendered becomes read-only (R105). Writes output deterministically: sorted, `\n`, UTF-8, no timestamps, no absolute paths; rewrites a file only when its bytes change, deletes before writing (sbt's cache may restore outputs as links), deletes everything it did not generate. Rejects module ids outside `[a-z][a-z0-9_]*` and duplicate classes. |
| `Renderer.scala` | 5 emit | Canonical `Type` to Scala source: `SymbolId` to rooted path, casts with type parameters replaced by their upper bounds (10.5), erased class literals for run-time classes (6.9), annotation literals, string literals that stay ASCII. Defines the renderable subset. |
| `Emitter.scala` | 5 emit | The metadata classes and the module class in exactly the shape of `runtime-half.md` section 8: `t<n>` locals in post-order of first use, named arguments one per line, typed array literals, `@switch` dispatch with one case per index, annotation instances numbered in the documented order. Above 100 classes the module index is filled by helper methods of 100 entries each, because one array literal would exceed the 64 KiB method limit (10.7). |
| `Main.scala` | command line (12.4) | `--classes --classpath --sources-out --resources-out --module-id [--diagnostics]`; exit code 0 or 1; report and diagnostics on standard output. `run(String[]): String` is the in-process entry point; it never calls `System.exit`. |

Diagnostics (12.5), one line each, `severity code path:line:column: message`, path as recorded in TASTy (relative to the source root):

| Code | Severity | Meaning |
|---|---|---|
| R101 | warning (info for inline methods) | Constructor or method not invocable: inline method; parameter or type-parameter bound outside the renderable subset; by-name parameter (F3); class type parameter with a bound that refers to type parameters. Abstract classes' constructors are not invocable without a diagnostic. |
| R102 | warning | Annotation argument outside the supported subset (8.6): structural value kept as `Unevaluated`, no typed instance |
| R103 | info | Java annotation skipped (ADR-022) |
| R104 | info | Nested class not described (AP0 describes top-level classes) |
| R105 | warning | Property described as read-only because its type cannot be rendered for the setter |

The diagnostics of the synthetic module's edge cases (`ap0/synthetic/src/main/scala/synth/edge/Edge.scala`) are in `m4-synthetic-diagnostics.txt`; all nine are the expected ones.

### 2.2 Build integration

* `project/ReflectionPlugin.scala` is the spike's plugin with the spike's recommendations applied: `analysis` tracking only (the `none` and `stamp` branches are gone), in-process generator in a cached class loader isolated from sbt (platform-loader parent, JARs copied to a content-addressed directory), inspector resolved through the hidden `ReflectTool` configuration for `scalaVersion`, `Reflect / compile` triggered by `Compile / compile`. Additions: module id by rule P9 from `moduleName` (`ap0_domain`, `ap0_app`, test passes `<id>_test`); a third declared output directory for the diagnostics file; generator diagnostics logged as sbt warnings; in-process runs serialised per class loader; the measurement task `reflectionBench`.
* `build.sbt`: `ap0Domain` and `ap0App` enable the plugin (`reflectionApi % "reflect->compile;runtime->compile"` for the domain, which does not use the API itself). The projects `ap0DomainMetadata` and `ap0AppMetadata` are gone; their directories remain as the oracle of the golden test and are on no classpath. `ap0Native` depends on `ap0App` and `reflectionRuntime` only. New: `ap0Synthetic` (not aggregated by `root`), `ap0GoldenTest`, `measureNative`, `ap0Synthetic/noModuleCheck` (F10), a scan of the synthetic module's generated classes.
* Run-time classpath of `ap0Native` (`m2-classpath-agent.log`): `ap0-native`, `ap0-app` and `ap0-domain` JARs (each with its generated classes and service file, `m2-jar-contents.txt`), `reflection-api`, `reflection-runtime`, `scala3-library` 3.9.0, `scala-library`. No JAR contains `META-INF/native-image`.

### 2.3 Changes to `reflection-api`, `reflection-runtime` and the fixture

| Change | Why |
|---|---|
| `TypeConversion`: `Seq[T] @internal.Repeated` becomes `Type.Repeated(T)` | Repeated parameters were silently turned into `Seq[T]` (F2) |
| `NotInvocableException` (7.5 lists it); `Constructor.newInstance` and `Method.invoke` throw it for index `-1`; SPI Scaladoc documents the `-1` convention | Not-invocable members must be marked, not dropped (4.2 item 6); the SPI has no field for it (D20) |
| `Conformance` check 01 no longer says SIMULATED; header line without "runtime half" | Discovery is real now |
| `reflection-runtime` names an anchor provider `NoMetadataModuleAnchor` in its own `META-INF/services/anjunar.reflection.spi.MetadataModule`; registry assembly iterates `ServiceLoader.stream()` and skips the anchor by `Provider.type()` without instantiating it | F10 (fixed): a native image with no module failed at start-up |

`publishLocal` was not run; the parallel proxy session keeps using the snapshots published before these changes. The API and runtime changes are additive (ABI 1 unchanged).

### 2.4 Scripts

| Script | Purpose |
|---|---|
| `scripts/sbtc.ps1` | One sbt command through the thin client, log saved to the evidence directory |
| `scripts/verify-incremental.ps1 [-FreshCache]` | Exit criteria 3 and 4, the scenarios of 14.3: edit, incremental `compile`, snapshot; clean build, snapshot; compare by content. `-FreshCache` restarts the server with an empty private action cache (section 7) |
| `scripts/GenerateSynthetic.java` | Writes the synthetic module (`java scripts/GenerateSynthetic.java ap0/synthetic/src/main/scala 1000`) |
| `scripts/measure.ps1` | The measurements of 17.5, from sbt's own task timings (server started with `-Dsbt.task.timings=true`) |

## 3. The ten checks of 17.4

| # | Requirement | JVM | Native image |
|---|---|---|---|
| 1 | Discover a compiled Scala class automatically | PASS, discovered by the generator from `.tasty` files | PASS |
| 2 | Extract type information and annotations | PASS | PASS |
| 3 | Resolve a parameterized property type | PASS | PASS |
| 4 | Constructor invoker | PASS | PASS |
| 5 | Property getter and setter | PASS | PASS |
| 6 | Method invoker | PASS | PASS |
| 7 | Register generated metadata automatically | PASS | PASS |
| 8 | Resolve the class by name and annotation | PASS | PASS |
| 9 | Identical tests on JVM and native image | PASS: result lines identical (`m3-compare.txt`), registry digest `cff413fd` in both, the same digest as with the hand-written metadata | PASS |
| 10 | No run-time reflection or class-path scanning | PASS: scan, agent trace | PASS: `--exact-reachability-metadata`, no metadata file |

Native output of the final run (`m3-final.log`, `m3-native-stdout.txt`); the JVM lines are identical (`m3-compare.txt`: `result lines identical: true`):

```text
AP0 conformance suite (anjunar-reflection)
[PASS] 01 discover compiled classes: 6 classes: AuditEntry, Conformance, Entity, Repository, User, UserRepository (discovered by reflection-compiler from the .tasty files of ap0-domain and ap0-app; metadata generated by the build)
[PASS] 02 type information and annotations: User is a Class extending Object with properties id, name, tags; @Entity(table = "users") structural and typed
[PASS] 03 parameterized types: tags: Map[String, Option[List[String]]] equals TypeToken; UserRepository as Repository[?]: [User]; TypeToken[List[A]] with A = User from scope: List[User]; without a token in scope: compile error
[PASS] 04 constructor invocation: com.acme.domain.User.<init>(id: UUID, name: String, tags: Map[String, Option[List[String]]]) -> User(name = Alice); one argument -> ArgumentCountException: com.acme.domain.User.<init>(id: UUID, name: String, tags: Map[String, Option[List[String]]]): expected 3 argument(s), got 1
[PASS] 05 property getter and setter: name read "Alice", wrote "Bob"; writing id -> ReadOnlyPropertyException: property com.acme.domain.User.id is read-only
[PASS] 06 method invocation: greet(String) -> "Hello Bob"; greet(Int) -> "BobBobBob"; greet(Int) with "3" -> ArgumentTypeException: com.acme.domain.User.greet(times: Int): parameter 'times' expects int, got java.lang.String; with null -> ArgumentTypeException
[PASS] 07 automatic registration: 2 metadata modules through ServiceLoader: ap0_app (ABI 1, 2 classes), ap0_domain (ABI 1, 4 classes)
[PASS] 08 lookup by name and annotation: find(com.acme.domain.User) ok; annotatedWith[Entity] = [AuditEntry, User]; ofInstance, subtypesOf[Repository[?]] and findObject ok
[PASS] 09 identical behaviour on JVM and native image: registry digest cff413fd over 6 classes; the JVM and native result lines are compared by ap0Native/nativeCompare
[PASS] 10 no run-time reflection or class-path scanning: checks 01-09 raised no reflection error; static proof: forbiddenApiCheck; native proof: this program as a native image built with --exact-reachability-metadata and no metadata file
RESULT: 10 passed, 0 failed
```

* **Forbidden-API scan** (`m3-forbidden-api-scan-fixture.txt`): `reflection-api` 121 class files, `reflection-runtime` 24 (25 after the F10 fix, `f10-regression.log`), generated `ap0-domain` 5 and `ap0-app` 3 with 0 `invokedynamic`; PASS, 0 violations (the 14 exempt findings are the compile-time `TypeLifter`, as in piece 1). The generated classes of the synthetic module are scanned as well (`m3-forbidden-api-scan-synthetic.txt`): 1,113 class files, 304,237 references, 0 `invokedynamic`, PASS. That scan found a real violation during development (F3).
* **Agent trace** (`m2-classpath-agent.log`): exactly the two `META-INF/services` resources of the provider interfaces; no reflection, JNI or serialization entry.
* **Native build**: options `-J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces` (`m3-native-image.args`); 25.5 s in the final run (22.7 s reported by `native-image`), 31.6 s during the measurements; executable 14,544,896 bytes, the same size as with the hand-written metadata of piece 1; 4,160 types, 4,477 fields and 19,912 methods reachable.

## 4. Exit criteria of 17.6

| # | Criterion | Result | Evidence |
|---|---|---|---|
| 1 | All ten checks pass on the JVM and in the native image, on Windows locally and on Linux | **Windows: met. Linux: not run** (no Linux machine; condition 1) | `m3-final.log`, `m3-compare.txt` |
| 2 | Native image without any metadata file, with `--exact-reachability-metadata` | **Met.** Options: `-J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces`; no `-H:ConfigurationFileDirectories`, no `META-INF/native-image` in any JAR | `m3-native-image.args`, `m2-jar-contents.txt` |
| 3 | Regenerating without input changes is byte-identical; a no-op `compile` runs neither the generator nor the compiler | **Met.** Two command-line runs into fresh directories are byte-identical to each other and to the oracle; `clean` + `compile` regenerates (generator ran) and every generated source, resource and class file of both modules (40 files) is byte-identical (s8r). A no-op `compile` logs no `reflectionGenerate` and no `compiling`, and no file changes content or modification time (s8, 40 files) | `m1-golden-test.txt`, `inc-summary.txt`, `inc-s8-*.log` |
| 4 | Editing `User` (add a property) and running `compile` updates the metadata; the result equals a clean build | **Met.** s1a: the generator wrote 1 file (`User$$Reflection.scala`, now with property `email`, getter and setter case 3); Zinc compiled 1 domain source, 1 generated source and 1 app source (Conformance uses `User`); all 40 files equal a clean build. The app's generator re-ran (its classpath changed) and wrote nothing | `inc-s1a-*`, `inc-s1a-User-Reflection.scala.txt` |
| 5 | The measurements of 17.5 are recorded | **Met** | section 6, `measure-summary.txt` |

## 5. Kill criteria of 17.6

| Finding that would kill | Observed | Assessment |
|---|---|---|
| `Quotes` cannot supply information the slice needs | Not observed. Everything the slice and the synthetic module need came from `Quotes`: trees, symbols, flags, positions, base types, annotation trees. Three surprises, all solvable inside `Quotes`: repeated parameters are `Seq[T] @Repeated` (F2), annotation trees contain default-getter calls (F4), constructor type parameters are separate symbols (F5). | Not triggered. No tasty-query spike needed. |
| `ServiceLoader` fails for Scala modules in the native image | Not observed: two generated modules and the runtime provider are found under `--exact-reachability-metadata` without metadata. | Not triggered (A-1 holds with generated modules). |
| The hidden configuration cannot be wired in sbt 2.1 | Not observed: the spike's wiring works unchanged in the real build, including A-4 (s6b). | Not triggered. |
| Generation plus second compilation costs a multiple of plain compilation on the synthetic module that the team judges unacceptable | It costs a multiple: 2.6 to 18 times plain compilation in seven clean builds, median about 7 times (plain compilation median 10.6 s, generator 4.7 s, second pass 69 s); see section 6.2 for the noise. Incremental edits: second pass about 1 s, generator 2.4 to 3.2 s. | For the team to judge (condition 2). My assessment: not acceptable as a fixed shape, acceptable as a starting point, because the cost comes from the volume of generated `ClassSpec` construction code (F6), which ADR-017 allows to replace by a compact encoding. Revisiting ADR-001 is not warranted before that encoding is measured. |

## 6. Measurements of 17.5

Method: phase times are sbt's own task timings (`-Dsbt.task.timings=true`): `Compile / compileIncremental` (plain compilation), `Reflect / reflectionGenerate` (generator, including the in-process call), `Reflect / compileIncremental` (second pass). Every build state measured was built for the first time (edits add a property with a random name) and `clean` makes sbt re-run tasks instead of restoring them. Native and time-to-first-descriptor numbers come from `measureNative`: five fresh processes per configuration. "Without metadata" is the same program on the same classpath with the module JARs replaced by their Compile class directories (no generated class, no service file).

**Reliability.** One machine (28 logical CPUs, 32 GiB), not isolated: during most of the measurements the parallel proxy session was running JMH benchmarks (visible in the process list), and other JVMs with heaps up to 12 GiB were running. That load is the most likely cause of the spread of the second pass (23 to 104 s for identical work); it was not proven. At about 09:18 the sbt launcher on this machine was upgraded from 2.1.1 to 2.1.2 outside this session. The running sbt server died; until the installer added `sbtn-x86_64-pc-win32.exe` at 09:21 the thin client could not start, and two one-shot runs started around 09:21 were terminated without any output and had to be repeated. With the 2.1.2 launcher the thin client works from PowerShell again (checked afterwards), still not from Git Bash. Measurements before 09:18 ran in one warm sbt server (`scripts/measure.ps1`, `measure-*.log`); the rest in one-shot `sbt --server -batch` processes (`measure-oneshot-*.log`, `measure-native.log`). Treat the compile times as ranges, not as benchmarks; the generator times, sizes and native start-up times are stable.

### 6.1 Generator time, cold and warm (`reflectionBench`, `m4-bench-*.txt`)

| Module | Classes | Cold: forked JVM (JVM start, class loading, run) | Cold: new class loader in the sbt server | Warm: cached loader, median of 5 (range) | Warm per class |
|---|---|---|---|---|---|
| `ap0-domain` | 4 | 1,033 ms | 1,060 ms | 50 ms (49 to 54) | 12 ms |
| `ap0-app` | 2 | 1,230 ms | 1,844 ms | 151 ms (146 to 173) | 75 ms |
| `ap0-synthetic` | 1,112 | 4,481 ms | 6,219 ms | 3,176 ms (2,838 to 5,972) | 2.9 ms |

For small modules the inspector's fixed cost dominates (`ap0-app` reads the domain JAR and `reflection-api` to resolve its references). In the build (`reflectionGenerate` task timing) the generator took 133 to 496 ms for `ap0-domain`, 179 to 443 ms for `ap0-app` and 2.9 to 9.8 s for the synthetic module.

### 6.2 Clean build: plain compilation, generator, second pass

Fixture, warm sbt server, three runs (`measure-fixture-*-build.log`), in ms:

| Run | domain compile | domain generator | domain 2nd pass | app compile | app generator | app 2nd pass | sbt total |
|---|---|---|---|---|---|---|---|
| 1 | 777 | 133 | 726 | 629 | 196 | 200 | 5,292 |
| 2 | 203 | 161 | 306 | 972 | 443 | 336 | 5,514 |
| 3 | 556 | 496 | 850 | 697 | 179 | 361 | 6,742 |

For six classes the phases are of the same order as plain compilation; sbt's own work (resolution, packaging, the Windows re-packaging of F7) is most of the total.

Synthetic module, 1,005 source files (14,390 lines), 1,112 described classes, 1,014 generated files (312,953 lines), in ms:

| Run | Heap of sbt | Plain compile | Generator | Second pass | sbt total | (generator + 2nd pass) / plain |
|---|---|---|---|---|---|---|
| server, run 1 (coldest) | 1 GiB | 24,631 | 6,874 | 72,362 | 107,544 | 3.2 |
| server, run 2 | 1 GiB | 5,524 | 4,411 | 35,398 | 49,864 | 7.2 |
| server, run 3 | 1 GiB | 4,579 | 2,881 | 69,206 | 79,246 | 15.7 |
| one-shot, run 1 | 4 GiB | 10,612 | 4,729 | 22,945 | 42,431 | 2.6 |
| one-shot, run 2 | 4 GiB | 4,875 | 3,037 | 83,392 | 93,985 | 17.7 |
| one-shot, run 1 | 1 GiB | 16,351 | 9,809 | 56,551 | 85,153 | 4.1 |
| one-shot, run 2 | 1 GiB | 13,200 | 5,362 | 104,439 | 126,076 | 8.3 |
| **median** | | **10,612** | **4,729** | **69,206** | | **about 7** |

The heap size makes no visible difference within this noise (sbt's default is 1 GiB). The second pass compiles 3,000 to 13,700 generated lines per second, plain compilation 590 to 3,100 source lines per second: the generated code is simple, there is just much more of it.

### 6.3 No-op build and incremental edit of one class

| | Fixture (three runs) | Synthetic (three runs) |
|---|---|---|
| No-op `compile`: generator and compiler | do not run | do not run |
| No-op `compile`: sbt total | 4.5 to 5.6 s, of which about 4.2 s is re-packaging two JARs (F7) | 2.8 to 3.4 s, of which 2.2 s is re-packaging `reflection-api` (F7) and 147 ms hashing the class directory |
| Edit one class (add a `val`): plain compile | domain 226 to 523 ms (1 source); app 378 to 1,685 ms (Conformance uses `User`) | 840 to 1,214 ms (1 source) |
| generator | domain 158 to 775 ms (1 file written); app re-runs, 188 to 541 ms, writes nothing | 2,446 to 3,240 ms for the whole module, 1 file written |
| second pass | domain 197 to 1,277 ms (1 source); app does not run | 960 to 1,387 ms (1 generated source) |
| sbt total | 4.5 to 7.7 s | 6.9 to 8.8 s |
| Revert the edit (a state built before: restored from the action cache) | 4.5 to 5.7 s | 8.9 to 10.5 s (restoring the cached outputs of both passes) |

### 6.4 Native image and time to first descriptor (`m4-measure-fixture.txt`, `m4-measure-synthetic.txt`)

| | Fixture (6 classes) | Synthetic (1,112 classes) |
|---|---|---|
| Native build with metadata | 31.6 s (25.5 s in the final run) | 38.0 s |
| Native build without metadata | 21.2 s | 19.8 s |
| Executable with metadata | 14,544,896 bytes (13.87 MiB) | 61,558,784 bytes (58.71 MiB) |
| Executable without metadata | 13,783,040 bytes (13.14 MiB) | 13,787,136 bytes (13.15 MiB) |
| Difference | 0.73 MiB | **45.56 MiB** |
| Code area / image heap, with | 6.66 / 6.81 MiB | 44.61 / 13.44 MiB |
| Code area / image heap, without | 6.07 / 6.69 MiB | 6.07 / 6.69 MiB |
| Reachable methods, with / without | 19,912 / 18,328 | 47,246 / 18,224 |
| Peak RSS of the image builder, with metadata | 2.05 GiB | 5.61 GiB |
| JVM: registry bootstrap, median of 5 | 78.8 ms | 210.4 ms (77.6 ms with an empty registry) |
| JVM: first descriptor with members, median | 100.9 ms | 236.5 ms |
| Native: registry bootstrap, median | 1.48 ms | 1.64 ms |
| Native: first descriptor with members, median | 1.55 ms | 1.74 ms |
| Process wall time, JVM / native, median | 247 / 40 ms | 341 / 26 ms |

Without metadata the application classes are unreachable from the program and are removed, so the difference contains the metadata **and** the application code that the dispatchers make reachable; a program that used all its classes directly would pay only part of it. AP0 did not measure the split. The "without metadata" native executables of these measurements failed at start-up (F10, fixed afterwards); their size and build time are valid. With the fix the same program starts with an empty registry, identically on the JVM and in the native image (`f10-no-module.txt`).

On the JVM, 1,112 index entries add about 130 ms to registry bootstrap in a cold process (interpreted index construction and class loading); in the native image they add 0.16 ms. 14.4 expects start-up not to grow beyond index decoding: true for the native image, and on the JVM the index itself is the cost.

### 6.5 Volume of generated code

| | Application (synthetic module) | Generated |
|---|---|---|
| Source files | 1,005 | 1,014 (1,013 class files plus the module) |
| Lines | 14,390 | 312,953 (module file 10,061) |
| Class files | 5.13 MB (1,119 files) | 10.84 MB (1,113 files) |
| TASTy | 1.92 MB | 16.15 MB, packaged in the JAR |
| One class, `C0501` (9 members, no companion) | 14 lines | 297 lines; `C0501$$Reflection.class` 10,205 bytes, its TASTy 15,090 bytes |

## 7. Incremental scenarios of 14.3

Run by `scripts/verify-incremental.ps1 -FreshCache` (summary `inc-summary.txt`). Every step: edit, incremental `compile`, snapshot of every compiled and generated file of `ap0-domain` and `ap0-app` (SHA-256 and modification time); `clean` of both modules and `compile`, snapshot; compare by content.

**About sbt 2's action cache.** sbt 2 restores the outputs of any input state it has built before, from its action cache, instead of running the tasks again. A step that returns to an earlier state (removing what the previous step added) is therefore served from the cache: neither the generator nor the compiler runs, and the result is the cached result of that state (marked "cache" below). The run used an empty private cache so that every *new* state was really compiled incrementally. For deletion, a separate step (s7d) deletes into a state that had never been built, so that the generator itself deletes the file.

| Step | 14.3 | Edit | Generator | Compiled (sources) | Generated files changed | vs clean |
|---|---|---|---|---|---|---|
| s8 | 8 | none | did not run | nothing | none, no file touched (40) | n/a: PASS |
| s8r | 8, 17.6 #3 | `clean`, then `compile` | ran (both modules) | all | none: byte-identical (40 files) | PASS |
| s1a | 1, 17.6 #4 | `User`: add `var email` | domain wrote 1; app re-ran, wrote 0 | domain 1, domain Reflect 1, app 1 | `User$$Reflection.scala` | identical, PASS |
| s1b | 1 | rename `email` to `mail` | domain wrote 1 | domain 1, Reflect 1, app 1 | `User$$Reflection.scala` | identical, PASS |
| s1c | 1 | remove it | cache | cache | `User$$Reflection.scala` back to baseline | identical, PASS |
| s2 | 2 | overload `greet(String, Int)` | domain wrote 1 | domain 1, Reflect 1, app 1 | `User$$Reflection.scala` (`greet(+2).`) | identical, PASS |
| s2r | 2 | remove it | cache | cache | back to baseline | identical, PASS |
| s3a | 3 | `@Entity(table = "people")` | domain wrote 1 | domain 1+1, Reflect 1, app 2, app Reflect 1 | `User$$Reflection.scala` | identical, PASS |
| s3b | 3 | add `@Entity` to `UserRepository` | domain wrote 3 | domain 2, Reflect 5, app 2, app Reflect 1 | `Module`, `User`, `UserRepository` | identical, PASS |
| s3r | 3 | restore | cache | cache | back to baseline | identical, PASS |
| s4a | 4 | supertype in the same module: `Repository.count` | domain wrote 1 | domain 1+1, Reflect 1, app 1 | `Repository$$Reflection.scala` only (declared members, ADR-012) | identical, PASS |
| s4b | 4 (variant) | `Entity` gets a second parameter with a default (and `Repository` is restored from s4a) | **failed**: inspector rejects `User.tasty` | domain 2+1 (`Entity`, `Repository`, then `UserRepository`), **not `User`** | none | **FAIL: finding F1**; the clean build recompiles `User` and `AuditEntry`, is correct and has no warning |
| s4r | 4 | restore | cache | cache | back to baseline | identical, PASS |
| s5a | 5 | introduce `type Tags = Map[...]`, use it in `User` | ran, wrote 0 (dealiased) | domain 2 | none; `Aliases$package` not described | identical, PASS |
| s5b | 5 | change the alias (`List` to `Vector`) | domain wrote 1 | domain 1+1, Reflect 1, app 1 | `User$$Reflection.scala` | identical, PASS |
| s5r | 5 | remove the alias | cache | cache | back to baseline | identical, PASS |
| s6a | 6 | add value class `Score`, property `User.score` | domain wrote 3 | domain 2, Reflect 3, app 1 | `Module`, `Score` added, `User` | identical, PASS |
| s6b | 6 | `Score` becomes an ordinary class | domain wrote 2 (`Score`, `Module`: parents changed) | domain 1+1, Reflect 3 | `User$$Reflection.scala` **unchanged**, `User$$Reflection.class` recompiled | identical, PASS: A-4 with the real generator |
| s6r | 6 | remove `Score` | cache | cache | back to baseline | identical, PASS |
| s7a | 7 | add class `Address` | domain wrote 2 | domain 1, Reflect 2 | `Module`, `Address` added | identical, PASS |
| s7b | 7 | delete it | cache | cache | `Address` removed (by the cache restore) | identical, PASS |
| s7c | 7 | add `Address` and `Phone` | domain wrote 3 | domain 2, Reflect 3 | `Module`, two added | identical, PASS |
| s7d | 7 | delete `Address`, keep `Phone` (new state) | domain wrote 1, **deleted 1** | domain Reflect 1 | `Module`, `Address` removed by the generator | identical, PASS |
| s7r | 7 | delete `Phone` | cache | cache | back to baseline | identical, PASS |

Not run:

* **14.3 scenario 4, member added to a superclass in an upstream module**: no class of `ap0-app` extends a class of `ap0-domain`. With ADR-012 (declared members only) the downstream metadata does not contain inherited members, so the expected effect is "generator re-runs, writes nothing, nothing recompiled"; the spike showed the mechanism with its dummy generator (scenario 6 of `sbt-wiring.md`). s4b is the cross-module variant the fixture allows (downstream generated code calls the upstream annotation constructor); it ran into F1 in the domain module before reaching the app module.
* **Test configuration** (`ReflectTest`): wired, no fixture has test classes; the spike's scenario 10 covers it.
* **Scala 3.10.1** (17.2): not built here; the spike's scenario 9 covers the generator mechanics on 3.10.1, not this generator.

## 8. Findings

**F1. Zinc does not recompile users of an annotation when the annotation class's constructor changes; the generator then fails on stale TASTy.** Adding a parameter with a default to `Entity` (s4b): Zinc's debug log (`inc-s4b-zinc-experiment.log`) shows `API change: com.acme.domain.Entity: modified names $lessinit$greater$default$2, apply, com;acme;domain;Entity;init;, schema` and then "no further invalidations": `User.scala`, which applies `@Entity(table = "users")`, is not recompiled. `User.tasty` keeps an annotation tree typed against the old one-parameter constructor. Bytecode does not care (a `StaticAnnotation` is not in the class file), but the TASTy Inspector re-types the tree and reports `wrong number of arguments ... expected: 2, found: 1`; the generator stops (it treats inspector errors as fatal and says why). A clean build compiles `User.scala` again; its tree then carries the default-getter call for the new argument and everything works. Consequences: the claim of 12.3 that "text determinism plus Zinc is enough" does not cover annotation classes; R8 has a second form (Zinc misses a change inside the *base* configuration, and the generator reads the stale result). Worse variants are plausible and untested: a renamed annotation parameter would leave a stale tree that names a parameter that no longer exists. Mitigations to evaluate in phase 3: report it upstream (Scala 3's dependency extraction should record the annotation constructor as a used name); until then the plugin can detect inspector errors and recompile the base configuration once, or the generator can skip and report the affected annotation instead of failing the module.

**F2. Repeated parameters reach the conversion as `Seq[T] @scala.annotation.internal.Repeated`.** The shared conversion dropped all `scala.annotation.internal` annotations (6.6 rule 6), so `xs: String*` became `Seq[String]`, and generated code called `target.varargs(seq)` without `*`, which does not compile. Fixed in `TypeConversion`: that annotation now yields `Type.Repeated(T)`. 6.6 should say so; the `TypeToken` macro is unaffected (a type argument cannot be repeated).

**F3. A call that passes an argument to a by-name parameter needs a closure.** Scala compiles the argument of `lazily(x: => Int)` to a lambda (`invokedynamic` to `LambdaMetafactory`, plus `$deserializeLambda$`), in any caller, so also in generated code. The forbidden-API scan caught it in the edge cases (`Edge$$Reflection`: 2 `invokedynamic` constants). Generated source cannot avoid it. AP0 marks such members not invocable (R101). This contradicts 10.3 ("By-name parameters: the already evaluated value is passed"). The architecture must choose: allow one lambda per by-name dispatch case (HotSpot spins a hidden class on first use; native image prepares it at build time), or keep by-name members not invocable.

**F4. Annotation trees contain what the typer filled in.** Omitted arguments appear as default-getter calls (`Entity.$lessinit$greater$default$2`); references to constants are folded (`weight = Limits.Max` arrives as `10`); named arguments keep `NamedArg` and are reordered to parameter order. The generator drops default-getter arguments (they were not written; the typed instance gets the default from the compiler again) and evaluates constant types. Without the first rule, adding a defaulted parameter to an annotation class would turn every existing use into an `Unevaluated` value without typed instance. Source order of named arguments is not recoverable from TASTy; `names` are in parameter order (8.1 says source order).

**F5. The primary constructor of a generic class has its own type parameters.** In TASTy the constructor's type-parameter clause declares symbols distinct from the class's (owned by `<init>`), and the constructor's parameter types refer to those. The shared conversion would have produced `Param("...#`<init>`().", 0)` for a constructor parameter of type `T`. The generator overrides `abstractType` to map them to the class's parameters by position. The conversion itself could do this (6.6 rule 7).

**F6. The volume of generated code dominates the second pass and the native executable.** 1,112 described classes produce 1,014 files with 312,953 lines (17 MB), against 14,390 lines of source: about 280 lines per class, most of it the `ClassSpec` construction with one named argument per line and fully rooted names; the module file alone has 10,061 lines. The second pass compiles these lines four to five times faster than plain compilation compiles source lines, but there are 22 times as many (6.2). The generated class files are twice the size of the application's (10.8 MB against 5.1 MB), and their TASTy (16.2 MB) is packaged into the JAR. In the native image the code area grows from 6.1 to 44.6 MiB (6.4). The readable, one-argument-per-line layout was right for golden files and debugging; for large modules the specs need a compact encoding (ADR-017's revisit condition), and the layout rules of `runtime-half.md` section 8 should then apply to the dispatchers only.

**F7. On Windows a no-op build costs seconds that are not the generator's.** sbt's task timings for a no-op `compile` (`measure-fixture-*-noop.log`) show `reflectionApi / packageInternal` and `ap0Domain / packageInternal` taking about 2.1 s each, although nothing changed. The spike traced the re-packaging to the action cache failing to re-sync JARs that the server holds open (sbt-wiring.md 4.7; the "N errors" in sbt's summary line). The constant 2.1 s per JAR, also seen for the metabuild's JAR in a fresh one-shot process (`measure-oneshot-heap1g.log`), was not investigated further. The generator and Zinc do not run (s8). On this machine a no-op build of the fixture takes about 4.5 s of sbt time for this reason alone.

**F8. sbt 2's action cache changes what "incremental" means in tests.** Returning to a previously built state is a cache restore, not an incremental compilation (observed in s1c, s2r, s3r, s4r, s5r, s6r, s7b and s7r, section 7). A test that wants Zinc and the generator to run must reach a new state. Because the cache is global by default (`%LOCALAPPDATA%\sbt\v2`), states built in earlier runs or in other checkouts would be restored as well; the verification therefore ran with an empty private cache (`SBT_LOCAL_CACHE`).

**F9. sbt reloads `build.sbt` only when it notices a change.** After a failed metabuild compilation, a later edit of `build.sbt` was not picked up until an explicit `reload` (seen once; not investigated).

**F10 (fixed). A native image without any `MetadataModule` provider failed at start-up; the JVM did not.** Under `--exact-reachability-metadata`, `ServiceLoader.load(classOf[MetadataModule])` on a classpath where no JAR names a `MetadataModule` provider threw `MissingResourceRegistrationError: Cannot access resource at path 'META-INF/services/anjunar.reflection.spi.MetadataModule'`, which surfaced as `ServiceConfigurationError: ... RuntimeProvider could not be instantiated` (`m4-native-without-metadata-stderr.txt`). The same program on the JVM got an empty registry: a JVM/native divergence for an ordinary situation (the runtime on the classpath before any module uses the plugin, or a test without metadata).

Fix, in `reflection-runtime`: a service file with only comments does **not** help: the image builder registers a `META-INF/services` file only if it names a provider (tried first: the new check still failed with the same error; the log of that attempt was overwritten by the passing run). The runtime therefore names an anchor provider, `anjunar.reflection.runtime.NoMetadataModuleAnchor`, in its own service file. Registry assembly iterates `ServiceLoader.stream()` and skips the anchor by `Provider.type()`, so it is never instantiated and never appears in `registry.modules`. No metadata file is added, so exit criterion 2 still holds. New check `ap0Synthetic/noModuleCheck`: the synthetic main on the runtime without any module, on the JVM and as a native image; both exit 0 with identical lines (`synthetic module: 0 described classes ...`, `f10-no-module.txt`). The full regression (golden test, both scans, agent trace, all ten checks on JVM and native, identical lines; check 07 still lists exactly `ap0_app` and `ap0_domain`) passes after the change (`f10-regression.log`).

## 9. Deviations from the architecture document

The deviations D1 to D13 and D15 to D19 of `runtime-half.md` section 6 still apply. D14 (hand-written metadata projects) is replaced by D25.

| # | Document | Implemented | Reason |
|---|---|---|---|
| D20 | 10.1, 4.2 item 6: not-invocable members are "marked"; `ClassSpec` has no field for it | `ConstructorSpec.index` / `MethodSpec.index` = `-1`, no dispatch case, `NotInvocableException` from the runtime; the reason is in the build diagnostics only | Additive within ABI 1; a reason field needs an ABI step |
| D21 | 4.2 item 3: "the generator builds `ClassSpec` values in memory" | A generator-side model with the same fields; the types in it are the canonical `Type` values | `ClassSpec` holds `Class[?]` values and dispatch indexes, which exist only as source text at build time |
| D22 | 12.4: settings file in, diagnostics file out | Options `--classes --classpath --sources-out --resources-out --module-id --diagnostics` | The only setting in AP0 is the module id |
| D23 | 9.2: "nested classes inside" the top-level file | Top-level classes, traits and objects only; nested classes reported (R104) | The task's discovery rule; nested classes are phase 1 |
| D24 | 10.3: by-name arguments are passed evaluated | Members with by-name parameters are not invocable | F3, ADR-006, 13.1 |
| D25 | 17.2 | `ap0/domain-metadata` and `ap0/app-metadata` are golden oracles only, on no classpath; new `ap0/synthetic`, `scripts/`, `docs/ap0/evidence/` | The task of this piece: generated metadata everywhere, hand-written files only as oracles |
| D26 | 9.2: module index as chunked string constants | Array literal up to 100 classes, helper methods of 100 entries above | D2 of piece 1; the split avoids the 64 KiB limit (10.7) |
| D27 | 12.2: `reflectionReport` | Diagnostics in the sbt log and in `target/.../reflect-diagnostics/<config>/<module id>.txt` | 17.7: "diagnostics beyond a plain list" are out of scope |
| D28 | 8.1: `names` in source order | Parameter order | F4: the typer reorders named arguments |
| D29 | 17.6 #1: Linux | Windows only | No Linux machine |
| D30 | 6.9: run-time class of an opaque-type parameter is the underlying class | Opaque types do not render (the `Type` model has no underlying type); such members are not invocable | Opaque types are phase 4 |
| D31 | 6.9: erasure | Unions and intersections erase to `Object` for argument validation | A simplification; the generated cast is still the precise type |
| D32 | 9.1: enums | An enum class is described (kind `Enum`, its constructor present with index `-1`, abstract); its companion object, which holds the cases, is not described: it is compiler-generated and the discovery rules skip it | Enums are phase 1 |
| D33 | 9.2: a module contributes one service-file line naming its module class | `reflection-runtime` itself names an anchor provider in `META-INF/services/anjunar.reflection.spi.MetadataModule`, which the registry skips by type | F10: keeps the resource registered in native images when no module has metadata |

## 10. Proposed corrections to the architecture document

Consolidated from `runtime-half.md` section 7 (RH-P*n*), `sbt-wiring.md` (SW, with section) and this report (AP0). `docs/ARCHITECTURE.md` was not edited.

| # | Section | Problem | Proposal | Source |
|---|---|---|---|---|
| 1 | ADR-007 | "lookups through `MethodHandles.Lookup`" reads as "any reference"; every lambda and every indy string concatenation references `Lookup` | Forbid calls on `Lookup` and of `lookup`/`privateLookupIn`/`publicLookup`; bootstrap signatures are not lookups | RH-P1 |
| 2 | 13.1 rule 2 | Alias givens without parameters are lazy vals | "No `lazy val` and no alias `given` without parameters" | RH-P2 |
| 3 | 2.3, ADR-006, 13.1 | Unclear whether framework code may use lambdas and indy string concatenation | Decide; AP0 allows both in api and runtime and enforces zero `invokedynamic` in generated code, which rules out string interpolation there | RH-P3 |
| 4 | 10.3 vs ADR-006, 13.1 | Calls with by-name arguments need a closure in generated code | Decide: one lambda per by-name dispatch case, or by-name members not invocable (AP0) | AP0 F3 |
| 5 | 6.3, 8.1 | `Type.Annotated` and `Nested` hold the non-structural `Annotation` | Structural `AnnotationData` | RH-P4 |
| 6 | 6.3 | `Lambda` parameters have no binding scheme | De Bruijn-style indexes, names out of equality | RH-P5 |
| 7 | 6.6 rule 3 | "Canonical order" undefined | Order by a canonical rendering with full `SymbolId`s | RH-P6 |
| 8 | 6.6 rules 5, 6 | Repeated parameters are `Seq[T] @internal.Repeated` in typed trees; dropping internal annotations loses them | Rule 6 exempts `internal.Repeated`, which yields `Repeated(T)` | AP0 F2 |
| 9 | 6.6 rule 7 | Constructor type parameters are separate symbols | The conversion maps a constructor's type parameter to the class's parameter of the same position | AP0 F5 |
| 10 | 7.2 | `baseTypes` "linearisation" ambiguous | Include the class itself and `Object`/`Matchable`/`Any` | RH-P7 |
| 11 | 9.2, ADR-004 | `<Class>$$Reflection` does not cover objects | `<simple binary name>$$Reflection` in `<top-level class>$$Reflection.scala` | RH-P8 |
| 12 | 5.4, 9.2 | Module id derivation unspecified | `[a-z][a-z0-9_]*` from `moduleName`; test passes `<id>_test`; consider including the organisation | RH-P9, AP0 |
| 13 | 4.4, 10.1 | Index conventions, numbering of annotation instances, `T` of `ClassMetadata` unspecified; no marker for not-invocable members | Adopt the `spi` Scaladoc, including index `-1` for not-invocable constructors and methods; consider a reason field in the next ABI | RH-P10, AP0 D20 |
| 14 | 4.4 | Example shape outdated (imports, no `new`, unrooted `classOf`) | Show the AP0 shape | RH-P11 |
| 15 | 8.1, 8.6 | "Explicit arguments in source order" is not what TASTy holds | Explicit = not a default-getter call; order = parameter order; constant references count as literals | AP0 F4 |
| 16 | 12.3, R8 | "Text determinism plus Zinc is enough" does not hold after changes to annotation classes | State the exception, add F1 as a risk with mitigation (upstream report; retry with recompilation, or per-annotation degradation) | AP0 F1 |
| 17 | 12.1 | Class directory entry of the pass without Zinc analysis lets generated bytecode go stale (A-4) | The entry carries the base configuration's analysis (`Classpaths.analyzed`) | SW 4.8 |
| 18 | 12.1 | Not stated: `Reflect / compile` is triggered by `Compile / compile`; inputs of the cached task are uncached tasks; outputs are declared directories under `target/out`; files restored from the cache may be links, so the generator deletes before writing | Add to 12.1 | SW 3.3, 4.1, 4.2 |
| 19 | 12.1 | The generator runs in an isolated in-process loader; on Windows it must load copies of the JARs | Add | SW 3.3 |
| 20 | 16.3 | A-3 and A-6 are assumptions; A-4 is refuted as written | A-3 verified (AP0, Windows); A-4 verified with the amended wiring (spike s5, AP0 s6b); A-6 verified for 3.10.1 with the spike generator, the tool configuration is required | SW 7, AP0 |
| 21 | 16.3, 1 | A-1, A-2 marked as assumptions | Verified for generated modules on Windows with GraalVM 25.3.4.1; Linux pending | RH-P19, AP0 |
| 22 | 16.3 | A-5 "whole-module extraction is fast enough" | Verified at 1,112 classes: 2.8 to 3.2 s warm (2.9 ms per class), 4.5 s in a fresh JVM. It is the largest part of an incremental edit (2.4 to 3.2 s of 7 to 9 s), which keeps Q-13 relevant for larger modules | AP0 6.1, 6.3 |
| 23 | 10.7, ADR-017, R1, R7 | The module index hits the 64 KiB method limit at a few hundred classes; the specs as code cost about 280 lines and 10 KB of bytecode per class, the second pass 2.6 to 18 times plain compilation, and 45.6 MiB of native executable for 1,112 classes | Split the index from a fixed size on (AP0: 100). ADR-017's revisit condition is met: move `ClassSpec` construction to a compact encoding decoded by the runtime and keep only dispatchers as code; set budgets for second-pass time and executable size per class (Q-14); R1 and R7 have materialised for scope `All` | AP0 F6 |
| 24 | 12.4 | The command-line contract is abstract | Document the options and the report format (exit code, a vertical bar, the summary line, then one diagnostic per line) | AP0 D22 |
| 25 | 12.5 | No diagnostic codes | Adopt R101 to R105 or a successor scheme | AP0 |
| 26 | 14.3 | sbt 2's action cache serves previously built states | Scenario tests use a private empty cache and say which steps are cache restores; scenario 4 needs a fixture with a cross-module subclass | AP0 F8 |
| 27 | 14.1 L1, L6, R13 | A generator defect surfaced as a compile error in generated code (F2) and a lambda in generated code (F3), both only in edge cases | L1 compiles generated code for an edge-case corpus and runs the scan on it (AP0 does this with `synth/edge`) | AP0 |
| 28 | 13.5 | Agent row: how to restrict recording | Caller filter on framework and application packages; expected result: the two service resources | RH-P13 |
| 29 | 6.9, 10.3 | `isInstance` fails for primitive classes; erasure of unions, intersections and opaque types unspecified | Compare primitives through their boxes; unions and intersections validate against `Object` (or their erased LUB); opaque types need the underlying class in the model | RH-P14, AP0 D30, D31 |
| 30 | 9.3 | Index entry "run-time class" would load application classes | Binary names | RH-P15 |
| 31 | 9.4 | `ModuleInfo` undefined; no lookup by `SymbolId` | `ModuleInfo(id, abiVersion, classes)`, `bySymbol` | RH-P16 |
| 32 | 17.2 | Layout lacks oracle, synthetic module, scripts, evidence; `ap0/native` dependencies | Update (D25) | RH-P17, AP0 |
| 33 | 17.4 | Check 9 cannot be decided inside the program | The harness compares outputs; the program prints a registry digest | RH-P18 |
| 34 | 12.1, E-17 | sbt 2 on Windows: thin client fails from Git Bash; side-effecting tasks need `@transient` keys; JARs held open force re-packaging on every command ("N errors"), about 2 s per JAR (F7) | Record in the build notes; report the JAR locking upstream | RH-P20, SW 4.7, AP0 F7 |
| 35 | 13.2 | "Binary includes Java deserialization" for an image whose framework code does no serialization | Investigate in phase 6 | RH-P21 |
| 36 | ADR-016, 3.1 | Calling `java.lang.classfile` from Scala 3.9.0 crashes the compiler | Moot for the generator since ADR-022; keep Class-File API code of build tools (the scan) in Java sources | RH-P12 |
| 37 | 12.1, 12.2 | `exportJars := false`, BSP and IDE import of the hidden configurations (A-11), service-file collisions with user resources, generated TASTy in the JAR, sbt 1.x (Q-3) | Phase-3 items | SW 9 |
| 38 | 12.3, Q-13 | Every change re-runs the generator over the whole module, and hashing the class directory reads every file on each command | Keep Q-13 open: for 1,112 classes the generator re-runs in 2.4 to 3.2 s per edit, and hashing the class directory costs about 150 ms per command | SW 9, AP0 |
| 39 | 9.1, 7.4 | Enum cases, nested classes, `$package` wrappers | State: wrappers skipped; nested classes and enum cases are phase 1 | AP0 D23, D32 |
| 40 | 13.2, ADR-005, 4.5 | `ServiceLoader` without any provider file fails in a native image under exact metadata, while the JVM yields an empty registry | The runtime names an anchor provider in its own service file and skips it by `Provider.type()` (done in AP0; a comment-only service file is not registered by the image builder); conformance covers "no module" (`ap0Synthetic/noModuleCheck`). State in 13.2 that service files are registered only when they name a provider | AP0 F10 |

## 11. Open issues

* **Linux** (condition 1).
* **Compact spec encoding** and budgets (condition 2, correction 23); the split between metadata and newly reachable application code in the native executable (6.4) was not measured.
* **F1** mitigation and an upstream report to Scala 3 / Zinc.
* **F3** decision (correction 4).
* **Compile-time measurements on a quiet machine**: the second-pass numbers of 6.2 are ranges from a shared machine.
* **sbt on this machine**: resolved. The thin client was unavailable for a few minutes during the launcher upgrade to 2.1.2 (09:18 to 09:21); with launcher 2.1.2 it works from PowerShell and still fails from Git Bash. `sbt --server -batch` works from both.
* **Large classes**: 10.7 also requires splitting dispatch switches and `spec` above thresholds; only the module index is split. A synthetic class with 1,000 members was not tried.
* **Deprecation warnings**: generated code that calls deprecated members would make the compiler warn in generated sources; not observed in AP0, not handled.
* **Generator error isolation** (R4): one bad TASTy file stops the whole module (F1); per-class isolation is not implemented.
* **Diagnostics without position**: diagnostics whose symbol has no position fall back to the `.tasty` path.
* The native-image warnings ("2 warnings") and the deserialization note of piece 1 are still unexplained.
* The spike's open items (correction 37) are unchanged.

## 12. How to reproduce

One-shot runs, from Git Bash or PowerShell in the project root (this is how the final evidence `m3-final.log` and `measure-native.log` were produced):

```text
sbt --server -batch compile ap0GoldenTest forbiddenApiCheck ap0Synthetic/forbiddenApiCheck ap0Native/agentTrace ap0Native/nativeCompare
sbt --server -batch ap0Native/measureNative ap0Synthetic/measureNative
sbt --server -batch ap0Synthetic/noModuleCheck                     # F10: runtime without any module, JVM and native
sbt --server -batch -Dsbt.task.timings=true "ap0Synthetic/clean" "ap0Synthetic/compile"
java scripts/GenerateSynthetic.java ap0/synthetic/src/main/scala 1000      # only to regenerate the synthetic sources
```

The scenario and measurement scripts drive a long-running sbt server through the thin client, from PowerShell (the thin client does not work from Git Bash on this machine, with launcher 2.1.1 or 2.1.2):

```powershell
scripts/verify-incremental.ps1 -FreshCache
scripts/measure.ps1 -Parts fixture,synthetic,bench   # server started with -Dsbt.task.timings=true, see the script header
```
