# Phase 6a-X: platforms, Scala Next and CI

Report of session 6a-X of phase 6: the open platform, Scala Next and CI items of every phase so far. Scala Native
checked (no support promise, N6), Scala.js with Scala Next, Scala 3.10.1 wherever it had not run, the 16 class files of
the determinism job, a static check of collection types on the runtime path, a complete CI, and the bootstrap on
Node.js.

Branch `claude/phase6a-platforms-cf9455`, cut from `master` at `5345ed4`; pushed, not merged. Commits:

| Commit | Content |
|---|---|
| `4fcfe05` | Work item 4: Scala and Java sources LF in every working tree; the determinism job compares class files |
| `a113fac` | Work items 1, 3, 5, 6, 7: Scala Native check suites, sample and scripted test; `collectionUsageCheck`; Scala version parameters; CI jobs; `verify-static.ps1 -Batch` |
| (later commits) | See section 11 |

Evidence is in `docs/phase6/evidence/platforms/` (`.txt`; user paths replaced by `<scratch>`, `<worktree>`, `<home>`,
`<temp>`, `<runner>`). Markers: **[V]** verified by me in this work, with the evidence named; **[D]** from
documentation (`docs/ARCHITECTURE.md`, earlier reports, the Scala Native or Scala.js documentation); **[A]** assumed,
not tested.

Toolchain of every local run: Windows 11, GraalVM for JDK 25 (25.0.4.1), sbt 2.1.2, Scala 3.9.0 and 3.10.1, Scala.js
1.23.0, Scala Native 0.5.13 with LLVM 23, Node.js 26.4.0. CI: GitHub's `ubuntu-latest` and `windows-latest`.

---

## 1. Head table

| # | Work item | Result |
|---|---|---|
| 1 | Scala Native: sample, scripted test, check suites, proxies, `TrieMap`, CI job | Built. Ten suites as Scala Native executables, identical to the JVM but for four pinned lines; registry dumps identical; sample and scripted test pass; `TrieMap` links and works; CI job `scala-native` (Linux) **[V]** |
| 2 | Scala.js with Scala 3.10.1 | `jsConformance` (with the phase-4 suite) is a step of the new job `scala-next-platforms` — green in CI run 47166175753 **[V]** |
| 3 | Scala 3.10.1 wherever missing | Scenarios, ABI run, scripted tests, samples, corpus, link check, `phase5Platforms`, `oracleCheck`, phase 3/4 checks: parametrised and in CI — all green in CI run 47166175753; the corpus run needed one fix (`@preview`, section 10.2) **[V]** |
| 4 | Determinism: the 16 class files | Cause found: TASTy positions of an inlined api method in a CRLF checkout. Fixed by `.gitattributes`; the job now fails on any class-file difference **[V]** |
| 5 | Collection-type check | `collectionUsageCheck`: 309 pinned uses in api and runtime; in `verify-static.ps1` and the `checks` job **[V]** |
| 6 | CI complete | Link check, oracle, `phase5Platforms` and `jsConformance` on Windows too; three new jobs; 15 jobs in all — 16 jobs, all green in CI run 47166175753 **[V]** |
| 7 | Bootstrap on Node.js; `-Batch` paths | 11.8 ms median with `fullLinkJS` for 1,112 classes **[V]**; `verify-static.ps1 -Batch` through `SbtClient.ps1` |

CI run of the branch: 47166175753 (head `efab767`), all 16 jobs green; later commits change `scripts/verify-static.ps1` and this report only, which no CI job runs.

---

## 2. Work item 1: Scala Native

### 2.1 Check suites

`ap0ScalaNative/scalaNativeConformance` (`project/NativeCore.scala`, projects `ap0Sn*` in `build.sbt`) does for Scala
Native what `jsConformance` does for Node.js. Every fixture is compiled for Scala Native under the JVM project's name,
so that module ids and registry are the same; every checks main is linked with `nativeLink` (debug mode, Scala Native's
default) as a program of its own, with the module list the plugin generates. Each suite runs on the JVM and as the
executable; then the full registry dump of the same class path on both; the lines are compared with the comparison of
`JsCore`, now parametrised by platform and pins. One normalisation applies to the dumps, as in the link check: array
class names (`[I` against `scala.scalanative.runtime.IntArray`) become `<array>` (13.7) **[V]**
(`scala-native-core.txt`, `scala-native-core-output.txt`):

| Suite | Lines | Identical | Pinned | Skipped | Dump lines, identical |
|---|---|---|---|---|---|
| AP0 conformance | 12 | 11 | 1 | 0 | 192 |
| Effective annotations | 14 | 14 | 0 | 0 | 631 |
| Phase 1 and 1b | 53 | 52 | 1 | 0 | 2,107 |
| Concurrent first access, 32 threads | 9 | 9 | 0 | 0 | (no dump) |
| Phase 2 | 18 (+9 skip lines) | 18 | 0 | 9 | 1,442 |
| Extension corpus, private access | 16 | 16 | 0 | 0 | 363 |
| Synthetic module (1,112 classes) | 2 | 2 | 0 | 0 | 87,622 |
| Property-shaped members | 11 | 11 | 0 | 0 | 281 |
| Phase 5, generated proxies | 21 | 19 | 2 | 1 | 1,516 |
| Phase 4, type system | 60 | 60 | 0 | 0 | 858 |

The four pinned lines, each with its reason in `NativeCore.pinned`:

* AP0 check 09, the registry digest: the digest is over description lines that name the run-time class of `main`'s
  parameter, `[Ljava.lang.String;` on the JVM, `scala.scalanative.runtime.ObjectArray` natively (13.7, array classes).
* Phase-1 check 11, `newArray`: on Scala Native every array of references is an `ObjectArray` without an element class.
  The check tests the element class only where the platform has one (a new member `arrayComponentTypes` of the checks'
  `Platform` seam, false on Scala Native) and prints the class names, `Point[] 3 Pair[] 2` on the JVM, `ObjectArray 3
  ObjectArray 2` natively. `newArray` itself creates arrays of the right length that hold the elements **[V]**.
* Phase-5 checks 09 and the result line: Scala Native compiles no Java sources (7.4), so the Java interface `JNamed`, the
  class `Counter` that implements it, and the shape `[Counter, JNamed]` exist on the JVM only; check 12 prints `[SKIP]`.
  These are the same lines `phase5Platforms` pins (generated proxies, milestone 5) **[V]**.

Phase 2's Java checks 16 to 24 print `[SKIP]` with their reason, as on Scala.js (a Scala Native copy of the Scala.js stub
`JavaClassChecks`). Left out, as on Scala.js: the allocation check (it reads `ThreadMXBean`), the benchmarks, the
`ServiceLoader` access of the extension corpus. Unlike Scala.js, Scala Native runs the concurrency check of 9.7 (32
threads, one registry, identical descriptors: passes) and keeps `p1/Statics.scala` in the phase-1 fixture: `p1.Counters`
with its `@static` field links and is described as on the JVM, line for line in the dump **[V]**. Whether its value can be
read natively is not checked: no check reads it **[A]**.

The run takes about 5 minutes locally from a warm build (ten links of about one minute each, in parallel); the
executables are 4.8 to 5.6 MB, the synthetic module's 12.2 MB **[V]**.

### 2.2 Generated proxies on Scala Native

The phase-5 suite was already linked and run natively by `phase5Platforms` (generated proxies, milestone 5). It is also
the suite "phase5" above, with its registry dump, which `phase5Platforms` did not compare **[V]**.

### 2.3 Sample and scripted test

* `samples/hello-native`: one `addSbtPlugin` line next to `sbt-scala-native`, `enablePlugins(ScalaNativePlugin,
  ScalaEeReflectionPlugin)`, the sources of `samples/hello-js`. `scripts/verify-sample-native.ps1` publishes, copies it to
  a fresh directory with a private action cache, runs `nativeLink; run`, and checks the classpath (api and runtime
  `_native0.5_3`, nothing else) and the five lines the Scala.js sample prints **[V]** (`sample-hello-native.txt`).
* Scripted test `reflection/scalanative`, the counterpart of `reflection/scalajs`: two modules, NIR of the metadata and
  the manifest in the JAR, no module list, no proxies, no native-image metadata in it; the linked executable prints the
  registry **[V]** (`scripted-scalanative.txt`). The plugin needed no change for Scala Native.

### 2.4 `TrieMap` on Scala Native

Generated proxies 11.4 left open whether `TrieMap`, which Scala.js does not link, links on Scala Native. It does: a program
with `update`, `put`, `putIfAbsent`, `remove`, eight threads with 1,000 updates each and both snapshots links with Scala
Native 0.5.13 and prints the expected sizes **[V]** (`triemap-scala-native.txt`). **[D]** Decided as recommended
(owner's instruction of 2026-12-03): the runtime keeps its own map for invocation attributes. Proxies belong to the
support promise on Scala.js (main session's decision of 2026-12-03), where `TrieMap` does not link; one implementation
for every platform stays simpler than a platform seam. Rejected: `TrieMap` on the JVM and Scala Native only.

### 2.5 CI

Job `scala-native` (Linux): `scalaNativeConformance` and the sample. The scripted test runs in the `plugin` job on Linux
and Windows. The Windows runner's LLVM is older than the C++ headers of its Visual Studio 2026 accept ("expected Clang 22 or newer", CI run 47153520803); the jobs that link Scala Native on Windows (`plugin`, `link-check`) upgrade LLVM from Chocolatey first **[V]**. **[D]** Decided as recommended: Linux only for the suites; Windows is covered by
the local runs of this report and by the link check, which now also runs on Windows. Rejected: a Windows row, which would
add about 30 minutes of a second runner for a platform without a support promise.

---

## 3. Work item 2: Scala.js with Scala Next

`ap0JsCore/jsConformance`, which includes the phase-4 suite, runs with 3.10.1 as a step of `scala-next-platforms`; the
link check, `phase5Platforms` and `oracleCheck` run there too. In CI run 47166175753 every one passes with 3.10.1: `jsConformance` "result: PASS" with the phase-4 suite, the link check "the lines of all three are identical", `phase5Platforms` and `oracleCheck` PASS **[V]**. Locally `jsConformance` with 3.10.1 gives the same summary as with 3.9.0 **[V]** (`js-core-3.10.1.txt`, `js-core-3.9.0.txt`).

---

## 4. Work item 3: Scala 3.10.1 wherever missing

What was pinned to 3.9.0 and now follows the build's Scala version:

* Scripted tests: their builds read the system property `scala.version` (`sys.props.getOrElse("scala.version",
  "3.9.0")`), which the plugin's build passes on from `SCALA_EE_SCALA_VERSION` (`scriptedLaunchOpts`). The `test` scripts
  named `target/out/<platform>/scala-3.9.0/...`; sbt 2's `exists`, `absent` and `delete` take globs, so they now name
  `scala-3*` **[V]** (five scripted tests pass with the globs, `scripted-scalanative.txt`).
* Samples: `samples/hello`, `hello-js`, `hello-native` read `scala.version`; their scripts take `-ScalaVersion`.
* Scenario scripts (`verify-incremental.ps1`, `verify-annotations-incremental.ps1`, `verify-private-incremental.ps1`, the
  last one also for its `scala-cli -S` call) and the ABI run (`verify-abi-compat.ps1`, which fails with a message if a
  checkout has no output for the version; the builds of `2a6ab68` and `607d1e6` read `SCALA_EE_SCALA_VERSION` too) take
  the version from `SCALA_EE_SCALA_VERSION`.

Where they run with 3.10.1 (all Linux; results of CI run 47166175753 **[V]**):

| Check | Job | Result |
|---|---|---|
| No-module lookup, duplicates of 9.6, phase-4 checks (JVM and native image) | `scala-next` | PASS (phase-4 checks on the JVM and in the native image) |
| Link check, `phase5Platforms`, `oracleCheck` | `scala-next-platforms` | PASS |
| `jsConformance` | `scala-next-platforms` | PASS |
| `scalaNativeConformance` | `scala-next-platforms` | PASS, the same four pins as with 3.9.0 |
| Corpus run | `scala-next-platforms` | PASS after the `@preview` fix (section 10.2): scala-library 724 generated sources compile, scala3-compiler 1,074, scalatest 288 |
| Incremental scenarios of 14.3, effective annotations, private access | `scala-next-scenarios` | PASS ("failed scenarios: none; unexpected: none"; 7 and 7 passed) |
| ABI run with `2a6ab68` and `607d1e6` | `scala-next-scenarios` | PASS (A1, D0 to D2) |
| Scripted tests | `scala-next-scenarios` | PASS |
| Samples (JVM, Scala.js, Scala Native) | `scala-next-scenarios` | PASS, after the scripts' `exit 0` (section 10.2) |

Locally with 3.10.1 **[V]**: `verify-static.ps1 -FreshCache -ScalaVersion 3.10.1` (all 25 steps ok, "failed steps: none", on head `f7bf700`, `verify-static-3.10.1.txt`); the corpus run passes (scala-library 724 generated sources, 1,681 class files, 0 errors); `scalaNativeConformance`, `jsConformance` and `samples/hello-native` as in sections 2 and 3 (`scala-native-core-3.10.1.txt`, `js-core-3.10.1.txt`, `sample-hello-native-3.10.1.txt`).

**[D]** `collectionUsageCheck` enforces its list with 3.9.0 only: the list pins what the published artifacts contain,
which are compiled with the LTS version. With 3.10.1 three pinned calls no longer occur, because the newer compiler
inlines them (`Predef.ArrowAssoc` in api and runtime, `Predef.charWrapper` in the api), and no call is added **[V]**
(`collection-usage-3.10.1.txt`). With any other version than 3.9.0 the check therefore reports and does not fail, and
`collectionUsageUpdate` refuses to write the list.

---

## 5. Work item 4: determinism, the 16 class files

**Cause [V]** (`determinism.txt`). All 16 class files that differed between Linux and Windows (CI run 47071783616) are
`$$Reflection` classes whose generated code expands `DefaultArguments.get`, an inline method of
`scala-ee-reflection-api`. The TASTy of an inlined call records positions in the source file of the inline method
itself, here the api's own `spi/DefaultArguments.scala`. GitHub's Windows runner checks out with `core.autocrlf=true`,
so that file has CRLF line ends there and every offset after the first line is shifted: span 1326..1384 on Linux,
1346..1404 on Windows for the same tree. The class file's `TASTY` attribute is a hash of the TASTy, so the class file
differs too. Reproduced locally on one commit with an LF and a CRLF checkout: exactly the same 16 files. Two classes that
also expand the method do not differ (`p2/Lvl`, `p1/Signal`); why, I did not find out **[A]** that their expansions keep
no span into the api's file.

Users are not affected: they consume the api as a published JAR, whose TASTy is fixed.

**Fix.** `.gitattributes` declares `*.scala` and `*.java` as `text eol=lf`, so every working tree has the same source
bytes. **[D]** Decided as recommended: fix, not exclude. Rejected: excluding the 16 files from the comparison, which
would hide any future difference in them. Rebuilt with a private, empty cache after renormalising: 1,200 generated
sources, 24 resources and 1,358 class and IR files identical to the LF checkout, 0 differences **[V]**.

**Scala.js IR.** 13.7 listed the generated Scala.js metadata as not compared across operating systems. It would not have
been identical: the IR of every generated class recorded the source URI of its generated source, an absolute `file:`
path of the build machine (`file:/C:/Users/…/src_managed/reflect/ann/app/C$$Reflection.scala`) **[V]**
(`determinism-scalajs-ir.txt`). So did the JAR a library publishes with the plugin on Scala.js. The plugin's second pass
now passes `-scalajs-mapSourceURI:<generated-source directory>` on Scala.js, which makes the URI relative to that
directory (a small, local fix in the plugin, outside this session's area but within the rule for small fixes). Scala
Native's NIR holds no such path **[V]**. The `scalajs-core` job writes digests on both systems and `determinism` compares
them. The application's own Scala.js IR keeps absolute URIs unless the application maps them; that is Scala.js's default
and not the plugin's business.

**The job.** `scripts/generated-digest.ps1` now digests the second-pass output of every platform (class files, `.sjsir`,
`.nir`) and fails on a class-file difference as on a source difference; `-ReportClasses` restores the old behaviour for
old digests. In CI run 47166175753: 1,200 generated sources, 24 resources and 1,358 class and IR files of `checks` identical on Linux and Windows; 2,466 sources, 56 resources and 4,164 class and IR files of `scalajs-core` identical; 0 differences **[V]**.

---

## 6. Work item 5: collection types on the runtime path

`collectionUsageCheck` (`project/CollectionUsageScan.scala`, with `ClassFileReferences.uses` in Java) reads every class
file of `scala-ee-reflection-api` and `scala-ee-reflection-runtime` (not the compile-time TypeToken macro) with the JDK
Class-File API and lists, from the instructions of every method, each `new C`, `call C.method`, `module C` (a read of
`C$.MODULE$`, a companion used as a factory) and `lambda C` (the functional interface of an `invokedynamic`), where `C` is
in `java.util`, `scala.collection`, `scala.jdk`, `scala.runtime.java8`, or is one of `Array`, `Predef`, `RichInt`,
`ScalaRunTime`, `runtime.Arrays`. Calls count by method name, because what a call instantiates inside the library
(`Range` behind `indices`, `View.DistinctBy` behind `distinct`, the two cases of phase 4) is not in these class files,
but the method is. The list is compared with `project/collection-usage.txt`: an unpinned use fails, and so does a pinned
use that no longer occurs, so the list stays exact. The message says what to do: write a loop over the types already
listed, or measure `ap0Synthetic/measureNative` against `master` and then run `collectionUsageUpdate` **[V]**
(`collection-usage.txt`):

| Artifact | Class files | Uses | Distinct | new / call / module / lambda |
|---|---|---|---|---|
| api | 273 (16 compile-time only, not scanned) | 1,366 | 141 | 4 / 127 / 8 / 2 |
| runtime | 71 | 770 | 168 | 4 / 154 / 8 / 2 |

It runs in `verify-static.ps1` (step `collections`) and in the `checks` job on Linux and Windows. **[D]** Decided as
recommended: pin method calls, not only classes. Rejected: classes only, which would not have caught either phase-4
case; and an allowlist without the "no longer used" rule, which would let the list grow stale.

---

## 7. Work item 6: CI

CI run 47166175753 on head `efab767`, all 16 jobs green **[V]**:

| Job | System | Minutes | Time limit |
|---|---|---|---|
| `checks` | Linux / Windows | 60 / 72 | 130 |
| `scenarios` (incremental and ABI) | Linux / Windows | 36 / 44 | 135 |
| `size-and-corpus` | Linux | 16 | 120 |
| `plugin` (scripted tests, sample) | Linux / Windows | 8 / 9 | 90 |
| `link-check` (link check, `phase5Platforms`, `oracleCheck`) | Linux / Windows | 5 / 6 | 90 |
| `scalajs-core` | Linux / Windows | 5 / 5 | 110 |
| `scala-native` | Linux | 7 | 90 |
| `scala-next` | Linux | 42 | 100 |
| `scala-next-platforms` | Linux | 14 | 120 |
| `scala-next-scenarios` | Linux | 48 | 150 |
| `determinism` | Linux | 0 | 10 |

The way there: run 47153520803 (`8eea676`) failed in three jobs. `plugin` and `link-check` failed on Windows because of
the LLVM version, and `scala-next-platforms` failed in the corpus run on `@preview`. Run 47158240752 (`f530f87`) failed
in one job: `scala-next-scenarios`, because of the samples' exit code. All of these are fixed (section 10.2).

Changes:

* `checks`: the collection-usage step.
* `determinism`: fails on class-file differences.
* `link-check` (link check, `phase5Platforms`, `oracleCheck`) and `scalajs-core` (`jsConformance` with the phase-4
  suite, sample; `jsSize` on Linux only, the linker output does not depend on the system): on Linux and Windows, artifact
  names per system, time limits 90 and 110 minutes.
* `scala-next`: no-module lookup, duplicates, phase-4 checks with 3.10.1.
* New `scala-native`, `scala-next-platforms`, `scala-next-scenarios` (section 4).
* Steps that run several scripts count each script's exit code: a `pwsh` step otherwise reports the last one only.

---

## 8. Work item 7: bootstrap on Node.js; `-Batch`

**Bootstrap [V]** (`bootstrap-nodejs.txt`). The synthetic module's program (1,112 described classes) on Node.js 26, 11
cold runs per output from a process pinned with `ProcessorAffinity 0xFFFF`, the program's own `System.nanoTime` lines:

| Output | Registry bootstrap, median (min to max) | First descriptor with members | First invocation | Process |
|---|---|---|---|---|
| `fullLinkJS` | 11.8 ms (11.3 to 13.2) | 16.9 ms | 19.7 ms | 196 ms |
| `fastLinkJS` | 16.3 ms (15.6 to 17.0) | 22.0 ms | 25.0 ms | 239 ms |
| Scala Native, debug mode (for comparison) | 3.3 ms | 3.6 ms | | |

For scale **[D]**: 1.7 ms in a native image, 1.2 to 1.3 ms with Scala Native `release-fast` (E-26), 10.6 to 15.7 ms
added on a cold JVM (14.4). There is no budget for Scala.js (decision P4 of the Scala.js core); none is proposed. The
runtime is unchanged against `master`, so no `master` comparison was run.

**`-Batch`.** `verify-static.ps1 -Batch` runs every step as one `sbt --server -batch` process through
`Invoke-SbtCommands` of `scripts/SbtClient.ps1`, reads the exit code from its log, and shuts no server down. The scenario
and sample scripts already used `-Batch` in CI; the new `verify-sample-native.ps1` does too. New steps of
`verify-static.ps1`: `collections` and `scala-native`.

---

## 9. Requirements of every phase (section 19)

| Phase | Requirement left open | Now |
|---|---|---|
| 1, 1b | Incremental scenarios and ABI run with 3.10.1 | Met in CI with 3.10.1 (`scala-next-scenarios`, run 47166175753) **[V]** |
| 2 | Incremental scenarios with 3.10.1 | Met in CI with 3.10.1 (`scala-next-scenarios`) **[V]** |
| 3 | Scripted tests, scenarios, link check with 3.10.1; the 16 class files of the determinism job | Met: scripted tests and scenarios in `scala-next-scenarios`, link check in `scala-next-platforms`, with 3.10.1; the class files identical and required to be (section 5) **[V]** |
| 5 | Scenarios, scripted tests, corpus run with 3.10.1 | Met in CI with 3.10.1 (`scala-next-scenarios`, `scala-next-platforms`; the corpus after the `@preview` fix) **[V]** |
| Scala.js core | Scala.js suites with Scala Next | Met: `jsConformance` with 3.10.1 in `scala-next-platforms` **[V]** |
| Scala.js core | Scala Native linked, not checked (N6) | Checked: ten suites, sample, scripted test (section 2); still no support promise |
| 4 | `oracleCheck`, `phase4Native`, the phase-4 suite on Node.js only on Linux, and not with 3.10.1 | Met: `oracleCheck` and the phase-4 suite on Node.js run on Linux and Windows (`link-check`, `scalajs-core`) and with 3.10.1 (`scala-next-platforms`); `phase4Native` with 3.10.1 in `scala-next` **[V]** |

---

## 10. Decisions, deviations, open points

### 10.1 Decisions (as recommended, owner's instruction of 2026-12-03)

| # | Decision | Rejected |
|---|---|---|
| X1 | Determinism fixed by LF sources everywhere (`.gitattributes`); class files compared strictly | Excluding the 16 files |
| X2 | `collectionUsageCheck` pins calls by method, keeps the list exact both ways, scans api and runtime only, runs with 3.9.0 | Classes only; an allowlist that may grow stale |
| X3 | Scala Native suites in debug mode | `release-fast`: several times the link time, and it is the code, not the optimiser, that the checks check |
| X4 | Scala Native suites in CI on Linux only; the scripted test on both systems | A Windows row of `scala-native` |
| X5 | The invocation attributes keep their own map, not `TrieMap` | `TrieMap` on the JVM and Scala Native |
| X6 | Phase-1 check 11 tests element classes only where the platform has them (`Platform.arrayComponentTypes`) | A pinned failure on Scala Native |
| X7 | Scripted tests name output directories with globs; builds read `scala.version` | One input task per test build |
| X8 | Scala Next in three jobs (`scala-next`, `scala-next-platforms`, `scala-next-scenarios`) | One job beyond its time limit |
| X9 | Scala Native links at most two at a time (`Tags.limit(NativeTags.Link, 2)`), and `verify-static.ps1` gives sbt the CI jobs' heap (`-Xmx6g`) unless `SBT_OPTS` is set: with sbt's default heap the step `scala-native` ran out of memory, once quickly and once in GC until the 120-minute timeout, on a machine where other sessions built at the same time | Only one of the two (a bigger heap alone leaves ten parallel links unbounded; the limit alone does not fit in a 1 GB heap); serial links (slower, not needed with the heap) |
| X10 | A definition annotated `@preview` is not described, like an `@experimental` one (R114) | Compiling generated code with `-preview`, which would make every user's build depend on preview features |
| X11 | Windows runners upgrade LLVM for the jobs that link Scala Native | Leaving the Scala Native scripted test and link check out on Windows |

### 10.2 Deviations

* `build.sbt` and the scripts kept their own line ends in the working tree before; the Edit tool of this session wrote
  some of them with LF. The index is LF either way; Git converts on checkout.
* Two small fixes outside this session's area, within the rule for small, local fixes:
  * the plugin (`ScalaEeReflectionPlugin.passSettings`): `-scalajs-mapSourceURI` on Scala.js (section 5);
  * the extractor (`Extractor.isExperimental`): a definition annotated `@scala.annotation.internal.preview` is restricted
    like an `@experimental` one, so it is not described (R114). Found by the first corpus run with 3.10.1 (CI run
    47153520803): Scala 3.10 marks `scala.annotation.unroll` `@preview`, and the generated `unroll$$Reflection` failed to
    compile without `-preview` ("Preview definition may only be used when compiling with the `-preview` compiler flag",
    two errors) **[V]**. With 3.9.0 nothing changes: the local corpus run after the fix gives the numbers of CI run 47153520803 before it (diagnostics 1,041, 1,868 and 364; R114 99; 719, 1,091 and 288 generated sources; 0 errors) **[V]**.
* Windows CI: the runner's Visual Studio 2026 C++ headers refuse its LLVM ("Unexpected compiler version, expected Clang 22
  or newer", Scala Native's `eh.cpp`, CI run 47153520803). The jobs that link Scala Native on Windows (`plugin` with the
  scripted test, `link-check`) upgrade LLVM from Chocolatey first.
* The sample scripts (`verify-sample.ps1`, `verify-sample-js.ps1`, `verify-sample-native.ps1`) end with `exit 0`. A
  passing script left the exit code of its last native command in `$LASTEXITCODE`, which made the samples step of
  `scala-next-scenarios` count a passing sample as failed (CI run 47158240752: all three print PASS, the step exits 1)
  **[V]**.

### 10.3 Open points

* **Reading a `@static` field on Scala Native.** `p1.Counters` links and is described as on the JVM. No check reads its
  value natively **[A]**. This is open before any Scala Native support promise (N6).
* **The Windows runner's toolchain.** The LLVM upgrade from Chocolatey depends on the package's current version. When
  GitHub's image ships Clang 22 or newer, the step can go.
* **Scala.js IR of applications.** The plugin relativises the source URIs of the generated metadata only. An
  application's own IR keeps absolute paths unless it maps them (Scala.js's default). This is not the plugin's business.
* None blocks the work items of this report.

### 10.4 Proposed corrections to `docs/ARCHITECTURE.md`

`docs/ARCHITECTURE.md` is read-only for this session; the doc session takes these over.

1. **12.3, table row "Deterministic output".** Old: "… and the CI job `determinism` compares the SHA-256 digests of every
   generated source, resource and second-pass class file of the modules built in `checks` between Linux and Windows,
   class files reported but not required to match: in its first run it found the generated sources and resources
   identical and listed 16 second-pass class files that differ, not investigated (14.2, E-43)." New: "… and the CI job
   `determinism` compares the SHA-256 digests of every generated source, resource and second-pass class or IR file of the
   modules built in `checks` and in `scalajs-core` between Linux and Windows, and fails on any difference. The 16
   second-pass class files that differed until phase 6 carried TASTy positions of inlined api code in a CRLF checkout
   of the api's sources; Scala and Java sources are LF in every working tree since (`.gitattributes`). The second pass
   on Scala.js relativises the source URIs in the IR (`-scalajs-mapSourceURI`), which held absolute paths of the build
   machine (docs/phase6/platforms.md)." The same row's "no absolute paths" was not true of generated Scala.js IR before
   this change.
2. **13.7, bullet "Scala Native".** Old: "Linked and run by the link check, unchanged (E-42, E-45); no check suite runs
   there, and no sample or scripted test exercises the plugin there **[A]** that it works." New: "Checked without a
   support promise (N6): ten check suites of the core run as Scala Native executables, identical to the JVM but for
   four pinned lines (array classes, Java sources), with their registry dumps; the concurrency check of 9.7 passes;
   `samples/hello-native` and the scripted test `reflection/scalanative` exercise the plugin; CI job `scala-native`
   (docs/phase6/platforms.md)."
3. **13.7, last paragraph.** Old: "Open for Scala Native before any support promise: a sample and a scripted test of the
   plugin, the check suites, `@static`. Not measured: the registry bootstrap on Node.js; not compared across operating
   systems: the generated Scala.js metadata (E-48)." New: "Open for Scala Native before any support promise: reading a
   `@static` field (the class links and is described as on the JVM). The registry bootstrap of the synthetic module on
   Node.js is 11.8 ms with `fullLinkJS` (median of 11 cold runs); the generated Scala.js metadata is compared across
   Linux and Windows by the job `determinism` (docs/phase6/platforms.md)."
4. **14.2, "State of CI".** The job list: `link-check` and `scalajs-core` on `ubuntu-latest` and `windows-latest`; new
   jobs `scala-native`, `scala-next-platforms`, `scala-next-scenarios`; `scala-next` with the phase-3 and phase-4 checks;
   `checks` with the collection-usage check; `determinism` as in correction 1. The sentence "The incremental scenarios
   and the ABI run stay on 3.9.0" becomes "The incremental scenarios, the ABI run, the scripted tests and the samples run
   with 3.10.1 in `scala-next-scenarios`".
5. **14.4, "Runtime code is paid per class".** Add: "The static check `collectionUsageCheck` lists what api and runtime
   instantiate and call among the collection classes and fails on any change against `project/collection-usage.txt`
   (docs/phase6/platforms.md)."
6. **19, "Requirements of every phase" of phases 1, 1b, 2, 3, 5 and the Scala.js core.** The parentheses "open for the
   incremental scenarios and the ABI run with 3.10.1", "not run with 3.10.1: the scripted tests, the scenarios, the link
   check", "not run with 3.10.1: the scenarios, the scripted tests, the corpus run" and "the Scala.js suites ran with
   3.9.0 only (open for Scala Next)" become "met in CI with 3.10.1 (docs/phase6/platforms.md, run 47166175753 (head `efab767`), all 16 jobs green; later commits change `scripts/verify-static.ps1` and this report only, which no CI job runs)"; and for
   phase 3's determinism criterion, "It also lists 16 second-pass class files that differ between the two, not
   investigated" becomes "Since phase 6 the second-pass class files and the Scala.js IR are identical too, and required
   to be".
7. **`docs/proxies/generated-proxies.md` 11.4 (not `docs/ARCHITECTURE.md`; read-only as well).** "Whether `TrieMap` links on Scala Native was not tried"
   becomes "`TrieMap` links and works on Scala Native 0.5.13 (docs/phase6/platforms.md); the attributes keep their own
   map, which Scala.js links".

---

## 11. Commits

| Commit | Content |
|---|---|
| `4fcfe05` | Determinism: Scala and Java sources LF everywhere; class files compared |
| `a113fac` | Scala Native check suites, collection-usage check, Scala Next parameters, CI jobs |
| `8eea676` | Scala.js IR of the second pass without absolute paths; collection check per Scala version; report draft |
| `f530f87` | Scala 3.10 `@preview` definitions not described; current LLVM on the Windows runners |
| `57574ff` | At most two Scala Native links at a time |
| `efab767` | Sample scripts end with `exit 0` (head of the green CI run 47166175753) |
| `f7bf700` | `verify-static.ps1`: the CI jobs' sbt heap unless `SBT_OPTS` is set |
| last | This report completed, evidence of the local runs |
