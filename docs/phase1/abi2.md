# Phase 1, first step: ABI 2 (encoded specifications) and its measurement against the budgets

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | The first step of phase 1 (architecture document 18, 19): ADR-024 implemented as ABI 2, the two additions the encoding makes cheap, the measurement against the budgets of 14.4, continuous integration |
| Environment | Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt launcher and build 2.1.2, Scala 3.9.0, 28 logical CPUs, 32 GiB |
| Branch | `claude/abi2-encoded-specs-0ca551`; commits in section 12 |
| Status | Milestones 0 to 3 complete, all checks green on Windows. Milestone 4: workflow written, its steps pass locally on Windows, never run on GitHub or on Linux. Five budgets met, two missed (class file per class, clean-build ratio narrowly). |

Evidence is in [`docs/phase1/evidence/`](evidence/); file names below refer to that directory. `docs/ARCHITECTURE.md`,
`docs/ap0/**` and `spikes/**` were not edited, and `publishLocal` was not run.

## 1. Result

ADR-024 works. ABI 2 describes exactly what ABI 1 described (registry dumps identical apart from module ids and ABI
version) and removes most of the cost AP0 measured:

| Measure (synthetic module, 1,112 described classes) | Budget (14.4) | AP0, specs as code | ABI 1, measured now | ABI 2 | Verdict |
|---|---|---|---|---|---|
| Generated source per class | at most 60 lines | about 280 lines | 281.4 lines | **44.1 lines** | met |
| Generated class file per class | at most 3 KB | about 10 KB | 9,751 bytes | **5,036 bytes** | **missed** (7.1) |
| Clean build: (generator + second pass) / plain compilation | at most 2 | about 7 (2.6 to 18) | 4.99 (4.58 to 6.87) | **2.13 (1.94 to 2.49)**; 1.37 with the generator's own time | **missed narrowly**; the excess is sbt's action cache (7.2) |
| Edit of one class: generator + second pass | at most 4 s | 3.4 to 4.6 s | 2.53 s (2.48 to 2.79) | **2.46 s (2.41 to 2.49)** | met |
| Native executable growth per class, with minus without metadata | at most 12 KB | 41 KB | 42.8 KB | **11.8 KB** (11,769 bytes) | met, narrowly (7.4) |
| of which application code made reachable (third executable) | measured separately | not measured | 8.25 MiB, 7.8 KB per class | 8.25 MiB, 7.8 KB per class (5.8 KB without the reach main's own code) | — |
| JVM registry bootstrap added by the index | at most 30 ms | about 130 ms | 125.1 ms | **17.7 ms** (79.7 ms before the two fixes of 7.5) | met |
| Native registry bootstrap | no regression (1.6 ms) | 1.6 ms | 1.67 ms (1.66 to 1.77); metadata adds 0.79 ms | **1.70 ms (1.67 to 1.80)**; metadata adds 0.77 ms (2.0 ms before the reader fix) | met within noise (7.6) |

Medians of five runs, range in parentheses; method in section 6. ABI 1 and ABI 2 were measured with the same script,
under the same conditions, from their own snapshot checkouts. Further numbers: generator warm in a cached class loader
1.36 s (ABI 1 1.59 s, AP0 3.2 s); generated TASTy 5.5 KB per class (ABI 1 14.5 KB); native executable with metadata
26.09 MiB (ABI 1 58.89 MiB); JVM time to first descriptor with members 125.7 ms (ABI 1 224 ms).

**Verdict.** ABI 2 is the right basis for the rest of phase 1. Of the two misses, the clean-build ratio is a build-integration
cost, not one of the encoding: with the generator's own time it is 1.37, the remaining 9 s per clean build is sbt storing
the generated sources in its action cache (7.2), which phase 3 owns. The class-file budget is out of reach with dispatch as
code per class and the SPI as specified: what remains after ADR-024 is constant-pool names of the dispatch code, compiler
bridges and debug attributes; even the SPI changes listed in 7.1 would leave about 4 KB. Under 4.5 I recommend not to
narrow the scope for this, but to re-base the class-file budget on the measured 5 KB (5.0 KB per class is 52 % of ABI 1)
and to decide the SPI simplification of 7.1 (dispatch on `AnyRef`, no bridges) before phase 1 adds entry points, because
every entry point adds dispatch code per class and the native budget is met with little margin. Kill criterion 4 is not
touched: the second pass now costs 1.2 times plain compilation.

## 2. What was built

### 2.1 Specification model and codec (`reflection-api`, package `anjunar.reflection.spi`)

| File | Content |
|---|---|
| `Specs.scala` | The specification model as pure data (4.2 item 3, 10.9): `ClassSpec`, `TypeParameterSpec`, `ConstructorSpec`, `MethodSpec`, `ParameterClause`/`ClauseKind`, `ParameterSpec`, `PropertySpec`, `AnnotationSpec`, `IndexEntry`. Immutable case classes with `Seq` fields, so that "an encoded model decodes to an equal model" is `==`. No `Class` value anywhere: a run-time class is a position in `ClassMetadata.classes`. Since milestone 2 `ConstructorSpec` and `MethodSpec` carry `notInvocable: Option[String]`, defined exactly when the dispatch index is `-1`. |
| `SpecCodec.scala` | The only implementation of the format: `encodeClass`, `decodeClass`, `encodeIndex`, `decodeIndex`, `chunks`. Hand-written; no regular expressions, no reflection, no lazy vals, no arrays through a `ClassTag` (13.1). The grammar is the Scaladoc of the object. |
| `TypeFactory.scala` | Now a concrete class with an `intern` hook; the codec creates every decoded type through it, the runtime's subclass interns registry-wide. It gained `lambda` and `annotated`, so the codec covers every case of `Type`. |
| `ClassMetadata.scala` | ABI 2 contract: `encoded: Array[String]` and `classes: Array[Class[?]]` replace `spec(TypeFactory)`; the dispatch methods are unchanged. |
| `MetadataModule.scala` | `index: Array[String]` (encoded, in chunks) replaces `index: ModuleIndex`; `Abi.Version = 2`; the module id rule of 9.2 in the Scaladoc. `ModuleIndex` is gone; `IndexEntry` moved to `Specs.scala`. |

### 2.2 Runtime (`reflection-runtime`)

* Registry assembly reads `abiVersion` first and rejects anything outside 2 to 2 with a `MetadataAbiException` that names the module, its class, its version and the supported range; no other member of a rejected module is called. It then decodes every module index (`SpecCodec.decodeIndex`) and merges the entries as before.
* A descriptor decodes its class specification on first access to members (`SpecCodec.decodeClass` with the registry's interning factory and the length of `classes` for range checks), checks that the specification names the class of the index entry, and resolves run-time classes by position in the class-token array. Error messages of a malformed specification name module, slot and class.
* `NotInvocableException` carries the reason recorded in the specification (milestone 2): `synth.edge.Edge.lazily(x: => Int) is not invocable: by-name parameter x: the call would need a closure, and generated code contains no lambdas (ADR-006)`.
* The anchor provider of F10 returns a valid empty index.

### 2.3 Generator (`reflection-compiler`)

* **One model.** The extractor builds `IndexEntry` and `ClassSpec` directly; `ClassModel` and its siblings are gone. Next to the model the generator keeps only what is build information or source text (`Described`): the TASTy path and file stem, the source positions of members for diagnostics, and the class literals of the class-token array (`classOf[...]` text, whose positions the specification refers to).
* **Validation** works on the model: it sets the dispatch index of a member it cannot render to `-1` and records the reason (milestone 2), turns an unrenderable setter into a read-only property, and numbers the annotation instances in the documented order. Diagnostics R101 to R105 are unchanged.
* **Round trip before writing.** Every class specification and the index are decoded again with the shared codec and compared with the model; a difference stops the generator with the first differing field. Every build of every module therefore proves the round trip for all its classes.
* **Emitter, shape of 4.4.** One string constant (or a few, chunked at line boundaries within 65,535 bytes) for the specification, the class-token array on one line, then the dispatch methods with one case per line. Dispatch methods with indexes beyond 64 and module loaders beyond 512 slots are split into ranges, each a private method with its own `@switch` (10.7); 64 keeps every dispatch method below HotSpot's 8,000-byte limit for methods it compiles. No `invokedynamic` (checked by the scan).
* **Report.** New option `--report <file>` prints the decoded model of the module (decoded from the generated chunks) in a readable, stable form; it is the second half of the golden files (10.9 "Inspection").
* **Module id** by 9.2: `<organization>_<module name>`, lower-cased, every character outside `[a-z0-9_]` replaced by `_`, `_test` for the test configuration (`project/ReflectionPlugin.scala`, `moduleIdOf`). The generator rejects ids that are not package segments; the plugin no longer repairs them.

### 2.4 Build, tests and tools

| Item | Purpose |
|---|---|
| `ap0/registry-dump` | Equivalence oracle: a complete dump of a registry through the public API only. Every descriptor field, every query of 9.4 the registry has, annotation and object instances, and per constructor and method a probe that tells invocable from not invocable without running application code (one argument too many, or a `null` target). Written by the conformance main and the synthetic main with `--dump <file>`; tasks `ap0Native/registryDump` (JVM and native, compared) and `ap0Synthetic/registryDump`. |
| `ap0/{domain,app,synthetic-edge}-metadata` | The golden oracle of ABI 2: generated sources and `model.txt` (decoded model). Regenerated, reviewed and committed; `sbt ap0GoldenUpdate` rewrites it. The edge cases of the synthetic module are a subset oracle (`synth/edge` only). `.gitattributes` keeps these files LF. |
| MUnit suites | `SpecCodecSuite` (reflection-api): round trip of a model that uses every record, every case of `Type` and `AnnotationValue`, relative and absolute symbols, escapes (space, `%`, `"`, `\`, `~`, non-ASCII, surrogate pairs, empty strings); determinism and ASCII; interning; chunking; every truncation of a text and every single changed character fail; lost, duplicated and reordered chunks fail; another format version is named; 25 structural errors in well-sealed texts each fail with their message; the reason invariant. `RegistryAssemblySuite` (reflection-runtime): ABI 1 and 3 rejected with module id and range before the index is read; decoding through the runtime path; a malformed specification fails on member access with module and slot; index and specification naming different classes; duplicates. |
| `ap0/synthetic-reach` | The third native executable of 14.4 (section 6): a main generated by `scripts/GenerateSynthetic.java` that calls every member the dispatchers call, without metadata. |
| `ap0/large-class`, `ap0/large-module` | Size limits of 10.7 (milestone 2): sources written at build time by `scripts/GenerateSynthetic.java --large-class 1000` and `--large-module 10000`, a hand-written main each, task `largeCheck`. Not aggregated by `root`. |
| `scripts/measure-phase1.ps1` | The measurement of section 6, for ABI 1 and ABI 2 alike. |
| `scripts/ClassFileSizes.java` | Where the bytes of class files go: constant pool, the largest string constant, bytecode, bridges, each attribute. |
| `.github/workflows/ci.yml` | Milestone 4 (section 9). |

## 3. The format, briefly

The grammar is the Scaladoc of `anjunar.reflection.spi.SpecCodec`; this is an overview.

* ASCII text, one record per line, fields separated by one space. First line the header with the format version (`anjunar-spec 2`, `anjunar-index 2`); last line the end record `z` with eight hex digits of the polynomial hash of `String.hashCode` over everything before it. The reader checks header and end record before it reads anything else, so a truncated, partly lost, duplicated, reordered or altered text never yields a model.
* String fields escape everything outside `!` to `~`, plus `%`, `"`, `\` and a leading `~`, as `%XX` or `%uXXXX`; `%` alone is the empty string. Keeping `"` and `\` out means the text goes into a Scala string literal with only `\n` escapes. In a class specification a symbol field that starts with `~` is relative to the class id (`~greet(+1).`), which removes the most frequent repetition.
* Class specification: the class record `c`, the type table (one record per type, tags `C A P W U I S K O M L B R N X` for the cases of `Type`, references only to earlier entries), class type parameters `g`, parents `p`, base types `b`, class annotations `a`, then constructors `k`, properties `v`, methods `m`, each followed by its block (annotations; for methods type parameters; clauses `l` with parameters `q` and their annotations). A not-invocable constructor or method carries its reason as last field. Record `x` is an extension an older reader skips (10.9 "Evolution").
* Module index: a symbol table `s`, then one entry `e` per slot with kind, id, full name, binary name, annotation symbols and base-class symbols as numbers into the table.

The specification of `User` (579 bytes, decoded in `ap0/domain-metadata/model.txt`):

```text
anjunar-spec 2
c com/acme/domain/User# com.acme.domain.User com.acme.domain.User Class 0
C java/lang/Object#
C ~
...
A 6 5 10
C scala/Int#
p 0
b 1 0 2 3
a com/acme/domain/Entity# 0 table s users
k ~`<init>`(). 0 1
l p
q id 4 1
...
m ~greet(+1). greet 1 5
l p
q times 12 4
z 25C414B2
```

## 4. Equivalence with ABI 1 (milestone 1)

Milestone 0 recorded the oracle on ABI 1, before any change (`m0-abi1-*`): the registry digest `cff413fd`, the full registry dump of the conformance main (162 lines; JVM and native identical) and of the synthetic main (61,361 records), the conformance output, golden test, both forbidden-API scans, agent trace. Milestone 1 then changed the transport and nothing else (`m1-equivalence.txt`):

| Comparison | Result |
|---|---|
| Fixture registry dump, ABI 1 against ABI 2 | identical except the two `module` lines (id rule of 9.2, ABI 2); class-section digest `f0208f5a` in both |
| Fixture registry dump, JVM against native image (ABI 2) | byte-identical |
| Synthetic registry dump (1,112 classes), ABI 1 against ABI 2 | identical except the `module` line; 61,360 class lines, class-section digest `5d29c80e` in both |
| Conformance output | identical except check 07 (module ids and ABI version); registry digest `cff413fd` unchanged; JVM and native lines identical |

Milestone 2 changed exactly what it meant to: the nine `NotInvocableException` messages of the synthetic module now carry the reason (`m2-reason-dump-diff.txt`); the fixture dump is unchanged.

## 5. Milestone 2: two additions the encoding makes cheap

**The reason a member is not invocable** travels in the specification and appears in `NotInvocableException`; the build
diagnostic R101 is unchanged. Extraction records "abstract class" and "inline method"; validation adds the reasons that
depend on rendering (a type outside the renderable subset, a bound that refers to type parameters, a by-name parameter).
The synthetic dump differs from the ABI 1 baseline in exactly the nine messages concerned (`m2-reason-dump-diff.txt`),
for example `synth.edge.Ranked.better(other: Ranked#0) is not invocable: parameter other: Ranked#0 is outside the
renderable subset`. Codec and runtime tests cover the invariant (index `-1` exactly with a non-empty reason) and the message.

**Size limits of 10.7** (`m2-size-limits.txt`, `sbt ap0LargeClass/largeCheck ap0LargeModule/largeCheck`):

| | Class with 1,000 members (`large.Wide`) | Module with 10,000 classes (`big.*`) |
|---|---|---|
| Content | 334 `var`s, 333 parameterless `def`s, 333 methods with two parameters, each annotated | 10,000 classes with two properties and a method, plus the main |
| Encoded text | specification 80 KB in 2 string constants | index in 11 string constants |
| Split code | `get` 11 ranges, `set` 11, `invoke` 6, `annotationInstance` 16 | loader 20 ranges of 512 |
| Build | generator 0.17 s, both passes a few seconds | plain compilation about 3 min and second pass about 5 min (file times; no task timings in that run), generator 13.7 s for 3.9 MB of encoded text; 649 s in all with a 6 GiB sbt heap |
| On the JVM | registry loads; all 2,334 dispatch checks (every getter, setter, method and annotation instance) pass | 10,001 classes in the registry; first, middle and last class constructed, invoked, found by run-time class |

The 10,000-class module bootstrapped in 615 ms on the JVM before the loader fix of 7.5 (every metadata class loaded by the
verifier) and in 146 ms after it (one run each, `m2-size-limits.txt`, `m3-final-checks.txt`). Its module class has 1.27 MB and about 30,000 constant-pool entries: the class-file
limit of 65,535 entries will stop a single module class at roughly 20,000 described classes (section 13).

## 6. Measurement method

As AP0 (`docs/ap0/report.md` 6), with more runs, by `scripts/measure-phase1.ps1`:

* **Builds.** sbt's own task timings (`-Dsbt.task.timings=true`): `ap0Synthetic / Compile / compileIncremental` (plain
  compilation), `Reflect / reflectionGenerate` (generator task), `Reflect / compileIncremental` (second pass). A freshly
  started server with a private, empty action cache (`SBT_LOCAL_CACHE`), one warm-up build, then one discarded cold clean
  build and five measured ones. Every measured state was never built before: a clean build first changes a comment in
  `C0500` to a random marker; an edit adds a `val` with a random name to `C0500`. Default sbt heap (1 GiB) for both ABIs.
* **Static.** Lines and bytes of the generated sources, class files and TASTy of the synthetic module, divided by the
  1,112 described classes (module class included).
* **Native.** `ap0Synthetic/measureNative`: five cold JVM processes with and without metadata; three executables
  (`-J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces`): with metadata, without metadata (the module
  JAR replaced by its class directory), and new: without metadata but with every member the dispatchers call reachable
  (`synth.reach.Main`, generated by `scripts/GenerateSynthetic.java`); five runs of each. Registry bootstrap and first
  descriptor are printed by the mains.
* **Snapshots.** Each ABI was measured from a detached checkout of its commit in the scratch directory, so that work in
  this checkout could not touch the build being measured; nothing was compiled in parallel.

| Run | Commit | Evidence | Conditions |
|---|---|---|---|
| ABI 1 | `8d46c47` | `measure-abi1/` | quiet (CPU 3 to 11 % before and between parts) |
| ABI 1, native part again | `8d46c47` plus the reach-classpath fix | `measure-abi1-native-rerun/` | quiet; the first run's third executable lacked `reflection-runtime` and failed at start |
| ABI 2 | `be51e4b` | `measure-abi2/` | quiet (0 to 15 %) |
| ABI 2 with the fixes of 7.5 | `fdfb08d` | `measure-abi2-final/` | **disturbed**: a JVM of another project on this machine (pid 18536, `-Xmx6G`) grew from 1.8 to 3.7 GB during the run; plain compilation took 21 s instead of 15, one edit 30 s, the JVM without metadata 484 ms instead of 80. Not used. |
| ABI 2 with the fixes, static and native part again | `fdfb08d` | `measure-abi2-final-runtime/` | quiet (2 to 15 %), the foreign JVM idle |

The two fixes of 7.5 change only the module class's loader cases and the codec's reader; build times are taken from the
undisturbed run of `be51e4b`, runtime numbers and sizes from `measure-abi2-final-runtime`. Load I could not control: the
desktop applications of this machine (browser, launchers) and four idle JVMs of other projects (process lists in
`load-*.txt`).

## 7. Analysis of the budgets

### 7.1 Generated class file per class (missed: about 5.0 KB against at most 3 KB)

`scripts/ClassFileSizes.java` over the 1,112 generated classes of the synthetic module (module class excluded):

| Bytes per generated class (1,112 classes, module class excluded) | ABI 1 | ABI 2 |
|---|---|---|
| total | 9,563 | 4,903 |
| constant pool without the largest string | 5,734 | 2,310 |
| largest string constant (ABI 2: the specification) | 357 | 947 |
| bytecode | 1,454 | 503 |
| bridge methods (complete) | 413 | 413 |
| line numbers, local variables, method parameters | 1,333 | 479 |
| stack maps | 112 | 112 |
| method headers, class header and attributes (TASTY, Signature, ...) | 181 | 163 |

(`m3-class-file-sizes.txt`; the budget row of section 1 includes the module class: 5,036 bytes.)


* **The specification is a fifth of the class file** (about 950 bytes as one string constant). The format is already compact (single-character tags, relative symbols, a type table); what remains is names: class ids, member ids, parameter names, full and binary names.
* **The constant pool is almost half** and is not the specification: it holds the names and descriptors of everything the dispatch code touches (each property getter and setter, each method with its descriptor, each class literal, each cast target, the boxing helpers of `BoxesRunTime`), the generic `Signature` strings of the five overriding methods, and the attribute names.
* **Bridges, about 0.4 KB.** `ClassMetadata[T]` is generic, so each of `construct`, `get`, `set` and `invoke` overridden at a concrete `T` gets a compiler bridge with its own code, line table, parameter table and descriptor.
* **Debug attributes, about 0.5 KB** (line numbers, local variables, method parameters). Scala 3.9 has no `-g` option; they cannot be switched off for generated code.

What would reduce it, none of it a layout change: dispatch methods on `AnyRef` instead of `T` in the SPI (no bridges, about 0.45 KB with their pool entries); one dispatch method with an operation code instead of four (fewer method headers, signatures and tables); a module-wide type and symbol table in the index, so that a class specification refers to common types by number (estimated 150 to 300 bytes per class). Even all three together leave about 4 KB, so the budget of 3 KB is not reachable with dispatch as code per class. The budget should be re-based on the measured 5 KB, or decided together with the SPI changes above (4.5).

### 7.2 Clean build (missed narrowly: 2.13 (1.94 to 2.49) against at most 2)

Phase times of one clean build in the measured runs (medians): plain compilation 14.9 s, "generator" 11.9 s, second pass 17.9 s.

* **The "generator" phase is mostly sbt.** The generator itself reports 2.3 s (`generator-ms`, run 1 to 4; 5.5 s in run 5). The rest of the task is `Def.declareOutputDirectory` for the directory of generated sources: sbt stores its 1,014 files in the action cache synchronously, 9.7 s in an instrumented clean build (`reflectionGenerate[...]: declared the output directories in 9705 ms (sources 9658 ms)`). ABI 1 paid the same (task 14.2 to 17.2 s, generator 2.9 to 4.8 s). With the generator's own time the ratio is (2.3 + 17.9) / 14.9 = 1.37, within the budget.
* **The second pass is dominated by the typer.** Compiler phase profile (`-Yprofile-enabled`, warm server, one clean build): plain compilation 7.8 s, of which typer 1.2 s, inlining 2.8 s, back end 1.7 s; second pass 17.0 s, of which typer 10.5 s (62 %), back end 1.8 s, inlining 1.4 s. The 1,013 generated files have 49,000 lines against 14,400 of the application; typing them costs about 9 ms per class. The encoded strings are cheap to parse (parser 0.24 s); the dispatch code is what costs: every case is a fully rooted call with casts to fully rooted generic types, and overloaded members need overload resolution.
* What would reduce it: (a) in the build, not storing the generated sources in sbt's action cache, or storing them once as an archive: phase 3, 12.1, with the cache-restore behaviour of F8 to keep; (b) in the generated code, fewer typed expressions per case (casts to erased types where the parameter is not generic; one dispatch method instead of four; a module-wide helper for rooted names), each to be measured; (c) scope narrowing (4.5).

### 7.3 Edit of one class (met)

Generator plus second pass 2.46 s (2.41 to 2.49) against at most 4 s; ABI 1 2.53 s. As in AP0 the generator runs over the whole module (1.6 s of the 2.5 s; Q-13). The second pass compiles the one changed file.

### 7.4 Native executable (met narrowly: 11.8 KB per class against at most 12 KB)

| Executable (synthetic module, 1,112 classes) | ABI 1 | ABI 2 |
|---|---|---|
| without metadata | 13.46 MiB | 13.61 MiB |
| without metadata, application reachable (third executable) | 21.70 MiB | 21.86 MiB |
| with metadata | 58.89 MiB | 26.09 MiB |
| growth with metadata, per class | 42.8 KB | 11.8 KB |
| of which application code made reachable | 8.25 MiB | 8.25 MiB |
| of which metadata | 37.19 MiB | 4.23 MiB |

Code area / image heap (from the image builder's report in `measure-abi1-native-rerun` and `measure-abi2`): ABI 1 with metadata 44.71 / 13.50 MiB, ABI 2 13.86 / 11.50 MiB, reachable without metadata 12.73 / 8.63 MiB, without metadata 6.46 / 6.75 MiB. Per package of the synthetic module the code area is 3.64 MiB with ABI 1, 629 KiB with ABI 2 and 397 KiB with the application alone; so the dispatch code of 100 classes is about 230 KiB of machine code (2.3 KB per class), the specification code of ABI 1 was about 33 KiB per class. The image heap grows by 2.9 MiB with ABI 2 over the reachable executable: 1.3 MiB string data (the encoded specifications, one byte per character), 1.0 MiB code metadata (frame information of the dispatch code), 0.3 MiB `Class` objects and hubs of the 1,113 metadata classes.

Two corrections to the method: the third executable contains the code of its own main (2.09 MiB in package `synth.reach`), which calls every member and has no counterpart in the executable with metadata; the application code made reachable is therefore closer to 6.2 MiB and the metadata to 6.3 MiB (5.9 KB per class). "By the same method" as AP0 (with minus without, divided by the classes) the budget is met with little margin; every further entry point of 10.1 (`update`, defaults, `newArray`) adds dispatch code per class.

### 7.5 JVM registry bootstrap (missed before the fixes, met after them)

The first ABI 2 measurement (`measure-abi2/`) added 79.7 ms to the bootstrap (159.3 ms with, 79.6 ms without metadata). Two causes:

1. **The verifier loaded every metadata class.** `-Xlog:class+load` showed all 1,113 metadata classes loaded during registry assembly, right after `ClassMetadata`, in slot order: when HotSpot verifies the module class, it checks each `new X$$Reflection` of the loader switch against the return type `ClassMetadata`, and checking one class type against another needs both loaded. AP0's 130 ms had the same cause in part. Fix: each case returns `(new X$$Reflection(): AnyRef).asInstanceOf[ClassMetadata[?]]`; a `checkcast` needs no assignability check. After the fix two classes are loaded (`C0500$$Reflection`, used by the main, and an unrelated JDK class).
2. **Cold decoding.** `scripts/BootstrapProbe.java`: in a cold JVM the first decoding of the 82 KB index took about 70 ms, the second 2.5 ms: the first runs interpreted, character by character through `String.charAt`. Fix: the reader works on a `char[]` and checks every field in one pass.

Final (`measure-abi2-final-runtime`): registry bootstrap 98.7 ms with metadata (91 to 100) and 80.9 ms without (77 to 84), so the index adds 17.7 ms; time to first descriptor with members 125.7 ms (ABI 1: 224 ms). What remains is decoding the index and building the registry maps, run partly interpreted; build-time initialisation (13.4) would remove it on the JVM with an AOT cache as well as in the native image.

### 7.6 Native registry bootstrap (met within noise)

With metadata 1.70 ms (1.67 to 1.80), without 0.94 ms; ABI 1 1.67 ms (1.66 to 1.77) and 0.87 ms. What the metadata adds is 0.77 ms against 0.79 ms in ABI 1, the absolute medians differ by 0.04 ms with overlapping ranges; I count that as no regression. Before the reader fix of 7.5 ABI 2 took 2.0 ms (metadata 1.1 ms): decoding the index costs more than running AOT-compiled code that builds the same entries, and the char-array reader closed the gap. Time to first descriptor with members: 1.83 ms (ABI 1 1.75 ms), which includes decoding one class specification. If this budget is tightened, build-time initialisation of the registry (13.4) is the lever, not the format.

## 8. Findings

**P1-F1. A fresh checkout on Windows failed the AP0 golden test.** With `core.autocrlf=true` (this machine, and the default of Git for Windows) the golden files were checked out with CRLF; the generator writes `\n`, the test compares bytes. AP0 passed in a checkout whose files had been written by the tools. Fixed with `.gitattributes` (`eol=lf` for the golden directories). Phase 3's "byte-identical across Linux and Windows" needs the same rule for every generated-text oracle.

**P1-F2. Registry assembly on the JVM loaded every metadata class.** The bytecode verifier, checking `new X$$Reflection` of the loader switch against the return type `ClassMetadata`, loads `X$$Reflection` (7.5). It cost about 45 ms of ABI 2's bootstrap at 1,112 classes and contributed to AP0's 130 ms; with 10,000 classes the bootstrap was 615 ms before the fix and 146 ms after it. Fixed by a cast through `AnyRef`. The same rule applies to any generated code that returns or passes a generated or application class where a different class type is expected: it makes the verifier load it.

**P1-F3. Most of the "generator" phase of a clean build is sbt, not the generator.** `Def.declareOutputDirectory` for the directory of generated sources stores its 1,014 files in the action cache synchronously, 9.7 s in an instrumented clean build; the generator itself took 2.3 s. It was the same in ABI 1 and therefore in AP0's numbers. Incremental edits are not affected (0.5 s).

**P1-F4. The second pass is typer-bound.** 62 % of the second pass is the typer (10.5 s of 17.0 s, warm), against 16 % for plain compilation; about 9 ms per generated class.

**P1-F5. Cold decoding through `String.charAt` is slow.** The first decoding of the 82 KB index in a cold JVM took about 70 ms, the second 2.5 ms. The reader now works on a `char[]` and checks each field in one pass.

**P1-F6. The edge golden of milestone 1 was silently incomplete.** A type description from TASTy contains line breaks (`refinement synth.edge.Shape {\n  def extra: scala.Int\n}`); the report printed it raw, and the subset filter of the golden test dropped the rest of the class after it. Both sides of the comparison used the same filter, so the test passed. Fixed in milestone 2: the report escapes control characters. Text that ends up line-based must not carry raw line breaks; the codec escapes them anyway.

**P1-F7. Scala 3.9 has no `-g` option.** Line numbers, local variables and method parameters (about 0.5 KB per generated class) cannot be switched off for generated code.

**P1-F8. A module class carries about three constant-pool entries per described class.** At 10,000 classes the module class has 1.27 MB and about 30,000 entries; the class-file limit of 65,535 entries ends a single module class at roughly 20,000 classes.

**P1-F9. `dependsOn(project)` does not pass on runtime-scoped dependencies.** The third executable's main had no `reflection-runtime` and failed at start in the first ABI 1 run; it was fixed and the native part re-run.

## 9. Continuous integration (milestone 4)

`.github/workflows/ci.yml`: one job per operating system (`ubuntu-latest`, `windows-latest`, `fail-fast: false`), Bash on both. Steps: checkout; GraalVM for JDK 25 with native-image (`graalvm/setup-graalvm@v1`, `distribution: graalvm`, `java-version: '25'`, sbt dependency cache); the sbt 2.1.2 launcher (`sbt/setup-sbt@v1`, its own disk cache off so that one cache mechanism is used); on Linux `build-essential` and `zlib1g-dev` for native-image; then, each as one `sbt --server -batch` invocation so that a failing step names the failing check: compile (including the synthetic module) and the unit tests; the golden test; both forbidden-API scans; the agent trace; the JVM and native conformance runs with comparison. Reports are uploaded as an artifact per operating system (`actions/upload-artifact@v7`). Versions and inputs are those documented on 2026-12-01 in the READMEs and `action.yml` files of the four actions (checkout `v7`, setup-graalvm `v1`, setup-sbt `v1` with `sbt-runner-version`, upload-artifact `v7`).

**Made independent of the operating system for Linux.**

| Where | Before | Now |
|---|---|---|
| `.gitattributes` | none; with `core.autocrlf=true` (this machine, and the default of Git for Windows) a fresh checkout turned the golden files into CRLF and the AP0 golden test failed byte for byte | the golden directories are `eol=lf` on every platform |
| `scripts/sbtc.ps1`, `verify-incremental.ps1`, `measure.ps1` | wrote into `docs/ap0/evidence` | write into `docs/phase1/evidence` (they remain PowerShell; CI does not need them) |
| `project/Ap0.scala` | already chose `java.exe`/`java`, `native-image.cmd`/`native-image`, the `.exe` suffix and `NUL`/`/dev/null` by `os.name` (AP0) | unchanged; the new tasks (`registryDump`, `scriptSources`, `largeRun`) use the same helpers |
| path separators | `File.pathSeparator` everywhere in build code; the generator writes `/` in every path it records | unchanged |

**Verified on Windows.** The five steps as the workflow runs them (Git Bash, one-shot `sbt --server -batch`, a fresh private action cache, the workflow's `SBT_OPTS`) pass on this machine: compile and unit tests 105 s, golden test 32 s, both scans 7 s, agent trace 9 s, JVM and native conformance with comparison 26 s (`m4-ci-steps-local-windows.txt`).

**Unverified.** Nothing ran on Linux or on GitHub's runners: the workflow file is untested, and so are native-image on `ubuntu-latest` (toolchain, `zlib`), the agent's JSON on Linux, `sbt --server -batch` with `setup-sbt` on both runners, MSVC discovery by native-image on `windows-latest` (the setup-graalvm templates run native-image there without an extra step; its documentation does not mention MSVC), the run time against the 90-minute limit, and whether `actions/checkout@v7` leaves `core.autocrlf` as Git for Windows sets it. The PowerShell scripts (incremental scenarios, measurements) have no Bash equivalent.

## 10. Deviations from the architecture document

The deviations of AP0 (`docs/ap0/report.md` 9, `runtime-half.md` 6) still apply except D2, D20, D21 and D26, which ABI 2 resolves (encoded index; reason in the specification; the generator builds the shared model; index as chunked strings).

| # | Document | Implemented | Reason |
|---|---|---|---|
| P1 | 4.4: the class-token array one literal per line | All class literals on one line | Lines per class is a budget; the array is not reviewed line by line, the decoded model is |
| P2 | 4.4: listing of the format (`instance=0 table=str:users`, explicit `t` and `c` prefixes, `parameter` records) | Single-character tags, plain numbers for references, `~` for symbols relative to the class, an end record with a checksum | 4.4 says the grammar is the codec's; the compact form keeps the specification near 1 KB per class (section 7.1) |
| P3 | 10.1: `ClassMetadata.classes`, positions "the specification refers to" | Position 0 is always the described class; the others in order of first use | Stable and testable; the runtime checks every position against the array length |
| P4 | 10.9: what is encoded includes "modifiers" and "proxy keys" | Not encoded | Milestone 1 changes no content (the task); modifiers are not modelled yet, proxies are phase 5 |
| P5 | Milestone 1 "same model" | The model gained two fields the generator needs to render calls from it: the parameter clauses of a constructor or method (with `using`/`implicit`) and the type parameters of a method (name and bounds). Neither is visible through the API; the registry dumps are unchanged | The generator renders from the shared model (4.2 item 3); without them it would need a second model of the members |
| P6 | 9.2: module index "names, kinds, annotation types, base classes and the proxyable flag" | No proxyable flag | Phase 5 |
| P7 | 13.5 Static | The scan also covers the generated classes of the size-limit projects only when run by hand | They are not part of the default build |
| P8 | 10.3 by-name | Unchanged from AP0 (D24): not invocable, now with the reason in the specification | ByNameCall is phase 1 "then" work, not this step |

## 11. Proposed corrections to the architecture document

| # | Section | Problem | Proposal |
|---|---|---|---|
| C1 | 4.4, 10.9 | The listing shows a verbose record syntax | Show the compact form of section 3, or only the decoded form; state the end record and relative symbols |
| C2 | 9.3, 14.4 | Registry assembly on the JVM loads every metadata class: the bytecode verifier checks each `new X$$Reflection` of the loader switch against the return type `ClassMetadata` and must load `X$$Reflection` to do so (finding P1-F2) | Generated loader cases return through a cast from `AnyRef` (section 7.5); state in 9.3 and 13.1 that generated code must not make the verifier load metadata or application classes |
| C3 | 10.1, 10.7 | No rule for range splitting | Dispatch methods split above 64 cases (HotSpot does not compile methods above 8,000 bytes of bytecode), the loader above 512 slots; one private method per range |
| C4 | 10.9 "Evolution" | "Additions that an older reader can skip" has no mechanism | The extension record `x`; any other addition changes the version |
| C5 | 10.9, 4.5 | No integrity rule for the text | The end record with checksum: truncation, lost chunks and single-character changes are detected before decoding |
| C6 | 14.4 | The class-file budget and the per-class native budget are not reachable with the dispatch layout of 4.4 (section 7) | Re-base the budgets on the measured ABI 2 numbers, or decide the SPI changes of section 7.1 first |
| C7 | 14.4 method | "Generator" in the build includes sbt's caching of the generator's outputs | Report the generator's own time and the task time separately (section 7.3) |
| C8 | 5.4 | ABI 1 not supported further | Confirmed: the runtime accepts 2 to 2 and says so |
| C9 | 6.3, 10.9 | `Type.Lambda` and `Type.Annotated` were turned into `Unsupported` by the ABI 1 emitter | The codec carries both; the conversion still does not produce them |
| C10 | 12.4 | Command-line options | Add `--report`, `--chunk-size`, `--dispatch-range`, `--load-range` |
## 12. Commits

| Commit | Milestone |
|---|---|
| `8d46c47` | 0: equivalence oracle (registry dump), ABI 1 baseline, measurement script, third executable, LF for golden files |
| `62da1d4` | 1: ABI 2 (model, codec, runtime, generator, module id rule, golden oracle, tests); equivalence and all checks |
| `be51e4b` | 2: reason for not-invocable members; size limits |
| `fdfb08d` | 3: measurement of ABI 2; loader cast and char-array reader; analysis tools |
| the commit holding this report | 3 and 4: evidence of the final runs, CI workflow, this report |

## 13. Open issues

* **Linux and CI.** Nothing ran on Linux; the workflow never ran on GitHub (section 9). Exit criterion 1 of AP0 and the first criterion of phase 1 remain open until it does.
* **Class-file budget.** Needs a decision: re-base it, or change the SPI (dispatch on `AnyRef`, one dispatch method) and measure again (7.1).
* **sbt's action cache for generated sources** (P1-F3): phase 3, together with F8 of AP0 (restoring generated sources from the cache).
* **Second-pass typer cost** (P1-F4): the candidate reductions of 7.2 (erased casts where the parameter type allows, fewer dispatch methods) were not tried.
* **Module class limit** (P1-F8): split the loader across classes before a module reaches about 20,000 classes.
* **10,000-class module**: no native image of it was built; its JVM bootstrap (146 ms after the loader fix) is a single run.
* **F1 of AP0** (stale TASTy after a change to an annotation class): unchanged; s4b still fails in the incremental scenarios.
* **By-name parameters** remain not invocable (now with the reason); `ByNameCall` belongs to the rest of phase 1.
* **`Type.Lambda` and `Type.Annotated`**: the codec carries them, the shared conversion does not produce them; nothing tests them end to end.
* **Generator in a fresh JVM**: in the bench of `measure-abi2` the forked cold run took 9.1 s (ABI 1 3.9 s) while the golden test's forked runs of the same generator took 3.7 s; not analysed.
* **Evidence size**: `m0-abi1-synthetic-registry-dump.txt` is 7.3 MB of text, kept because the task asks for the baseline as text.
* **The instrumentation of `reflectionGenerate`** (time to declare outputs and to list them) is kept as an info line in the build log; phase 3 may drop it.
## 14. How to reproduce

From PowerShell in the project root (the thin client does not start from Git Bash on this machine; `sbt --server -batch <commands>` works from both):

```powershell
sbt --client "compile; ap0Synthetic/compile; reflectionApi/test; reflectionRuntime/test; ap0GoldenTest; forbiddenApiCheck; ap0Synthetic/forbiddenApiCheck; ap0Native/agentTrace; ap0Native/nativeCompare"
sbt --client "ap0Native/registryDump; ap0Synthetic/registryDump; ap0Synthetic/noModuleCheck"
sbt --client "ap0LargeClass/largeCheck; ap0LargeModule/largeCheck"     # needs a server heap of 4 GiB or more: $env:SBT_OPTS = "-Xmx6g"
scripts/verify-incremental.ps1 -FreshCache
scripts/measure-phase1.ps1 -Tag abi2 -Root <a clean checkout of the commit to measure>
java scripts/ClassFileSizes.java target/out/jvm/scala-3.9.0/ap0-synthetic/reflect-classes/synth
```

The ABI 1 baseline is reproduced from commit `8d46c47` (milestone 0) with the same `measure-phase1.ps1`; its native part was re-run after the reach main's classpath was fixed (`measure-abi1-native-rerun/`).
