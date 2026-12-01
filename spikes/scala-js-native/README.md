# Spike: ABI 2 on Scala.js and Scala Native

Report: [`docs/platforms/spike.md`](../../docs/platforms/spike.md); evidence: [`docs/platforms/evidence/`](../../docs/platforms/evidence/).

A standalone sbt 2 build. It reads the main build's sources read-only (`../../reflection-api`, `../../reflection-runtime`,
`../../reflection-compiler`, `../../ap0/**`) and compiles its own patched copies in `port/`. Nothing here is part of
the main build, and nothing is published.

## Toolchain

| | Version | Where it comes from |
|---|---|---|
| sbt | 2.1.2 (`project/build.properties`) | launcher on the machine |
| Scala | 3.9.0 | |
| Scala.js | 1.23.0, `sbt-scalajs_sbt2_3` | `project/plugins.sbt`; Scala 3.9.0 needs at least 1.22.0 |
| Scala Native | 0.5.13, `sbt-scala-native_sbt2_3` | `project/plugins.sbt`; Scala 3.9.0 needs at least 0.5.12 |
| Node.js | v26.4.0 | for `run` of the Scala.js projects |
| clang/LLVM | 23.1.6, installed during the spike (`winget install --id LLVM.LLVM --exact`) | `C:\Program Files\LLVM`; without it `tools/no-clang/clang.cmd` stands in (below) |

From Git Bash the thin client does not start on this machine; every command below is one `sbt --server -batch ...`
from this directory (from PowerShell `sbt --client ...` works as well). A command that fails ends the batch; without
clang every Scala Native `nativeLink` fails at the stub, so run one `nativeLink` per invocation.

### Scala Native with and without clang

The Scala Native toolchain needs clang to compile the LLVM IR it generates. When Scala Native's own discovery finds clang
(on the `PATH`, or `LLVM_BIN` set to LLVM's `bin` directory), the build uses it with the plugin's default
configuration. A shell started before LLVM was installed does not see the new `PATH`; set `LLVM_BIN` for the command
(`LLVM_BIN="C:/Program Files/LLVM/bin" sbt --server -batch ...`). `sbt --server -batch "show Global/nativeConfig"` shows
which clang is used.

Without clang, `build.sbt` points `nativeConfig` at `tools/no-clang/clang.cmd`, a stub that answers `--version` and
fails on every other call. Then `nativeLink` runs NIR linking with its check for missing classes and methods, the
optimiser and LLVM IR generation, and stops at the first `clang -c`. That is how the link-level results of the report
were first obtained. The Scala Native runs with clang:

```bash
sbt --server -batch portAppNative/run          # conformance; result lines on stdout, registry dump on stderr
sbt --server -batch portProbeNative/run        # platform probe
sbt --server -batch synthMetaNative/run synthDumpNative/run
for p in synthBareNative synthReachNative synthMetaNative synthMetaReachNative; do sbt --server -batch $p/nativeLink; done
bash tools/native-sizes.sh debug
# release mode: Scala Native reads SCALANATIVE_MODE when the build loads
for p in synthBareNative synthReachNative synthMetaNative synthMetaReachNative; do SCALANATIVE_MODE=release-fast sbt --server -batch $p/nativeLink; done
bash tools/native-sizes.sh release-fast
```

## Layout

| Path | Content |
|---|---|
| `build.sbt` | all projects; read its comments |
| `orig-reach/` | stage "orig": a main that makes the unchanged api and runtime reachable for the linkers |
| `port/api`, `port/runtime` | copies of `reflection-api` and `reflection-runtime` (commit `f7ad984` is the unchanged copy) with the discovery seam: `shared/` plus `jvm/`, `js/`, `native/` |
| `port/fixture/app` | the AP0 conformance main without `System.exit` and without the dump file; prints the registry dump to standard error |
| `port/fixture/registry-dump` | the registry dump without `java.nio.file` |
| `port/fixture/aggregate`, `port/synthetic/aggregate` | the module list (`anjunar.reflection.generated.Modules`) as the build of a linked program would generate it |
| `port/fixture/probe` | the platform probe of question 4 |
| `port/synthetic/main`, `port/synthetic/dump` | the synthetic main without the `--dump` option; a separate dump main |
| `experiments/module-initializers` | question 3: Scala.js module initializers as discovery |
| `experiments/proxy-signature` | question 2: `java.lang.reflect` types in an SPI signature, unused and called |
| `experiments/matrix` | question 1: sbt 2's built-in `projectMatrix` with the three platforms |
| `tools/no-clang` | the clang stub |
| `tools/sizes.js`, `tools/attribute.js`, `tools/bridges.js` | size analysis of Scala.js outputs (question 5, 6) |
| `tools/native-reachability.sh` | the Scala Native linker's counts for the four synthetic programs (stub stage) |
| `tools/native-sizes.sh` | sizes of the four synthetic Scala Native executables and the per-class split |
| `target/` | everything generated (ignored by git), including the synthetic module |

## Commands

Question 2, unchanged sources (evidence `q2-orig-scalajs-link.txt`, `q2-q3-orig-scala-native-link.txt`):

```bash
sbt --server -batch origApiJS/compile                          # compiles: Scala.js type-checks against the host JDK
sbt --server -batch origAppJS/fastLinkJS                       # fails: what the conformance main reaches
sbt --server -batch origReachJS/fastLinkJS                     # fails: everything api, runtime and fixture reach
sbt --server -batch origReachNative/nativeLink                 # NIR linking passes; stops at the stub clang
sbt --server -batch origServicesNative/nativeLink              # ServiceLoader providers listed in nativeConfig
```

Questions 2 to 4, port (evidence `q4-*.txt`, `q2-q4-port-scala-native-link.txt`):

```bash
sbt --server -batch portAppJVM/run portAppJS/run
sbt --server -batch "set Global / scalaJSStage := FullOptStage" portAppJS/run
sbt --server -batch portProbeJVM/run portProbeJS/run "set Global / scalaJSStage := FullOptStage" portProbeJS/run
sbt --server -batch portAppNative/nativeLink
```

Question 3, module initializers (evidence `q3-discovery.txt`), and question 2, `java.lang.reflect` in an SPI signature
(evidence `q2-proxy-signature.txt`):

```bash
sbt --server -batch experimentInitializersJS/run "set Global / scalaJSStage := FullOptStage" experimentInitializersJS/run
sbt --server -batch experimentProxyUnusedJS/run
sbt --server -batch experimentProxyCalledJS/fastLinkJS         # fails: the expected result
sbt --server -batch experimentProxyUnusedNative/nativeLink
sbt --server -batch experimentProxyCalledNative/nativeLink
```

Question 5, the synthetic module (evidence `q5-*.txt`). From the repository root first:

```bash
java scripts/GenerateSynthetic.java spikes/scala-js-native/target/synthetic/src 1000 spikes/scala-js-native/target/synthetic/reach-src
```

then here:

```bash
sbt --server -batch synthGenerate                              # the main build's generator over the JVM-compiled module
sbt --server -batch synthMetaJVM/run synthDumpJVM/run synthMetaJS/run synthDumpJS/run
sbt --server -batch synthBareJS/fullLinkJS synthReachJS/fullLinkJS synthMetaJS/fullLinkJS synthMetaReachJS/fullLinkJS
mkdir -p target/measure/js-single
for p in bare reach meta meta-reach; do q=synth$(echo $p | tr -d '-')js; cp target/out/sjs1/scala-3.9.0/$q/$q-opt/main.js target/measure/js-single/$p.js; done
node tools/sizes.js target/measure/js-single/{bare,reach,meta,meta-reach}.js
node tools/bridges.js target/measure/js-single/meta.js
sbt --server -batch synthBareNative/nativeLink > target/synth-native-link-bare.txt 2>&1
for p in Reach Meta MetaReach; do sbt --server -batch synth${p}Native/nativeLink > target/link-synth${p}Native.txt 2>&1; done
bash tools/native-reachability.sh
```

With the Closure Compiler (deprecated, off by default; the largest program needs a bigger sbt heap), copied to
`target/measure/js-closure/` and measured the same way:

```bash
sbt --server -batch 'set Seq(synthBareJS, synthReachJS, synthMetaJS).map(p => p / scalaJSLinkerConfig ~= (_.withClosureCompiler(true)))' synthBareJS/fullLinkJS synthReachJS/fullLinkJS synthMetaJS/fullLinkJS
sbt -J-Xmx6g --server -batch 'set synthMetaReachJS / scalaJSLinkerConfig ~= (_.withClosureCompiler(true))' synthMetaReachJS/fullLinkJS
```

One file per class, for attribution only (`node tools/attribute.js <output directory>`):

```bash
sbt --server -batch 'set Seq(synthMetaJS, synthReachJS, synthBareJS).map(p => p / scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.ESModule).withModuleSplitStyle(org.scalajs.linker.interface.ModuleSplitStyle.SmallestModules)))' synthBareJS/fullLinkJS synthReachJS/fullLinkJS synthMetaJS/fullLinkJS
```

Phase 3 questions (evidence `phase3-generator-and-matrix.txt`): the generator over the Scala.js and the Scala Native
compilation of `ap0/domain`, compared with the golden files, and sbt 2's `projectMatrix`:

```bash
sbt --server -batch generateFromJS
sbt --server -batch generateFromNative
diff -r --strip-trailing-cr ../../ap0/domain-metadata/src/main target/generated-from/js/src/main
sbt --server -batch matrixDemo/run matrixDemoJS/run matrixDemoNative/compile
```

## sbt 2 notes found here

* A task set through a helper method that captures a parameter (`def program(main: String) = Compile / mainClass :=
  Some(main)`) is cached on disk under a key that does not include the captured value: every project got the first
  project's main class. `Def.uncached(...)` fixes it.
* A project whose `target` is outside `target/out` logs `Cannot cache task because its output files are outside the
  output directory` for every compile; harmless here.
* `PathFinder.get` must be called as `.get()` in build files compiled by Scala 3.
* Bare settings in `build.sbt` apply to every subproject, and the implicit root aggregates them: a task defined as a bare
  setting ran 51 times in parallel. The spike's own tasks (`synthGenerate`, `generateFromJS`, `generateFromNative`) are
  set on an explicit `root` that aggregates nothing.
