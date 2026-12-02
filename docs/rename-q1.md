# Q-1: the final names of packages and artifacts

| | |
|---|---|
| Date | 2026-12-02 |
| Decision | The project owner's decision on Q-1 (`docs/ARCHITECTURE.md` 16.4): root package `com.anjunar.scalaee.reflection`; organisation `com.anjunar` unchanged; artifacts `scala-ee-reflection-api`, `scala-ee-reflection-runtime`, `scala-ee-reflection-compiler`; the sbt plugin, when phase 3 extracts it, `sbt-scala-ee-reflection`; and on Q-35, which the rename raised: win back the bytes of the class-file budget (section 5.2) |
| Branch | `claude/rename-q1-945b19`, cut from `master` at `2a6ab68`; commits `d20a19b` (packages), `f9b8125` (artifacts), `3e9a610` (CI step name), `1b3247a` (fix of the new ABI script), `a915b51` (this report, `docs/ARCHITECTURE.md`), `1812e42` (Q-35: generated code without generic signatures), and the commit that updates both for Q-35 |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 and 3.10.1 |
| Status | Done locally: every check green on Windows with Scala 3.9.0, the static checks also with 3.10.1; conformance output and registry dumps equal to `master`'s apart from the renamed names; the class-file budget of 14.4, missed by 5 bytes after the rename, met with a margin of 102 bytes after the decision on Q-35 (section 5); CI not run (nothing pushed) |

Evidence is in [`rename-q1-evidence/`](rename-q1-evidence/) as `.txt` files ([`README.txt`](rename-q1-evidence/README.txt)
lists them). Nothing was pushed or merged; `publishLocal` was not run. The records keep the names of their day:
`docs/ap0/**`, `docs/ap0r/**`, `docs/phase1/**`, `docs/platforms/**`, `docs/architecture-0.9-decisions.md`, every
evidence directory and `spikes/**` are unchanged.

## 1. Result

* **Renamed, with no change of behaviour.** Packages are under `com.anjunar.scalaee.reflection`, artifacts and module
  directories are `scala-ee-reflection-api`, `-runtime` and `-compiler`, project ids `scalaEeReflectionApi`, … (section
  2). Every check of the repository passes locally on Windows (section 4.1). Against `master`, every conformance
  output and registry dump is equal once the rename is applied to `master`'s text; the registry dumps of the fixture,
  the synthetic and the realistic module are byte-identical (section 4.2).
* **ABI stays 3** (section 3). A runtime and a module from different sides of the rename do not find each other at
  all, because the service name is the SPI's class name; `scripts/verify-abi-compat.ps1` now checks exactly that,
  against `2a6ab68` and `591cabe`.
* **The rename missed one budget, and Q-35 restored it.** The class file per generated class rose by 24 bytes to 4,505,
  5 over its budget of 4,500, because every generated class names `ClassMetadata` twice and the decided package is 12
  characters longer. The owner decided to win the bytes back: the plugin compiles generated code without generic
  signatures, which takes 107 bytes per class off: 4,397.9 bytes, with every result file unchanged (section 5).
* **Format headers stay** `anjunar-spec 2` and `anjunar-index 2` (section 6): they are a data format, not a name the
  decision covers, and changing them would be a format change.
* **Not verified:** CI on Linux and CI's Scala Next job, because nothing was pushed (section 4.3).

## 2. What was renamed

### 2.1 Packages and the names generated code links against

| What | Before (`master`, `2a6ab68`) | After |
|---|---|---|
| Root package and its subpackages `annotation`, `spi`, `internal`, `internal.quoted`, `runtime`, `compiler` | `anjunar.reflection` | `com.anjunar.scalaee.reflection` |
| Source directories (main, `scalajvm`, test) | `<module>/src/*/scala*/anjunar/reflection/` | `<module>/src/*/scala*/com/anjunar/scalaee/reflection/` |
| Superclass of every generated class, SPI calls in dispatch code | `_root_.anjunar.reflection.spi.ClassMetadata`, `.DefaultArguments`, `.ByNameCall`, `_root_.anjunar.reflection.PrivateAccess` | `_root_.com.anjunar.scalaee.reflection.spi.ClassMetadata`, … |
| Module class of a module | `anjunar.reflection.generated.<module id>.Module` | `com.anjunar.scalaee.reflection.generated.<module id>.Module` |
| Fixed name of `spi.ModuleList` (Scala.js, Scala Native) | `anjunar.reflection.generated.Modules` | `com.anjunar.scalaee.reflection.generated.Modules` |
| Service names the runtime looks up | `anjunar.reflection.spi.MetadataModule`, `anjunar.reflection.spi.ReflectionProvider` | `com.anjunar.scalaee.reflection.spi.MetadataModule`, `com.anjunar.scalaee.reflection.spi.ReflectionProvider` |
| The runtime's anchor provider (`Discovery.ModuleAnchor`) | `anjunar.reflection.runtime.NoMetadataModuleAnchor` | `com.anjunar.scalaee.reflection.runtime.NoMetadataModuleAnchor` |
| Directive annotations, as written and as the generator matches them | `anjunar.reflection.annotation.arrays`, `.notInherited`; `anjunar.reflection.PrivateAccess` | `com.anjunar.scalaee.reflection.annotation.arrays`, `.notInherited`; `com.anjunar.scalaee.reflection.PrivateAccess` |
| Their symbols inside encoded specifications | `anjunar/reflection/annotation/arrays#`, `…/notInherited#`, `anjunar/reflection/PrivateAccess#` | `com/anjunar/scalaee/reflection/annotation/arrays#`, … |
| Generator main class (build plugin, corpus run) | `anjunar.reflection.compiler.Main` | `com.anjunar.scalaee.reflection.compiler.Main` |
| Generator debug property | `anjunar.reflection.debug` | `com.anjunar.scalaee.reflection.debug` |
| Agent trace caller filter (`project/Ap0.scala`) | `anjunar.reflection.**` | `com.anjunar.scalaee.reflection.**` |
| Compile-time-only prefix of the forbidden-API scan | `anjunar/reflection/internal/quoted/` | `com/anjunar/scalaee/reflection/internal/quoted/` |

The fixtures' own packages (`com.acme…`, `synth…`, `real…`, `ext…`, `ann…`, `p1…`) are unchanged; their references to
the framework (imports, `@arrays`, `derives PrivateAccess`) and the two generators of fixture sources
(`scripts/GenerateSynthetic.java`, `scripts/GenerateRealistic.java`) and the probes (`scripts/AbiProbe.java`,
`scripts/BootstrapProbe.java`) follow the new package.

### 2.2 Resource and metadata paths

One scheme: a resource the framework owns lies under `META-INF/` followed by the root package as a path, as the
generated classes lie under the package as a path; a service file is named by the SPI class, as `ServiceLoader`
requires. The one exception is GraalVM's prescribed `META-INF/native-image/<organization>/<module>/`, which follows the
organisation (unchanged) and the module name (unchanged). Written into 5.4 and 9.2 of the architecture document.

| Path | Before | After |
|---|---|---|
| Module class | `anjunar/reflection/generated/<module id>/Module.class` | `com/anjunar/scalaee/reflection/generated/<module id>/Module.class` |
| Module list (9.3; not generated yet) | `anjunar/reflection/generated/Modules.class` | `com/anjunar/scalaee/reflection/generated/Modules.class` |
| Service file of a module and of the runtime's anchor | `META-INF/services/anjunar.reflection.spi.MetadataModule` | `META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule` |
| Service file of the runtime provider | `META-INF/services/anjunar.reflection.spi.ReflectionProvider` | `META-INF/services/com.anjunar.scalaee.reflection.spi.ReflectionProvider` |
| Build manifest (9.2; phase 3, not built yet) | `META-INF/anjunar/reflection/<module id>.manifest` | `META-INF/com/anjunar/scalaee/reflection/<module id>.manifest` |
| Native-image metadata (9.2; phase 5) | `META-INF/native-image/<organization>/<module>/reachability-metadata.json` | unchanged |
| Golden oracles | `ap0/*-metadata/src/main/scala/anjunar/reflection/generated/<id>/Module.scala`, `…/resources/META-INF/services/anjunar.reflection.spi.MetadataModule` | `ap0/*-metadata/src/main/scala/com/anjunar/scalaee/reflection/generated/<id>/Module.scala`, `…/resources/META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule` |

### 2.3 Artifacts and build

| What | Before | After |
|---|---|---|
| Artifact names (sbt `name`; JARs `<name>_3-<version>.jar`) | `reflection-api`, `reflection-runtime`, `reflection-compiler` | `scala-ee-reflection-api`, `scala-ee-reflection-runtime`, `scala-ee-reflection-compiler` |
| Module directories | `reflection-api/`, `reflection-runtime/`, `reflection-compiler/` | `scala-ee-reflection-api/`, `scala-ee-reflection-runtime/`, `scala-ee-reflection-compiler/` |
| sbt project ids | `reflectionApi`, `reflectionRuntime`, `reflectionCompiler` | `scalaEeReflectionApi`, `scalaEeReflectionRuntime`, `scalaEeReflectionCompiler` |
| Output directories | `target/out/jvm/scala-<v>/reflection-api/`, … | `target/out/jvm/scala-<v>/scala-ee-reflection-api/`, … |
| Planned modules (5.1, 5.2; documents only) | `reflection-sbt`, `reflection-tests`, `reflection-native-tests`, `reflection-benchmarks`; package `anjunar.reflection.sbt` | `sbt-scala-ee-reflection`, `scala-ee-reflection-tests`, `scala-ee-reflection-native-tests`, `scala-ee-reflection-benchmarks`; package `com.anjunar.scalaee.reflection.sbt` |
| Organisation, root project name, module ids | `com.anjunar`; `scala-ee-reflection`; `com_anjunar_<module>` | unchanged |

Every reference follows: `build.sbt`, `project/` (`ReflectionPlugin`, `Ap0`, `Ap0Corpus`, `ForbiddenApiScan`),
`scripts/` (`verify-static.ps1` unit step, `measure-phase1.ps1` JAR names, `verify-private-incremental.ps1` class
directory), `.github/workflows/ci.yml` (the two unit-test steps). Two printed texts name an artifact and changed with
it: the conformance main's line "discovered by scala-ee-reflection-compiler …" and the message for a missing runtime
provider. The forbidden-API scan labels its two framework targets `scala-ee-reflection-api` and
`scala-ee-reflection-runtime`. The temporary action cache of `verify-incremental.ps1` is now called
`scala-ee-ap0-action-cache-*`, like the other scripts' directories.

## 3. ABI

**ABI stays 3.** The SPI's package is part of the generated-code contract, and the runtime finds modules only through
the service name of its own `MetadataModule` class (`META-INF/services/<SPI class name>`, 9.3). A runtime and a module
from different sides of the rename therefore never meet: the runtime does not find the module, so its ABI check, which
runs on found modules only, can never see a module of the other side. A new ABI version would distinguish nothing that
the service name does not already separate; it would contradict ADR-028 (one version per generator release, the
runtime accepts exactly 3 until 1.0), change every golden module file and the "supports ABI 3 to 3" messages, and
nothing has been published under either name. The format version of the encoded text stays 2: its content changed only
where a framework symbol is written, which the format already allowed.

`scripts/verify-abi-compat.ps1` checks what is true now. It builds an old commit (default `2a6ab68`, the last commit
before the rename, also ABI 3, so that only the names differ) and this checkout, each with a private action cache, and
assembles registries with `scripts/AbiProbe.java`; for the old runtime it runs a copy of the probe with the old package
names, which it writes into its evidence directory.

| Check | What it shows |
|---|---|
| A1 | This runtime accepts this build's synthetic module (ABI 3), with its classes |
| A2 | This runtime does not find the old build's synthetic module: with that JAR on the class path in place of this build's, the registry assembles without error and holds no module and no class |
| B0 | The old runtime accepts its own synthetic module (control: the old probe and class path work) |
| B | The old runtime does not find this build's ext, phase-1 and domain modules: it assembles an empty registry |
| C | Why: the old synthetic JAR registers its module only under `META-INF/services/anjunar.reflection.spi.MetadataModule`, this build's four JARs only under `META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule` |

Before the rename the script showed rejections with the message that names the module and the supported range (old
module on the new runtime, new modules on the old runtime). That cannot happen across the rename any more; the message
itself stays pinned by `RegistryAssemblySuite` ("supports ABI 3 to 3"). The CI step is renamed accordingly ("ABI
compatibility across the rename of Q-1, with 2a6ab68").

Result: every check passes against `2a6ab68` (whose module declares ABI 3) and against `591cabe` (ABI 2), 11 of 11 each
([`abi-compat-2a6ab68-summary.txt`](rename-q1-evidence/abi-compat-2a6ab68-summary.txt),
[`abi-compat-591cabe-summary.txt`](rename-q1-evidence/abi-compat-591cabe-summary.txt)). The ABI-2 module of `591cabe`
is not found either, so neither the version nor the content of an old module matters any more; only the service name
does. The first run of each failed in check C alone, through a bug in the new script, not in the code: PowerShell
unrolled the one-element list of service files, and the check compared its first character. The listed files were the
expected ones; `1b3247a` fixes the script, and the runs above are with it.

## 4. Verification

### 4.1 The checks

All on Windows, from a clean `target/` and with a private, empty action cache for every sbt run; native images one at a
time with `-J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces`. The scenario scripts ran with
`-Batch` from a detached snapshot of the branch, so that their fixture edits could not meet another build.

Every check ran twice: on the rename (`f9b8125`, the ABI script at `1b3247a`) and again on the final code with the
decision on Q-35 (`1812e42`). The table gives the final run; where the first differs, it says so. The evidence files
without a suffix are from the final run, `*-before-q35.txt` from the first. The two runs agree: every static result
file of the final run is identical to the first apart from times
([`compare-q35-with-rename-3.9.0.txt`](rename-q1-evidence/compare-q35-with-rename-3.9.0.txt)), and every scenario, size and
corpus check gives the same result.

| Check | Result | Evidence |
|---|---|---|
| Unit tests (codec, registry assembly, descriptor layer, private access, error model) | 58 tests in 10 suites, 0 failed | `static-3.9.0-summary.txt` |
| Golden test, fixture and synth/edge, command line and build output | PASS, byte-identical to the regenerated oracles | `static-3.9.0-golden-test.txt`, `golden-oracles-vs-substitution.txt` |
| Forbidden-API scans: framework, generated classes, `PrivateAccess` expansions, synthetic module | 0 violations; no `invokedynamic` in generated code | `static-3.9.0-forbidden-api-scan*.txt` |
| Agent trace | only the two `ServiceLoader` resources, under their new names | `static-3.9.0-agent-reachability-metadata.json.txt` |
| Conformance main on the JVM and in a native image | 10 of 10 on both, result lines identical | `static-3.9.0-conformance-*.txt` |
| Registry dumps: fixture, synthetic module, realistic module (JVM and native image) | identical between JVM and native image | `static-3.9.0-summary.txt` |
| Calls over every member of the synthetic module (JVM and native image) | identical | `static-3.9.0-summary.txt` |
| No-module check (JVM and native image) | empty registry on both | `static-3.9.0-no-module.txt` |
| Extension corpus and private access, effective annotations, phase-1 and 1b checks (JVM and native image) | pass; JVM and native result lines identical (they differ only in the `#` diagnostic lines: times, executable size) | `static-3.9.0-ext-checks-*.txt`, `static-3.9.0-annotation-checks-*.txt`, `static-3.9.0-phase1-checks-*.txt` |
| Concurrent first access, phase-1 and synthetic modules (JVM and native image) | pass | `static-3.9.0-concurrency-*.txt` |
| Allocation per call (Graal JIT and C2) | 7 of 7 on both: 0 bytes per call, 24 for `newInstance` (the instance), as on `master` | `static-3.9.0-allocation.txt` |
| Error isolation in the generator (R4) | pass | `static-3.9.0-isolation.txt` |
| Size limit: a class with 1,000 members | pass | `static-3.9.0-large-class.txt` |
| Incremental scenarios of 14.3 (`verify-incremental.ps1 -FreshCache`) | 23 PASS; `s4b` FAIL as expected (R20, the script's `-Known s4b`), "unexpected: none", as on `master` and in phase 1b | `scenarios-incremental-summary.txt` |
| Effective annotations across modules (`verify-annotations-incremental.ps1`) | 5 of 5 PASS; restored state equals the baseline | `scenarios-annotations-summary.txt` |
| Private access, incremental and stale pairs (`verify-private-incremental.ps1`) | 4 of 4 PASS; restored state equals the baseline | `scenarios-private-summary.txt` |
| ABI across the rename (`verify-abi-compat.ps1`, against `2a6ab68` and `591cabe`) | 11 of 11 PASS against each: A1, A2, B0, B (three modules), C (five JARs); the old module is ABI 3 for `2a6ab68` and ABI 2 for `591cabe`. The first runs, with the script of `f9b8125`, failed check C only, through a bug in the script (a one-element list unrolled by PowerShell), fixed in `1b3247a` | `abi-compat-*-summary.txt` |
| Size limit: a module with 10,000 classes | pass: 10,001 described classes, registry bootstrap 147 ms on the JVM. Run with CI's `SBT_OPTS=-Xmx6g -Xss4M`; a first run with the sbt launcher's default heap ran out of memory in sbt's own JVM while compiling the 10,002 generated sources, which is why CI gives this job 6 GB | `size-large-module.txt` |
| Corpus run: Scala 3 library, scala3-compiler, scalatest-core | PASS: 1,537, 2,786 and 387 classes described, the generated code compiles with 0 errors | `size-corpus.txt` |
| Realistic module, class sizes (JVM) | pass: 1,088 described classes, 17,659 members | `size-realistic-stats.txt` |
| Scala 3.10.1: the static checks of CI's Scala Next job | every step green: unit tests, golden test against the 3.9.0 oracles (PASS), scans (0 violations), agent trace, conformance (10 of 10, JVM and native identical), fixture and synthetic dumps, calls, no-module, extension, annotation and phase-1 checks, concurrency, allocation, isolation, large class. Every result file identical to the 3.9.0 run except times and, in the scan report, the number of bytecode references checked in the framework (21,972 against 22,071 in the api, 8,356 against 8,437 in the runtime), which the other compiler version emits differently. Class file per generated class 4,397.9 bytes, as with 3.9.0 | `static-3.10.1-summary.txt`, `class-files-q35.txt` |

### 4.2 Against `master`

`master` at `2a6ab68` ran the same static script from a detached snapshot, the same way
([`static-master-2a6ab68-summary.txt`](rename-q1-evidence/static-master-2a6ab68-summary.txt)): every step green. Every
result file of the two runs was compared line by line, after the rename was applied to `master`'s text
([`compare-with-master-3.9.0.txt`](rename-q1-evidence/compare-with-master-3.9.0.txt)). **No difference is left that the
rename does not explain:**

* identical as they are: the registry dumps of the fixture (191 lines), the synthetic module (87,621 lines) and the
  realistic module (94,170 lines), each on the JVM and in the native image; the checks of the extension corpus, of
  effective annotations and of concurrency; the no-module check, the allocation report, the size limit of the large
  class, the scan of the synthetic module;
* equal once the names are renamed: the conformance output on the JVM and in the native image (one line, "discovered
  by scala-ee-reflection-compiler"), the agent trace (the two service resources), the phase-1 checks (two lines whose
  `NotInvocableException` message names the directive `@com.anjunar.scalaee.reflection.annotation.arrays`), the calls
  over every synthetic member (ten lines that name a framework exception class);
* equal once measured times and the column padding after a longer name are normalised: the scan report of the
  framework (its two targets are now called `scala-ee-reflection-api` and `-runtime`), the JVM and native wall times;
* the golden test's `encoded-bytes` totals: 12 bytes more for each framework symbol written into an encoded text (two
  in `ap0-ann-base`, one in `ap0-ext`, two in `ap0-phase1`), as in the oracles.

The golden oracles themselves ([`golden-oracles-vs-substitution.txt`](rename-q1-evidence/golden-oracles-vs-substitution.txt)):
107 of 115 files are identical to `master`'s under the plain text substitution; the other 8 differ only in the
checksum records of five encoded texts that contain a framework symbol (the classes `ann.base.Local`, `ext.Box`,
`p1.Point` and the module indexes of `ap0-ann-base` and `ap0-phase1`) and in three byte counts of the decoded models.
(The message of commit `d20a19b` miscounts them as "five encoded texts and two index texts"; it is three class texts
and two index texts, five in all.)

The native executables differ from `master`'s by −44 KiB to +12 KiB (−0.10 % to +0.08 %) with the final code, and by
−48 KiB to +4 KiB before Q-35, in both directions, with no growth with the number of described classes (the synthetic
dump executable: −8 KiB); generated class names did not change, and the framework's longer names are paid once
([`static-3.9.0-summary.txt`](rename-q1-evidence/static-3.9.0-summary.txt), lines `EXECUTABLE`).

The final code (`1812e42`) compares with `master` the same way, with no difference the rename does not explain
([`compare-with-master-3.9.0.txt`](rename-q1-evidence/compare-with-master-3.9.0.txt); the first run's comparison is
[`compare-with-master-3.9.0-before-q35.txt`](rename-q1-evidence/compare-with-master-3.9.0-before-q35.txt)).

### 4.3 Not done

* CI has not run on the branch (nothing pushed): Linux and the Scala Next job of CI are not verified for the rename.
* The incremental, annotation, private-access and ABI scripts ran with Scala 3.9.0 only, as in CI.
* The native measurement of 14.4 (`measureNative`, metadata per member) was not re-run: generated class names are
  unchanged, and the executables above show no per-class growth; the class-file measurement of section 5 was.

## 5. The class-file budget and Q-35

**The rename put the synthetic module 5 bytes over the class-file budget of 14.4; the decision on Q-35 brought it
102 bytes under.** The generated class file per described class, module class included, grew from 4,480.9 to 4,505.0
bytes with the rename; the budget is 4.5 KB (4,500 bytes, re-based on Q-21), and phase 1b left a margin of 19 bytes
([`class-files-synthetic.txt`](rename-q1-evidence/class-files-synthetic.txt)). Compiled without generic signatures it
is 4,397.9 bytes (section 5.2).

### 5.1 Where the rename's bytes are

Every generated class extends `ClassMetadata` and names it twice in its constant pool, as the
superclass (`com/anjunar/scalaee/reflection/spi/ClassMetadata`) and in the class's `Signature` attribute
(`Lcom/anjunar/scalaee/reflection/spi/ClassMetadata;`). Each name is 12 characters longer than before (`com/` and
`scalaee/`), so 1,112 of the 1,113 generated class files grow by exactly 24 bytes; `synth.edge.Edge`'s, which also
names `spi/ByNameCall`, by 36; the module class by 72. Nothing else changed: the `javap -v -p -c` listings of all 1,114 class files are identical
to `master`'s after the rename is applied to `master`'s text, except for the 16-byte `TASTY` attribute, the identifier
of the class's TASTy file, whose content contains the names.

This is a direct consequence of the decided package name, not of anything the rename could do differently. The rename
did not work around it, because that would have changed more than names; it was opened as **Q-35** for the owner:
re-base the budget by the 24 bytes the names cost, or win bytes back in the generated code. The other budgets are
unaffected in kind: the encoded specifications grow only where a framework symbol is written (three classes and two
module indexes of the fixtures, 12 bytes each), and the native metadata per member was not re-measured (see 4.3).

### 5.2 The decision on Q-35: no generic signatures in generated code

Scala 3.9.0 writes a `Signature` attribute for every class whose superclass is not `Object`, generic or not (a minimal
example of four classes, each with a plain abstract superclass, carries it in all four); for a generated class it is
the second copy of the SPI's name, and methods with a generic type, such as `classes: Array[Class[?]]`, carry one too.
The compiler option `-Xno-generic-signatures` suppresses them. Only Java compilers and Java reflection read them, and
generated classes are no API (ADR-004): nothing compiles against them, and nothing reads them reflectively.

**The owner decided to win the bytes back** (2026-12-02). Commit `1812e42` adds the option to the plugin's
generated-code passes (`Reflect`, `ReflectTest`; `project/ReflectionPlugin.scala`), not to the base configurations,
and to the corpus run's compilation of generated code, so that it compiles generated code the same way.

Result ([`class-files-q35.txt`](rename-q1-evidence/class-files-q35.txt)), measured from a clean build as part of the
static run of `1812e42`:

* The class file per generated class of the synthetic module is **4,397.9 bytes**, 107.2 less than after the rename
  and 83.0 less than on `master`; the margin to the budget is 102 bytes. 1,112 class files shrink by exactly 107
  bytes, the anonymous `ByNameCall` class of `synth.edge.Edge` by 108, the module class by 74.
* The `javap -v -p -c` listings of all 1,114 class files, with the constant pool, its indices, the `Signature`
  attributes and the generic forms of declarations set aside, differ only in each class's attribute count, one fewer:
  instructions and every other attribute are the same.
* Behaviour: every static check passes again, and every result file is identical to the run before the option, apart
  from times ([`compare-q35-with-rename-3.9.0.txt`](rename-q1-evidence/compare-q35-with-rename-3.9.0.txt)): conformance
  output, the registry dumps of the fixture, the synthetic and the realistic module on the JVM and in the native image,
  the calls over every synthetic member, the scans. The native executables differ by −8 KiB to +12 KiB, as between any
  two builds; the attribute does not reach the image.
* The golden test is unaffected: the option changes no generated source.

Where the option lives matters for phase 3: the published plugin must keep it in its generated-code passes, and a build
tool other than sbt (12.4) must compile generated code the same way to stay within the budget.

## 6. Leftovers of the old names outside the records

The repository was searched for `anjunar` in every spelling, for `reflection-api`, `reflection-runtime`,
`reflection-compiler` without the new prefix and for the old project ids, outside the records and outside this report
and its evidence, which compare old and new names by necessity ([`leftovers.txt`](rename-q1-evidence/leftovers.txt)).
What remains is on purpose:

| Leftover | Where | Why |
|---|---|---|
| Format headers `anjunar-spec 2` and `anjunar-index 2`, and the codec's test `startsWith("anjunar-")` | `SpecCodec` (`ClassHeader`, `IndexHeader`), its Scaladoc, the codec tests, every encoded text in the golden oracles, the samples of 4.4 and 10.9 | A data format, not a package or artifact name; the decision covers neither. Its prefix reads as the organisation `anjunar`, which stays. Changing it would be a format change: every encoded text changes, the reader would need to accept or reject the old header (a new format version), and every described class grows by the header's extra bytes, in the class file and the native image. Left for the owner if wanted. |
| Organisation `com.anjunar` and the module ids `com_anjunar_<module>` | `build.sbt`, every generated module, scripts that match module ids | The organisation stays (decision); the module id is derived from it (9.2). |
| `anjunar` in GitHub URLs | Appendix B of the architecture document | The owner's GitHub account. |
| `anjunar.reflection` in `scripts/verify-abi-compat.ps1` and `scripts/AbiProbe.java` | The old service file name (check C) and the copy of the probe for the old runtime | The script checks the behaviour across the rename, so it has to name the old side. |
| Old names in `docs/ARCHITECTURE.md` | The header's history note, 9.2's note on the former paths, 14.4's note on the class-file growth, the decided row of Q-1, 17.10 (state at the end of AP0, the first rename), E-19, E-24 and E-26 in Appendix A, the change log, "Anjunar CDI" in the context of ADR-023 | They describe what was true on their day, like the records. |
| `docs/ap0/**`, `docs/ap0r/**`, `docs/phase1/**`, `docs/platforms/**`, `docs/architecture-0.9-decisions.md`, `spikes/**` | — | Records, unchanged as asked. |
| Old `com.anjunar` artifacts `reflection-api_3`, `reflection-runtime_3` in the local Ivy repository | outside the repository | Left alone as asked; nothing here resolves them. |

The sbt plugin's own keys (`reflectionGenerate`, `reflectionModuleId`, the `Reflect` configuration, …) and the
generated class suffix `$$Reflection` are names of the build integration and the generated code, not of the old
package or artifacts, and are unchanged.
