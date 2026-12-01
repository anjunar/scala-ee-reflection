# Spike Q-10: private access through companion-expanded derivation

Report: [`docs/ap0r/q10-private-access.md`](../../docs/ap0r/q10-private-access.md). Evidence:
[`docs/ap0r/q10-evidence/`](../../docs/ap0r/q10-evidence/).

A standalone sbt 2.1.2 build (`projectMatrix`, Scala 3.9.0, Scala.js 1.23.0, Scala Native 0.5.13, sbt-jmh 0.4.8). It
depends on nothing in this repository and on no locally published artifact; `spike.spi.ClassMetadata` is a reduced
copy of the SPI's dispatch signatures.

## What is where

| Project | Platforms | Content |
|---|---|---|
| `core` | JVM, JS, Native | `spike.pa.PrivateAccess[T]` (the accessor: `construct`/`get`/`set`/`invoke` by index), `PrivateAccess.derived` and its macro, the shared selection and index rule `Layout`, the flags probe, the SPI stand-in |
| `fixture` | JVM, JS, Native | first pass: `Order` (scenario (a)), `OrderRecord` (scenario (b)), the prototype's `Vault`, one class per category of question 1 (`Categories.scala`) |
| `meta` | JVM, JS, Native | second pass: what the generator would write, by hand: `Order$$Reflection`, `OrderRecord$$Reflection`, `Vault$$Reflection` delegating private members to the companion's accessor; `OrderRecordCached$$Reflection` (benchmark variant); the module list |
| `app` | JVM, JS, Native | `spike.app.Main`: checks, `--bench`, `--probe-reflection C`, `--no-verify`; `spike.app.JvmBench` (HotSpot, with java.lang.reflect reference workloads) |
| `unchecked` | JVM | the macro without its expansion-site check, on members flagged `Local` |
| `inspect` | JVM | the generator's side: TASTy Inspector over the fixture's JAR, opt-in detection, `Layout.render` |
| `annot`, `annotUse`, `annotMeta` | JVM | the macro-annotation variant (`-experimental`) and a second pass against it |
| `jmh` | JVM | JMH, settings of the AP0-R prototype |
| `negOutside`, `negMisuse`, `negGeneric`, `negTrait`, `negStale`, `negMissing`, `negAnnotation` | JVM | compilations that must fail |

Every project compiles with `-Xcheck-macros`.

## Commands

From PowerShell in this directory (the sbt thin client works only from PowerShell on this machine). Scala Native needs
clang: start the sbt server from a shell with `$env:LLVM_BIN = 'C:\Program Files\LLVM\bin'` (or with LLVM on the
`PATH`). `scripts/record.ps1 -Name <file> -Command "<sbt command>"` runs one command and writes its output to
`docs/ap0r/q10-evidence/<file>.txt`; every evidence file below was written that way unless noted.

| Result | Command | Evidence |
|---|---|---|
| Checks on the JVM (with the reflection control) | `sbt --client "app/run --probe-reflection ext.OrderRecord"` | `q5-checks-jvm.txt` |
| Checks on Scala.js (Node.js) | `sbt --client appJS/run` | `q5-checks-js.txt` |
| Checks as a Scala Native executable | `sbt --client appNative/run` | `q5-checks-scala-native.txt` |
| Native image: build and checks | `pwsh scripts/native-image.ps1` | `q5-native-image-build.txt`, `q5-checks-native-image.txt` |
| Platform comparison, layout agreement | the `diff` commands in the header of each file | `q5-platform-comparison.txt`, `q2-layout-agreement.txt` |
| Flags at expansion time, unchecked accessor run | `sbt --client unchecked/run` | `q1-unchecked-jvm.txt` |
| The compiler's own access check of macro output | `sbt --client negOutside/compile` | `q1-neg-outside.txt` |
| Misuse: outside the companion, wildcard type arguments | `sbt --client negMisuse/compile` | `q7-neg-misuse.txt` |
| `derives` on a generic class | `sbt --client negGeneric/compile` | `q2-neg-generic.txt` |
| A trait | `sbt --client negTrait/compile` | `q7-neg-trait.txt` |
| Generated code delegating to a missing accessor | `sbt --client negMissing/compile` | `q7-neg-missing.txt` |
| Stale generated layout, compile-time check | `sbt --client negStale/compile` | `q6-neg-stale.txt` |
| TASTy: opt-in detection, pickled flags, layouts | `sbt --client "inspect/run fixture_3 annotuse_3"` | `q2-inspect-tasty.txt` |
| Macro annotation: same run, second pass, no `-experimental` | `sbt --client annotMeta/run`, `sbt --client negAnnotation/compile` | `q2-annotation-same-run.txt` (an earlier layout of `annot-use` that referenced the member in the same run), `q2-annotation-second-pass.txt`, `q2-neg-annotation.txt` |
| Coding rules of 13.1 in the bytecode | `bash scripts/bytecode-scan.sh` (Git Bash, after `app/compile`, `annotUse/compile`) | `q2-bytecode-scan.txt` |
| Incremental compilation (rename, retype, inserts) | `pwsh scripts/zinc-experiments.ps1`, sbt server started with `SBT_LOCAL_CACHE` set to an empty directory | `q6-*.txt` |
| Benchmark, native image | `pwsh scripts/wait-quiet.ps1 -MaxCores 6 -Minutes 3`, then `pwsh scripts/native-image.ps1 -NoBuild -Bench` | `q4-bench-native-image-<n>.txt` |
| Benchmark, HotSpot (JMH, Graal JIT and C2) | `sbt --client "jmh/Jmh/run -prof gc"`, `sbt --client "jmh/Jmh/run -prof gc -jvmArgsAppend -XX:-UseJVMCICompiler"` | `q4-jmh-graal-<n>.txt`, `q4-jmh-c2-<n>.txt` |
| Benchmark, Scala.js | `sbt --client appJS/fullLinkJS`, then `pwsh scripts/bench-js.ps1` | `q4-bench-js-<n>.txt` |
| Benchmark, Scala Native (`release-fast`) | sbt server started with `SCALANATIVE_MODE=release-fast` (and `LLVM_BIN`), then `pwsh scripts/bench-scala-native.ps1` | `q4-bench-scala-native-<n>.txt` |
| All benchmark runs side by side | `bash scripts/bench-summary.sh` (Git Bash) | `q4-summary.txt` |
| Load during the benchmarks | `pwsh scripts/load-timeline.ps1 -Minutes 40 -Out ...` (in the background) | `q4-load-timeline.txt` |

## Notes

* sbt 2's action cache replays earlier compile results, failures included, for inputs it has seen. The incremental
  experiments therefore ran against a fresh `SBT_LOCAL_CACHE`; a repeated run against the same cache shows the cache,
  not Zinc.
* A `projectMatrix` must be assigned to a `val` directly (`def neg(...) = projectMatrix` is refused by sbt), and
  `sbt.ProjectMatrix(...)` needs a plugin class loader; hence the spelled-out `neg*` projects.
* The timed-loop benchmark on HotSpot (`spike.app.JvmBench`) proved too noisy on this shared machine to use; the
  HotSpot numbers of the report come from JMH.
