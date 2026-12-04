# Phase 6b: performance and native optimisation

| | |
|---|---|
| Date | 2026-12-04 |
| Scope | Session 6b of phase 6 (row "6b" of 18, criteria of 19): every benchmark of 14.4, megamorphic call sites and the error path, the JVM registry bootstrap on a quiet machine (open point 7 of 6a-T), the type-document decode on the first `typeInfo` (11.3 point 4 of the phase-4 report); the proxy handler (11.8, decision (4) of 11.7, 8(b) of phase 5, open issue 8 of 6a-P); the alternatives of 10.8 and a recommendation for 16.5; build-time initialisation (13.4, CDI RR-14); the native-image notes of 13.2; Q-2, CDI RR-5 and Q-39 |
| Environment | Windows 11 Pro, Intel i7-14700KF (28 logical CPUs; measured with the processor affinity `0xFFFF`, the 16 logical CPUs of the P-cores), 32 GiB, shared with other sessions; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the static set) |
| Branch | `claude/phase6b-performance-d8816b`, cut from `master` at `a5ecf08` (ABI 4), `master` merged at `df95dec` (6a-X, 6a-T, 6a-P) and `0edbb13` (revision 13, documents only); commits in section 15 |
| Status | Done on 2026-12-04: every item of row 6b built or decided with its reasons (sections 1 to 7; decisions B1 to B18 in 13), measured after the merge of 6a-P on the final code (2, 11), every budget of 14.4 met, every check green locally (10); CI green on `f7e80ad`, the code of this report ([run 47363861877](https://github.com/anjunar/scala-ee-reflection/actions/runs/47363861877), 14) |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named), and for decisions: decided as recommended; **[A]** assumed. Evidence is in
[`evidence/performance/`](evidence/performance/) as `.txt` files. `docs/ARCHITECTURE.md`, every earlier report and its
evidence, `spikes/**` and the other repositories were not changed. Nothing was merged into `master`; only this branch
was pushed. `publishLocal` ran only into a scratch Ivy home. Every decision below was taken as recommended, by the
owner's instruction of 2026-12-03 ("nimm bei jeder Entscheidung deine eigene Empfehlung und frag nicht nach"); each
names the alternative it rejects (section 13).

**ABI.** No ABI version changed, no format changed, the SPI is unchanged, and the generated code is unchanged (the
golden files of every module are byte-identical to `master`'s). What 6b changed in the runtime (the invocation
contexts of 3.1, the handles' cold paths of 3.5, the argument checks of 4.1) is internal.

## 1. Result

* **Every benchmark of 14.4 is implemented and measured on the final code** (section 2), megamorphic call sites and the
  error path included, in two ABAB series against a snapshot of `master` `df95dec` with the load of every step
  accounted. **Every budget of 14.4 is met** (section 11): class file 4,410 bytes per class (4.5 KB); clean build 1.65
  and 1.75 times plain compilation (2 times); edit 2.74 and 2.65 s (4 s); native metadata alone 401.5 to 402.8 bytes
  per member on the synthetic module and a median of 421.6 on the realistic module (450 bytes); JVM bootstrap added by
  the index 10.0 to 10.5 ms on a quiet machine (30 ms); native bootstrap 1.75 to 1.77 ms against 1.74 to 1.78 on `master`
  (no regression); every invocation budget. For megamorphic call sites, whose budget 14.4 sets "when measured", the
  report proposes the monomorphic one, at most direct + 15 ns at 64 receiver classes; measured direct + 3.4 to 4.2 ns at 64 receiver classes (5.8 to 6.6 ns per call).
* **The proxy handler** (section 3): a context form C2 scalar-replaces (form D, built): three interceptors of different
  classes cost 7.5 to 7.8 ns on C2 instead of 22, and the same class three times 12.2 to 12.5 ns instead of 22; the
  native three-interceptor path is profiled and 1.0 to 1.4 ns faster than `master` in the program of 11.8, equal in a
  program with four interceptor classes; the first call per shape on HotSpot is the trait descriptor's own first use,
  which the AOT cache cuts by 64 %; the 56 bytes of `Exotic` on C2 are the generated override's array and boxes,
  accepted. The handles' cold paths are out of line (built): a proxy costs 9.0 KB of native image per trait shape
  instead of 14.1, 21.7 KB per class with its delegating forms instead of 30.5, 6.8 KB per intercepted subclass
  instead of 8.0; with all three forms per class 39.4 KB, against 17.0 KB on `master`, whose compiler does not inline
  the handle in that one program (3.5).
* **10.8** (section 4): none of the four alternatives is built for 1.0; the argument checks run without a loop for up to
  four arguments, so that the caller's argument array is scalar-replaced where the JIT inlines the call (built: no
  allocation by `invoke` and `newInstance` on the Graal JIT, nor on C2 for up to one argument). **16.5**: a recommendation to 6c.
* **Build-time initialisation** (section 5): works with the Scala library initialised at build time, removes the
  registry bootstrap from a native start; an opt-in option line of the application, verified in CI. **13.2** (section
  6): both notes are GraalVM's own. **Q-2** (7.1): `All` stays the default. **RR-5** (7.2): built. **Q-39** (7.3): built,
  always on; a clean build of the synthetic module 7 to 10 s shorter on this machine.
* Deviations and open points in section 14: a class with all three proxy forms takes 39.4 KB of native image on B against 17.0 KB on `master` in the one program measured, a whole-program inlining decision of the native compiler (the option of 3.5 gives 17.2 KB); the second series was finished outside its driver while other sessions built; open are `subtypesOf` with type arguments, computed on every call, the generator's 0.2 s more in clean builds, the inlining-dependent native size of proxies, and 48 bytes per four-argument `invoke` on C2.

### Requirements of section 19

| Criterion of 6b (19) | Result | Section |
|---|---|---|
| All benchmarks of 14.4 implemented, megamorphic call sites included, results published in the repository, every budget met or its deviation explained and accepted | **Met** **[V]**: every benchmark of 14.4 on the final code, megamorphic call sites and the error path included, results in `evidence/performance/`; every budget met (the megamorphic one proposed from the measurement) | 2, 11 |
| The native three-interceptor path and the first call per shape on HotSpot profiled (decision (4)); the context form C2 can scalar-replace tried (8(b) of phase 5) | **Met** **[V]**: both profiled, the context form built (form D) | 3.1 to 3.3 |
| Build-time initialisation (13.4, CDI's RR-14) measured and decided; the unexplained notes of 13.2 identified | **Met** **[V]**: an opt-in option line, verified in CI; both notes GraalVM's own | 5, 6 |
| Q-2 decided from measurements; CDI's RR-5 met | **Met** **[V]**: `All` stays the default; RR-5 built as four root rules of `Annotated` | 7.1, 7.2 |
| The JVM registry bootstrap added by the index measured on an idle machine against 30 ms | **Met** **[V]**: 10.0 to 10.5 ms | 2.1 |
| Row 6b of 18: the native size of class proxies with a build report (open issue 8 of 6a-P) | **Done** **[V]**: cause found in the build reports and inlining traces, the cold paths out of line, the experimental option measured and left to applications | 3.5 |

| Requirement of every phase (19) | Result | Section |
|---|---|---|
| The conformance suite green on the JVM and in a native image | **Met** **[V]**: the conformance suite and the phase-5 suite on the JVM and in a native image, results identical, in `verify-static` with Scala 3.9.0 and 3.10.1, and in CI | 10 |
| On Linux and Windows | **Met** **[V]**: locally on Windows; CI on `ubuntu-latest` and `windows-latest` (run 47363861877 at `f7e80ad`, 16 of 16 jobs green, one after a rerun for HTTP 429) | 10, 14 |
| For Scala 3.9 LTS and the current Next release | **Met** **[V]**: `verify-static` with Scala 3.9.0 and with 3.10.1 (golden test against the oracles of 3.9.0), and the Scala Next jobs of CI | 10 |
| No new forbidden-API finding | **Met** **[V]**: 0 violations, the 14 exempt findings of `master`; no `invokedynamic` in generated code | 10 |
| Negative tests | **Met** **[V]**: 6b adds no unsupported construct; the error path of 14.4 is benchmarked (2.5) and the negative modules of earlier phases run unchanged in `verify-static` | 2.5, 10 |
| The budgets of 14.4 | **Met** **[V]** on both measuring modules, on the final code | 11 |

## 2. The benchmarks of 14.4

**Method.** The numbers of this section, of 3 and of 11 come from two series that `scripts/measure-abab.ps1` (section
8) ran on 2026-12-04 after `master` `df95dec` was merged (`abab-series.txt`). **A** is a detached snapshot of `master`
`df95dec`; **B** this branch at `6eb915b` (the merge), whose code is the head's but for the split of `firstFailure`
(`d79ff2a`, 4.1); the second series re-measured, against A again, what that split touches, on **B′** = `d79ff2a`. Every
process ran with the processor affinity `0xFFFF`. Before each step the driver waits until the machine's busy time over
15 s is under two cores; per step it records its own CPU time (a Windows job object holds every process it starts) and
the foreign CPU time (busy time minus its own). Other sessions and applications took 1.0 to 2.1 cores in most steps;
the exceptions are named where their numbers appear. JMH: one fork, 4 × 1 s warm-up, 5 × 1 s measurement, `-prof gc`;
"Graal JIT" is GraalVM's default JIT, "C2" the same JVM with `-XX:-UseJVMCICompiler`; bytes are `gc.alloc.rate.norm`
per operation. The JMH suites of 6b are `ap0PerfJmh` (`BaselineBenchmark`, `MegamorphicBenchmark`, `LookupBenchmark`,
`ErrorPathBenchmark`, `AlternativesBenchmark`) and `ap0Phase5Jmh` for proxies; their JDK baselines (`Constructor`,
`Method`, `MethodHandle`, `VarHandle`) are `static final` constants (`Handles.java`), the descriptors fields of the
benchmark state, as a framework holds them.

### 2.1 Application start-up and registry bootstrap

**Start-up [V]** (`startup.txt`; `ap0Startup10000/startupMeasure`, B, ten fresh processes per configuration, medians).
The registry bootstrap is the index decode and merge (provider lookup, `ServiceLoader`, the modules' indexes); "first
descriptor" the first descriptor with its members, from the first line of `main`.

| Synthetic classes | 100 | 1,000 | 10,000 |
|---|---|---|---|
| JVM cold, empty program, process wall | 115.0 ms | 118.5 ms | 128.0 ms |
| JVM cold, with metadata, process wall | 197.5 ms | 206.5 ms | 274.0 ms |
| … registry bootstrap (without metadata: provider lookup only) | 49.5 ms (35.2) | 57.7 ms (34.7) | 106.8 ms (35.9) |
| … first descriptor | 75.4 ms | 82.6 ms | 134.3 ms |
| JVM with JDK 25's AOT cache (13.6), empty program, process wall | 58.0 ms | 58.0 ms | 58.5 ms |
| … with metadata, process wall | 93.0 ms | 102.5 ms | 143.0 ms |
| … registry bootstrap; first descriptor | 20.1; 25.9 ms | 30.5; 37.6 ms | 65.5; 73.6 ms |
| Native image, empty program, process wall | 19.0 ms | 19.0 ms | 19.5 ms |
| … with metadata, process wall | 22.0 ms | 22.0 ms | 28.0 ms |
| … registry bootstrap (without metadata); first descriptor | 0.97 (0.86); 1.04 ms | 1.54 (0.82); 1.62 ms | 6.62 (0.81); 6.70 ms |
| Native executable with metadata; without | 15,736,832; 14,295,040 bytes | 18,194,432; 14,303,232 bytes | 44,675,072; 14,303,232 bytes |

The AOT cache takes 104 to 131 ms off a cold JVM start with metadata, about half; the native image starts in 22 to
28 ms. At 10,000 classes the index adds 71 ms to a cold JVM's bootstrap and 5.8 ms to a native one, growing with
the classes through the index decode (10.7).

**The JVM bootstrap added by the index [V]** (`boot-quiet.txt`). 6a-T could not determine it on a loaded machine.
Here the programs that `measureNative` builds for the synthetic and the realistic module, on A and on B′, each with and
without metadata (eight configurations, the same `java` command lines as its cold runs), ran in two runs of 21 rounds
of fresh JVMs, every configuration once per round, forward and backward in turn, with the processor affinity `0xFFFF`,
while no build of any session ran. The machine's busy time over 15 s before and after was 1.67 and 3.98 cores in the
first run and 2.44 and 1.77 in the second (browsers and the desktop applications of the machine; during the runs 3.7
and 5.1 cores, their own JVMs included). Registry bootstrap, median of 21 runs, ms, first run; second run:

| Module, side | With metadata | Without metadata | Added by the index: difference of the medians (median of the per-round differences) |
|---|---|---|---|
| Synthetic, A | 109.8; 109.5 | 96.6; 98.6 | 13.2 (14.0); 10.8 (11.7) |
| Synthetic, B′ | 107.0; 107.9 | 96.6; 97.6 | 10.4 (10.0); 10.3 (10.5) |
| Realistic, A | 108.1; 113.5 | 96.7; 97.4 | 11.4 (11.4); 16.1 (12.9) |
| Realistic, B′ | 108.4; 112.3 | 96.1; 97.9 | 12.3 (12.7); 14.4 (13.1) |

The index adds 10.0 to 10.5 ms to the synthetic module's bootstrap on B′ and 10.8 to 14.0 ms on A (budget 30 ms), 11.4
to 16.1 ms to the realistic module's on both; A and B′ differ by less than the two runs of one side. The process takes
233 to 248 ms with metadata and 177 to 183 ms without. The five-run medians of the native steps, taken while other
sessions built (`synthetic-native.txt`: A 9.8 to 14.8 ms, B 13.6 to 17.4 ms, one disturbed run at 28.4 ms), agree.

**Native registry bootstrap at 1,112 classes [V]** (`synthetic-native.txt`, `m1-*.txt`): A 1.782, 1.738 and 1.748 ms in
three builds, B 1.753 and 1.773 ms (1.899 in the disturbed build; B′ 1.841 ms, built while another session's build took 9.1 cores): no regression.

### 2.2 Lookup

**[V]** (`jmh-perf-c2.txt`, `jmh-perf-graal.txt`; `LookupBenchmark` over a registry of the synthetic module, the
extension corpus and the fixture `perf`; ns per call, bytes per call):

| Query | C2 | Graal JIT |
|---|---|---|
| `java.util.HashMap.get` (baseline) | 3.84 (0) | 3.15 (0) |
| `find`, hit | 6.57 (48) | 5.34 (16) |
| `find`, miss | 2.67 (0) | 2.51 (0) |
| `forClass` | 6.32 (48) | 5.20 (16) |
| `Reflection.of[T]` (type token) | 6.59 (56) | 2.60 (0) |
| `annotatedWith`, 16 results | 28.5 (112) | 28.0 (96) |
| `annotatedWith`, 1,112 results | 2,216 (4,704) | 1,789 (4,688) |
| `subtypesOf`, 64 results, no type arguments | 275 (704) | 198 (480) |
| `subtypesOf[Repo[C0500]]`, decided by conformance | 127,917 (421,839) | 114,044 (389,702) |

A lookup by name or class costs 2.0 to 2.7 ns more than a hash-map lookup, the `Some` and the descriptor cache; the
queries over an index allocate their result. `subtypesOf` with type arguments decides conformance for every candidate
on every call, uncached: 114 to 128 µs and 390 to 420 KB. 14.4 sets no lookup budget; a framework calls it once per
injection point at bootstrap. Open point 1 of section 14.

### 2.3 Construction, property access and invocation at a monomorphic call site

**[V]** (`jmh-perf-*.txt`, `BaselineBenchmark`; the SPI rows from the phase-1 benchmark of `measure-phase1.ps1`,
`m1-B1.txt`; the descriptor rows of `newInstance` and `invoke` from B′, `jmh-perf-final-*.txt`, since the split of 4.1 changed them; every other row from B, whose code is the same there). ns per call (bytes per call), C2 / Graal JIT:

| Workload | Direct | `java.lang.reflect` | `MethodHandle` / `VarHandle` | SPI | Descriptor |
|---|---|---|---|---|---|
| construct `Target(Int, String)` | 2.17 / 1.99 (24) | 2.34 / 2.35 (24) | 2.19 / 2.02 (24) | 2.37 / 2.23 (24) | 3.05 / 2.68 (24) |
| get a reference property | 0.31 / 0.31 | 0.64 / 0.74 | 0.31 / 0.31 | 0.56 / 0.58 | 1.16 / 1.02 |
| get an `Int` property | 0.31 / 0.31 | 0.84 / 0.79 | 0.31 / 0.31 | — | 1.30 / 1.05 |
| get a `Long` property | 0.31 / 0.31 | — | 0.33 / 0.32 | — | 1.24 / 1.11 |
| set a reference property (`setAny`) | 0.84 / 0.91 | 1.84 / 1.70 | 0.83 / 0.84 | 1.01 / 1.03 | 1.72 / 1.92 |
| set an `Int` property | 0.32 / 0.41 | 1.02 / 1.11 | 0.31 / 0.41 | — | 1.88 / 1.49 |
| invoke, 0 arguments | 0.31 / 0.32 | 1.00 / 1.02 | 0.33 / 0.32 | 0.98 / 0.56 | 1.61 (0) / 1.11 (0) |
| invoke, 1 argument | 0.38 / 0.37 | 1.23 / 1.20 | 0.38 / 0.37 | 1.28 / 0.96 | 2.32 (0) / 2.02 (0) |
| invoke, 4 arguments | 0.39 / 0.37 | 1.94 / 2.21 | 0.39 / 0.38 | 2.32 / 1.86 | 6.94 (48) / 4.48 (0) |

Every reflective baseline allocates nothing here but the constructed object. The JDK's `Method.invoke` held in a
`static final` field is folded by both JITs into a near-direct call (JDK 25 implements it with method handles), and is
then faster than a descriptor held in a field: 1.0 to 2.2 ns. Held in a field or an array, as a framework holds it,
it costs 4.9 to 8.8 ns (`reflect` at the megamorphic site, 2.4) and the descriptor is the faster. A descriptor call
costs its checks (the target's class, the arity, every argument's class) and the dispatcher's `tableswitch`: 0.7 to
1.0 ns over the direct access for `get`, 0.8 to 1.9 ns with up to one argument and 4.1 to 6.6 ns with four for `invoke`. On B′ C2 allocates nothing for `invoke` with up to one
argument and only the object for `newInstance`; with four arguments it allocates the caller's array and its varargs
wrapper (48 bytes, 4.1). The Graal JIT allocates nothing but the constructed object.

**Native image [V]** (`m1-A1.txt` to `m1-B2.txt`, the loop harness of 14.4, whose own 4.6 ns are in every row; A1 / B1
/ A2 / B2): public API `invoke` with four arguments 11.98 / 11.83 / 12.49 / 11.74 ns, SPI 6.27 / 6.27 / 6.25 / 6.26 ns;
`get` 5.75 / 5.85 / 5.86 / 5.68 ns; construct 8.14 / 8.92 / 7.91 / 8.11 ns. The public API costs at most 5.6 ns above
the SPI on B (5.7 and 6.2 ns on A).

### 2.4 Megamorphic call sites

**[V]** (`jmh-perf-*.txt`, `jmh-perf-final-c2.txt` and `jmh-perf-final-graal.txt` for the descriptor columns on B′; `MegamorphicBenchmark`): one call site sees 1, 2, 8 or 64 receiver classes
(`perf.mega.S00` to `S63`, each implementing `Shape.area(Int): Int`), one call per operation, the receivers in turn;
the receiver index and array loads are in every variant. `traitDescriptor`: the one descriptor of `Shape.area`, whose
dispatcher makes the interface call; `classDescriptor`: each class's own descriptor of `area` through one call site, as
a framework that iterates over described classes calls them; `classProperty`: the same for the property `side`;
`reflect`: each class's `java.lang.reflect.Method`; `methodHandle`: each class's handle, adapted to `(Shape, int)int`,
through one `invokeExact`. ns per call (bytes per call):

| Receiver classes | Direct | `classDescriptor` | `traitDescriptor` | `classProperty` | `reflect` | `methodHandle` |
|---|---|---|---|---|---|---|
| C2, 1 | 0.69 | 3.46 (0) | 3.39 (0) | 2.26 (0) | 5.41 (0) | 2.63 |
| C2, 2 | 0.72 | 3.15 (0) | 3.38 (0) | 2.01 (0) | 5.36 (0) | 2.76 |
| C2, 8 | 1.92 | 4.41 (24) | 5.11 (0) | 2.95 (0) | 5.45 (0) | 2.58 |
| C2, 64 | 2.37 | 6.57 (32) | 5.76 (8) | 4.59 (0) | 8.80 (8) | 4.06 |
| Graal JIT, 1 | 0.72 | 3.18 (0) | 2.92 (0) | 1.89 (0) | 4.88 (0) | 2.38 |
| Graal JIT, 2 | 0.79 | 3.07 (0) | 3.40 (0) | 1.88 (0) | 5.04 (0) | 2.30 |
| Graal JIT, 8 | 1.85 | 4.11 (12) | 4.31 (0) | 2.94 (0) | 5.37 (0) | 2.40 |
| Graal JIT, 64 | 2.58 | 6.63 (32) | 6.54 (32) | 5.12 (0) | 7.74 (8) | 4.06 |

At one receiver class a descriptor call through the megamorphic benchmark's site costs 2.2 to 2.8 ns over the direct call (B′, both descriptors, both JITs): the checks, the dispatcher and the receiver arrays' loads. With 64 receiver classes the direct call is itself a megamorphic interface call (2.4 to 2.6 ns) and the descriptor costs 3.4 to 4.2 ns over it, 5.8 to 6.6 ns per call. It stays 1.1 to 3.0 ns faster than a `java.lang.reflect.Method` per class (7.7 to 8.8 ns) and 1.7 to 2.6 ns slower than a `MethodHandle` per class through one `invokeExact` (4.1 ns), which has no checks. From eight classes on the caller's one-element argument array is allocated (8 to 32 bytes per call on average), as the allocation budget allows: the site no longer inlines one descriptor's `invoke` **[A]**. The split of 4.1 helped here too: at one and two classes the class descriptor took 4.4 ns and 24 bytes on C2 before it (B, `jmh-perf-c2.txt`) and takes 3.2 to 3.5 ns and nothing since. **Budget [D]**: 14.4 sets this row "when measured"; this report proposes the monomorphic budget, at most direct + 15 ns at 64 receiver classes, met with a margin of 10.8 ns (B15).

### 2.5 The error path

**[V]** (`jmh-perf-*.txt`, `ErrorPathBenchmark`, first series; B′ within 5 % of it, `jmh-perf-final-*.txt`): each call fails and the exception is
caught; ns per call (bytes per call), C2 / Graal JIT.

| Failure | Descriptor | `Method.invoke` |
|---|---|---|
| Wrong argument class | 722 / 627 (1,112) | 15,398 / 6,587 (2,752) |
| `null` for a primitive parameter | 713 / 630 (1,112) | not measured |
| Wrong target class | 697 / 597 (1,080) | 624 / 540 (1,008) |
| Wrong number of arguments | 694 / 589 (1,072 / 1,064) | 508 / 493 (808) |

A failing descriptor call costs 0.6 to 0.7 µs, nearly all of it the exception's stack trace and the message, which is
built only when the exception is thrown (7.5); the JDK takes 0.5 to 0.6 µs for its own checks and 6.6 to 15.4 µs for
a wrong argument, which JDK 25 detects only after the call has failed with a `ClassCastException` inside its method handle, and then
throws anew with that exception as cause **[A]**. The error
path stays unbudgeted (14.4).

### 2.6 Proxy overhead

**HotSpot [V]** (`jmh-proxy.txt`; `ap0Phase5Jmh`, runs A1 B1 A2 B2; ns per call (bytes per call); with three
interceptors both runs of a side, otherwise its first run):

| Proxied call | C2, A | C2, B | Graal JIT, A | Graal JIT, B |
|---|---|---|---|---|
| Direct call (trait; class) | 0.37; 0.45 | 0.37; 0.45 | 0.48; 0.48 | 0.48; 0.48 |
| JDK proxy, handler with `Method.invoke` | 2.45, 2.42 | 2.39, 2.40 | 3.14, 3.05 | 3.04, 3.04 |
| Trait proxy, fixed target, 0 / 1 interceptors | 7.00 / 7.18 (56) | 6.91 / 7.13 (56) | 4.60 / 4.60 | 4.68 / 4.73 |
| … 3 interceptors of one class | 22.12, 22.02 (200) | 12.50, 12.45 (120) | 5.65, 5.66 | 5.06, 5.04 |
| … 3 interceptors of three classes | — | 7.82, 7.80 (56) | — | 5.12, 5.02 |
| Trait proxy, contextual target, 0 / 1 interceptors | 7.08 / 7.20 (56) | 6.89 / 7.08 (56) | 4.48 / 4.76 | 4.42 / 4.70 |
| … 3 interceptors of one class | 22.18, 22.15 (200) | 12.20, 12.25 (120) | 5.64, 5.71 | 5.19, 4.94 |
| … 3 interceptors of three classes | — | 7.66, 7.51 (56) | — | 5.03, 5.03 |
| S4, 0 / 1 interceptors | 2.32 / 2.74 | 2.43 / 2.65 | 2.45 / 2.74 | 2.45 / 2.82 |
| S4, 3 interceptors of one class | 21.36, 21.53 (208) | 11.03, 11.23 (128) | 3.69, 3.69 | 3.44, 3.42 |
| S4, 3 interceptors of three classes | — | 3.26, 3.30 (0) | — | 3.42, 3.42 |
| S5, 0 / 1 interceptors | 4.29 / 4.56 | 4.49 / 4.65 | 4.31 / 4.34 | 4.26 / 4.49 |
| S5, 3 interceptors of one class | 21.79, 21.72 (208) | 11.82, 11.81 (128) | 5.50, 5.51 | 4.84, 4.88 |
| S5, 3 interceptors of three classes | — | 5.19, 5.20 (0) | — | 4.87, 4.84 |

The "three classes" variants are new in 6b; the trait proxy is over `Exotic`, whose 56 bytes are 3.4. Zero and one
interceptor are equal on both sides within 0.25 ns; three interceptors are 9.6 to 10.3 ns faster on C2 and 0.3 to 0.8
ns on the Graal JIT (3.1).

**Native image [V]** (`call-overhead-final.txt`; `p5.checks.CallOverhead`, the loop harness of 11.8, ns per call,
median of five rounds). With 11.8's harness, whose only interceptor class is `Pass`, A / B: trait proxy, fixed target,
1 interceptor 11.69 / 8.52, 3 interceptors 14.08 / 12.65; contextual target 10.63 / 8.65 and 13.99 / 13.04; S4 with 1 and
3 interceptors 9.02 / 5.80 and 11.60 / 11.09; S5 12.05 / 8.65 and 14.20 / 12.98; 0 interceptors 7.64 / 7.23 (trait),
5.10 / 4.70 (S4), 9.69 / 7.95 (S5). With 6b's harness, four interceptor classes in the program, two runs per side
(A1, A2 / B1, B2): trait proxy with 3 interceptors 16.32, 16.12 / 17.25, 16.18 (fixed) and 16.07, 16.15 / 15.81, 15.83
(contextual); three classes 15.43, 15.36 / 15.85, 15.89 and 15.41, 15.57 / 15.47, 15.54; S4 14.33, 14.55 / 13.37,
13.28; S5 16.15, 16.39 / 15.68, 15.84. These values replace 11.8's (decision (4) of 11.7; 3.2).

**First use per shape**: section 3.3.

### 2.7 Proxy shapes

**Native executable size [V]** (`proxy-sizes.txt`; `Phase5Size` with 1, 10 and 100 shapes, against the same calls
through descriptors, `--exact-reachability-metadata`; bytes attributable to the proxy per shape between 1 and 100
shapes, and the difference at one shape):

| Program | A | B | B, handle never inlined (probe) | A, handle never inlined (probe) |
|---|---|---|---|---|
| Trait shapes, per shape | 14,067 | 9,019 | 4,137 | 4,965 |
| Open classes with trait proxy and S5 (`@proxied(intercepted = false)`), per class | 30,492 | 21,680 | 13,571 | 13,488 |
| Open classes with S4 only (`@proxied(delegating = false)`), per class | 8,027 | 6,827 | 4,137 | 4,096 |
| Open classes with all three forms, per class | 17,046 | 39,388 | 17,211 | 17,542 |
| Fixed part: trait; three forms; delegating; S4 only | 184,320; 200,704; 204,800; 69,632 | 159,744; 225,280; 176,128; 49,152 | 172,032; 192,512; 176,128; 49,152 | 98,304; 176,128; 180,224; 61,440 |

Images are multiples of 4,096 bytes, so a per-shape figure is accurate to about ±41 bytes. Section 3.5 explains the
columns. **Class files**: unchanged, since 6b changed no generated code (11.8 and the 6a-P report give them).

### 2.8 Build overhead

**[V]** (`m1-A1.txt` to `m1-B2.txt`; `measure-phase1.ps1` with a fresh sbt server and a private, empty action cache per
run, five runs per number, synthetic module; A1 B1 A2 B2):

| Measure | A1 | B1 | A2 | B2 |
|---|---|---|---|---|
| Clean build: plain compilation | 17.30 s | 15.26 s | 14.69 s | 15.09 s |
| … generator's own time | 3.35 s | 3.59 s | 3.34 s | 3.53 s |
| … generator's sbt task (with the first read of 7.3 on B) | 3.49 s | 4.23 s | 3.50 s | 4.17 s |
| … second pass | 21.13 s | 21.55 s | 21.39 s | 21.98 s |
| … (generator + second pass) / plain, median per run (range) | 1.45 (1.37 to 1.62) | 1.65 (1.52 to 2.01) | 1.62 (1.54 to 1.74) | 1.75 (1.50 to 1.81) |
| … sbt total | 56.3 s | 45.8 s | 52.9 s | 46.1 s |
| Edit of one class: generator + second pass | 2.63 s | 2.74 s | 2.64 s | 2.65 s |
| … sbt total | 8.17 s | 8.29 s | 8.18 s | 8.29 s |

The generator's own time is 0.2 s longer on B in clean builds and equal in edits; nothing of 6b's generator code runs
under scope `All` (RR-5's roots are `Annotated` only), so the difference is not explained (open point 2 of section 14).
The first read of Q-39 (7.3) adds 0.48 to 0.51 s to the generator's task and removes 7.4 to 10.3 s of `managedSources`.

### 2.9 Native executable size

**[V]** (`synthetic-native.txt`, `realistic-native.txt`, `m1-*.txt`; the three executables of 14.4; A and B three builds each in the first series, B′ once more in the second (the sections B4 of both files)):

| Module | Executable with metadata, A | … B | Metadata alone per member, A | … B |
|---|---|---|---|---|
| Synthetic (1,112 classes, 12,140 members) | 28,315,648; 28,327,936; 28,311,552 | 28,315,648; 28,327,936; 28,323,840; B′ 28,327,936 | 401.8; 402.5; 401.5 | 401.5; 402.8; 402.1; B′ 401.8 |
| Realistic (1,088 classes, 17,659 members), three builds | 44,167,168 (median) | 44,183,552 (median); B′ 44,183,552 | 425.1; 387.3; 427.2 (median 425.1) | 417.7; 421.6; 427.9 (median 421.6); B′ 398.5 |

By decision 7 of phase 5 a change is judged by the executables with metadata: equal on the synthetic module, +16 KB on
the realistic one, 0.9 bytes per member, within the 21 KB that builds of one commit differ by (E-42). **Scope `All`
against `Annotated`** (Q-2, `q2-scope.txt`, `realistic-native.txt`): the realistic module under `Annotated` describes 542
classes instead of 1,088, and its metadata grows the executable by 18.0 MB instead of 28.3 MB (7.1).

### 2.10 Memory

**[V]** (`m1-A1.txt`, `m1-B1.txt`): with every descriptor of the synthetic module materialised and one member of each
class executed, the registry retains 13,087 KiB of heap and 20,221 to 20,227 KiB of metaspace on HotSpot on both
sides, 11.77 KiB of heap and 18.18 to 18.19 KiB of metaspace per class; the bootstrap alone 1,119 to 1,122 KiB of heap.
The native executable's peak working set is 14.24 MiB (A) and 14.18 MiB (B) with metadata, 11.39 to 11.41 MiB without.

### 2.11 The type-document decode on the first `typeInfo`

**[V]** (`typedoc.txt`; `scripts/TypeDocumentProbe.java` in ten cold JVMs per module on B′, in the two quiet
windows of 2.1, processor affinity `0xFFFF`). Phase 4 left open what the first conformance question of a module costs
(its report, 11.3 point 4): the registry decodes a module's type document (10.1) as a whole when it first needs a type
that no descriptor gives. The probe bootstraps the registry through the API, asks for the type information of a symbol
that only the type document records (`java/io/Serializable#`), asks again, and then decodes each module's document
twice more through `SpecCodec.decodeTypes`:

| | Synthetic module | Realistic module |
|---|---|---|
| Type document (signature skeletons on, 6a-T) | 12,500 characters, 50 entries | 26,345 characters, 236 entries |
| Registry bootstrap through the API | 104 to 115 ms | 108 to 114 ms |
| First `typeInfo` of a symbol without descriptor, which decodes the document | 11.0 to 11.9 ms | 11.3 to 14.5 ms |
| Second `typeInfo` | 2 to 6 µs | 1 to 2 µs |
| The document decoded again, then once more | 1.4 to 1.8 ms; 0.8 to 1.1 ms | 1.7 to 2.1 ms; 0.9 to 1.3 ms |

The first question costs 11 to 14.5 ms in a cold JVM, of which the decode of the document is about 2 ms, as its repeats
show; the rest is the first use of the decoder and the type algebra (class loading, the interpreter), which hardly
changes with a document twice as large. It is paid once per JVM, on the first question that needs a type without a
descriptor, not at bootstrap, and 14.4 sets no budget for it. The largest type documents of this repository are those of the extension corpus, up to 156,411 bytes and 1,115 declarations for scala3-compiler (6a-T, `docs/phase6/types.md` **[D]**), six times the realistic module's; at the rate of the repeats above their decode would take about 5 to 12 ms, once per JVM **[A]** (linear in the size; the corpus modules are generated and compiled, not run). **Decision [D]: no change for 1.0**
(B18). Rejected: decoding a document per symbol on demand, which needs an index of the document's entries, a format
addition, to save about 2 ms once per JVM; it stays possible after 1.0 without an ABI change.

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

| Replica, C2, ns (bytes) per call | Form A (before) | Form B | Form C | Form D (built) |
|---|---|---|---|---|
| Two interceptors of different classes | 9.99 (120) | 6.75 (72) | 7.24 (80) | 1.11 (0) |
| Three of different classes | 12.13 (152) | 9.08 (104) | 8.98 (104) | 1.31 (0) |
| Three of one class | 12.15 (152) | 9.03 (104) | 8.90 (104) | 9.39 (112) |

On the Graal JIT every form allocates nothing and form D is the fastest (1.11 ns for three interceptors). In the
runtime (2.6, final series): a trait proxy with three interceptors of one class 22.1 → 12.5 ns and 200 → 120 bytes on
C2, of three classes 7.7 ns and 56 bytes (`Exotic`'s own, 3.4); S4 and S5 with three classes 3.3 and 5.2 ns and nothing
allocated. The API is unchanged: `InvocationContext` is the same trait, `proceed` works from any thread and any number
of times, the attributes are shared by every context of a call (A-15); the phase-5 checks and the runtime's proxy tests
pass unchanged **[V]**.

### 3.2 Three interceptors in a native image (decision (4) of 11.7)

**Profiled [V]** (`call-overhead-closed-worlds.txt`, `native-inlining-traces.txt`, `call-overhead-final.txt`). A native
image is a closed world: what the static analysis sees decides which calls are direct and which are inlined, so the
harness itself changes the result. The loop harness of 11.8 (`p5.checks.CallOverhead`) has one interceptor class,
`Pass`, and three interceptors are three instances of it; 6b's harness adds the classes `PassA` to `PassC` and the
variants "3 distinct". Each was run on both sides (2.6).

| Trait proxy over `Exotic`, fixed target, three interceptors, ns per call | `master` (A) | 6b (B) |
|---|---|---|
| Native image, one interceptor class in the program (11.8's harness) | 14.08 | 12.65 |
| Native image, four interceptor classes in the program | 16.32, 16.12 (3 distinct: 15.43, 15.36) | 17.25, 16.18 (15.85, 15.89) |
| Graal JIT, four interceptor classes | 12.52, 12.35 | 5.68, 5.84 |
| C2, four interceptor classes | 22.33, 23.13 | 11.87, 12.12 (3 distinct: 8.89, 8.81) |

**What the native image does.** The builder's inlining trace (`-H:+TraceInlining`, one compiler thread, made in the
trial before the 6a-P merge on the program with one interceptor class) shows the mechanism. With `master`'s single
context class, `Pass.aroundInvoke`, `Invocation.proceed` and one level of the recursive `Invocation.next` are inlined into
one another, so two of the three positions are compiled into one method and the inner position's context is
scalar-replaced. With form D each position's `proceed` inlines the interceptor but calls the next position's `proceed`
out of line ("the reason for not inlining is unspecified"; the analysis knows the receiver, so the call is direct). In
the trial, without the cold split of 3.5, form D was about 1 ns slower there; in the final code, with the handle's cold
paths out of line, it is 1.0 to 1.4 ns faster (12.65 and 13.04 against 14.08 and 13.99 ns, fixed and contextual
target) and one interceptor 2.0 to 3.4 ns faster (8.52 against 11.69); the final code was not traced again. With four
interceptor classes in the program `aroundInvoke` is a virtual call in both forms, and both sides are equal within the
spread of two runs.

**Decision [D]: no further change; 11.8 takes the new values of 2.6** (decision (4) of 11.7). Form D is as fast as
before or faster in a native image, and two to three times faster on both JITs. Phase 5's 12.35 ns were measured with
JDK proxies in the one-class program; 6b's 12.65 ns are the generated proxies' value there **[V]**. Rejected: a context
form for the native image alone, which a shared runtime can only select at run time, so that both forms are in every
image and the analysis sees both.

### 3.3 The first use of a shape on HotSpot

**Profiled [V]** (`first-use-split.txt`). `FirstCallMain` of the size harness (100 shapes, medians over shapes 2 to
100 per process) times the first call in three parts on B, the trait's metadata class loaded by name first (JVM only),
then the trait descriptor's methods, then the call through the proxy, and runs the program also with JDK 25's AOT cache
(13.6): five cold JVMs on the Graal JIT, three on C2, a training run, three runs that read the cache.

| First use of a shape, µs | Graal JIT (five JVMs) | C2 (three) | C2 with the AOT cache (three) | Native image |
|---|---|---|---|---|
| First proxy | 99.6 to 104.9 | 96.0 to 98.5 | 7.4 to 7.7 | 2.3 |
| First call | 242 to 258 | 236 to 250 | 86 to 90 | 8.4 |
| … the trait's metadata class loaded | 66 to 72 | 64 to 67 | 3.5 to 3.8 | — |
| … its specification decoded, its member descriptors built | 148 to 158 | 138 to 146 | 64 to 67 | 6.0 |
| … the first call through the proxy (member resolved, chain built, call) | 24.4 to 25.7 | 24.2 to 24.6 | 15.1 to 15.7 | 2.5 |
| All 100 shapes, proxy and first call, ms | 43.4 to 47.9 | — | 15.8 to 17.6 | 1.2 |
| Registry, factory and descriptors at start, ms | 117 to 124 | 119 to 121 | 31 to 38 | 1.6 |

`master` (A, five JVMs, Graal JIT): first proxy 99.8 to 102.8 µs, first call 230 to 254 µs, the same within the
spread. The first call pays for the first use of the trait's descriptor (9.3): one generated class loaded, verified and
initialised, its specification decoded and its descriptors built by a decoder that is still being compiled; the call
through the proxy itself is 24 µs. A proxy's first call needs the member's descriptor whatever the program does, since
the interceptor selection receives it (`interceptorsOf(member)`). Phase 5's first call took 44 to 54 µs because its
proxy creation had decoded the trait already (805 to 969 µs per first proxy); first proxy and first call together fell
from 850 to 1,020 µs to about 350 µs. **Decision [D]: no change**: the cost is the descriptor's own first use, which an
application that uses the descriptor pays anyway, and the AOT cache of 13.6 takes 64 % of it off. Rejected: decoding a
trait's specification when its proxy class is created, which moves the cost to the first proxy and makes every proxy
creation decode, used or not.

### 3.4 The 56 bytes per call of a trait proxy over `Exotic` on C2

A trait proxy over `Exotic` allocates 56 bytes per call on C2 with zero or one interceptor, or three of different
classes, and 0 bytes on the Graal JIT. The 56 bytes are the generated override's argument array (24 bytes for one
element) and two boxes of 16 bytes, the argument's and the result's (`++(x: Int): Int`). They escape because C2 does not
inline the generated dispatcher: `Exotic$$Reflection.invoke` is 457 bytes of bytecode, a `tableswitch` over the trait's
20 members (`exotic-dispatcher.txt`), and C2 inlines a hot method only up to `FreqInlineSize` (325 bytes on x86-64); a
context handed to it, or an array, escapes. A trait with fewer members has a dispatcher under the limit, and S4 and S5
over the five-member class allocate nothing (2.6). **Decision [D]: accepted**, the allocation is what criterion (3) of
11.7 allows, "nothing beyond the generated override's argument array and boxes". Rejected: splitting large dispatchers
into methods of a few cases each, which would add a method per group to every large class's class file against the
class-file budget's margin of 90 bytes, for an allocation the criterion accepts.

### 3.5 The native size of a proxy (open issue 8 of the 6a-P report)

**Cause [V]** (`native-inlining-traces.txt`). The native image's compiler inlines the handle's `invoke` into every
generated override (`RuntimeHandle.invoke`: "worth inlining according to the cost-benefit analysis") whenever the
override's handle field only ever holds one handle class, which the closed-world analysis sees per field. With it, it
inlined everything `invoke` reaches that is not a call of its own: the member's first resolution (`MemberTable.member`
with the `VarHandle` compare-and-set, the registry lookup and the error messages' string building) and the message
building of `ProxyMember.checkTarget`. Every override of every proxy class carried that code, used once per member or
never. Whether the compiler inlines depends on the whole program, which is why 6a-P saw the per-class size move by a
factor of three with identical generated code **[D]** (`docs/phase6/proxies-index.md`, section 4).

**Built: the cold paths out of line** (`ProxyRuntime.scala`): the first resolution of a member (`resolve`), the first
evaluation of a chain (`evaluate`), the call with interceptors (`around`), the target-less call (`withoutTarget`) and the
failure of `checkTarget` (`wrongTarget`) are private methods of their own; what stays inline is a field read, a null
check, the target's class check and the call. Behaviour, messages, API, SPI, ABI and generated code are unchanged.

**Final sizes [V]** (2.7, `proxy-sizes.txt`; bytes per shape or class attributable to the proxy):

| Program | `master` (A) | 6b (B) | B, handle never inlined | A, handle never inlined |
|---|---|---|---|---|
| Trait shapes | 14,067 | 9,019 | 4,137 | 4,965 |
| Trait proxy and S5 per class | 30,492 | 21,680 | 13,571 | 13,488 |
| S4 per class | 8,027 | 6,827 | 4,137 | 4,096 |
| All three forms per class | 17,046 | 39,388 | 17,211 | 17,542 |

Where the compiler inlines the handle, the split takes 15 to 36 % off (trait shapes, the delegating forms, S4). In the
program with all three forms per class, `master`'s compiler does not inline the handle at all (with the handle never inlined its size is the same, 17,542 bytes per class, and so is its code area, 8.35 against 8.33 MiB; B never inlined: 8.35 MiB), while
B's, whose `invoke` is now small, does, as `master` before 6a-P did (11.8: 41,663 bytes per class in milestone 6;
46,214 in the trial on `a5ecf08`, `cold-split-trial.txt`); B's 39,388 bytes are that inlined size made smaller. Which
of the two a program gets is the compiler's cost-benefit decision over the whole program; only never inlining the
handle gives "one call per override, a stable size" as 6a-P proposed it. The code area of the three-form program with
100 classes is 8.33 MiB on A and 10.09 MiB on B, with the same 14,674 to 14,677 compilation units.

Call overhead with the split, ns per call: lower or equal in the native image (2.6, 3.2), equal on the JITs.

**Probe: the handle's `invoke` never inlined.** `-H:NeverInline=…RuntimeHandle.invoke,…InterceptedHandle.invoke`
(through `SCALA_EE_NATIVE_PROBE_OPTIONS`, section 8) gives 4.1 KB per trait shape and 17.2 KB per class with all three
forms, for 0.2 to 0.6 ns more per call of a trait proxy and 1.0 to 1.8 ns more for S4, 1.2 ns less for S5
(`never-inline-probe.txt`, trial). **Decision [D]: the split kept, the option not shipped.** The option is experimental
in GraalVM 25.3 (the builder lists it under "experimental option(s) unlocked" and needs
`-H:+UnlockExperimentalVMOptions`), and the runtime would have to carry it in a
`META-INF/native-image/…/native-image.properties`, which no framework JAR has by design (13.2; phase-5 check 9 verifies
that the class path holds no such file). An application that prefers size may add the option line to its own build; the
guides of 6c can name it with the numbers above and the restriction "experimental, GraalVM-version dependent" (section
9). Rejected: shipping the option; and leaving the cold paths inline, which makes every inlined override larger, by 1.2 to
8.8 KB per shape or class in the programs measured, and the inlining decision no less dependent on the program. A generated-code
change cannot hide the handle's class from the analysis: every proxy class declares its own field `$h`, already typed by
the SPI interface `ProxyHandle` (`Emitter.scala`), and the analysis follows the objects stored in each field.

## 4. The alternatives of 10.8, and the experimental features of 16.5

Each alternative was measured by what it would call, without building it (`perf.jmh.AlternativesBenchmark`, and
`classUnchecked` in `perf.jmh.MegamorphicBenchmark`): its gain over the descriptor is the most it can bring **[V]**
(`jmh-perf-*.txt`, `jmh-perf-final-*.txt` for B′). An unchecked call is the generated dispatcher called with the member's index and a
fresh argument array, once directly and once through a small handle object (`UncheckedHandle`), as an unchecked entry
point of a descriptor would be compiled; the two agree within 0.15 ns. Figures are ns per call and bytes per call,
C2 / Graal JIT.

### 4.1 What a descriptor call costs, and the change built

Two things separated `Method.invoke` from the bare dispatcher call: its checks (the target's class, the arity, each
argument's class or null), and the argument array. The checks read the array in a loop at a variable index, and escape
analysis replaces no array that is read at a variable index, so the caller's fresh array was allocated on every call
even where the JIT inlined the descriptor; on C2, whose inlining stops at the descriptor's `invoke` ("already compiled
into a big method", `-XX:+PrintInlining`), also the varargs `ArraySeq` around it. Raising C2's `InlineSmallCode` to
20,000 removed the `ArraySeq` (48 → 32 bytes) but not the array **[V]**.

**Built: `ArgumentChecks.firstFailure` checks up to four arguments without a loop** (`Descriptors.scala`), every index a
constant, the loop kept for five and more; same checks, same order, same results; `Constructor.newInstance` and
`Method.invoke` share it. No API, SPI, ABI or generated-code change. The first form (`db0f391`) put every count into
one method of 647 bytes of bytecode, over C2's limit for inlining a hot method (`FreqInlineSize`, 325 bytes), so C2
called it out of line and the caller's array escaped even with no argument: `invoke0_descriptor` 2.72 ns and 16 bytes
on C2 against 1.57 ns and nothing on `master` (`m1-B1.txt`, `m1-B2.txt`). Since `d79ff2a` each count has a method of
its own, 48 to 204 bytes (`javap`), and `firstFailure` itself is 72 bytes. Phase-1 benchmark of `measure-phase1.ps1`
(`m1-*.txt`; A = `master`, B = the first form, B′ = the split; two runs each):

| ns (bytes) per call | A, C2 | B, C2 | B′, C2 | A, Graal JIT | B, Graal JIT | B′, Graal JIT |
|---|---|---|---|---|---|---|
| `invoke`, 0 arguments | 1.57, 1.56 (0) | 2.72, 2.73 (16) | 1.58, 1.57 (0) | 1.11, 1.12 (0) | 1.11, 1.11 (0) | 1.11, 1.11 (0) |
| `invoke`, 1 argument | 4.09, 4.08 (24) | 3.57, 3.59 (24) | 2.72, 2.67 (0) | 2.67, 2.67 (24) | 2.06, 2.02 (0) | 2.09, 2.09 (0) |
| `invoke`, 4 arguments | 8.28, 8.30 (48) | 5.64, 5.63 (32) | 6.93, 7.00 (48) | 5.59, 5.56 (32) | 4.35, 4.41 (0) | 4.55, 4.36 (0) |
| `newInstance`, 2 arguments | 5.31, 5.31 (48) | 5.15, 5.16 (48) | 3.13, 3.18 (24) | 4.42, 4.34 (48) | 2.67, 2.68 (24) | 2.71, 2.88 (24) |
| hydrate `Order` from a row (4 calls) | 7.89, 7.87 (72) | 7.47, 7.41 (72) | 5.10, 5.18 (40) | 6.64, 6.61 (72) | 4.64, 4.67 (40) | 4.69, 4.63 (40) |

The split restores `invoke` without arguments on C2 (1.57 and 1.58 ns, nothing allocated, as on `master`), and C2 now scalar-replaces the caller's array for one argument and the arguments of `newInstance`: B′ is equal to `master` for `invoke` without arguments and faster in every other row, on C2 by 1.3 ns (`invoke` with four arguments) to 2.7 ns (hydrate), on the Graal JIT by 0.6 to 2.0 ns, and allocates less or the same. With four arguments C2 allocates the array and its varargs wrapper again (48 bytes, as `master`): 1.3 ns faster than `master` and 1.3 ns slower than the first form, which removed the wrapper; C2's inlining trace shows why (`c2-invoke4.txt`, `-XX:+PrintInlining`): compiled on its own, `MethodImpl.invoke` now takes in `first4` (204 bytes, "inline (hot)"), its machine code grows over C2's `InlineSmallCode`, and a caller then calls it out of line ("already compiled into a big method"), so array and wrapper escape. With `-XX:InlineSmallCode=20000` the call allocates nothing. It is the limit that kept `master` at 48 bytes too, an option of the application's JVM, and it concerns only the four-argument case, while zero and one argument, `newInstance` and the hydrate loop gain; the split is kept (B7). The `master` runs of the second series (`m1-A3.txt`, `m1-A4.txt`) agree with the first series' within 0.13 ns. What remains between the descriptor and the unchecked call is the checks themselves, 0.5 to 0.7 ns for `get` and, on the Graal JIT, 1.4 ns for `invoke` with one argument and 2.7 ns with four; on C2 0.2 ns with one argument, where the unchecked call allocates its array (24 bytes) and the descriptor does not, and 3.4 ns with four, where the descriptor also allocates the wrapper (`AlternativesBenchmark` on B′).

### 4.2 The four alternatives

**1. Primitive-specialised entry points (`getInt`, `setLong`, …).** Not built. A `Long` outside the box cache read
through `get` costs 1.11 to 1.13 ns and allocates nothing on both JITs, against 0.33 to 0.41 ns for the direct read: the
JIT inlines `get` and the dispatcher and removes the box the caller unboxes (`getLongBoxed_descriptor`, 0 bytes). A
primitive property costs what a reference property costs (`getInt_descriptor` 1.30 / 1.05 ns, `getRef_descriptor` 1.16
/ 1.02 ns in `BaselineBenchmark`); the difference to the direct read is the descriptor's checks and the dispatcher's
`tableswitch`, which a `getLong` would keep. A specialised entry point can remove only the box, and there is none to
remove; it would cost a second dispatcher per kind in the class file of every class with primitive properties, against
the class-file budget's margin of 90 bytes (14.4). Rejected: specialised entry points in the SPI and the generated code.

**2. Call-site handles derived by macro (7.6).** Not built for 1.0. Their speed is bounded by the direct call and a
constant `MethodHandle` or `VarHandle`, which are equal (2.3: `get` 0.31 against 1.02 to 1.16 ns through the
descriptor, `invoke` with four arguments 0.38 to 0.39 against 4.5 to 6.9 ns). The gain is real for `invoke`, but a
call-site handle needs the static type at the call site, where the caller can call the member itself; a framework that
receives a handle from user code calls `get` or `invoke` on it and gains under 1 ns per `get`. What the macro would add
is a typed, compile-time-checked reference to a member (`Reflection.property[User](_.name)`), an API question, not a
performance one. It needs no ABI or SPI change (the macro returns the registry's descriptor and expands the direct
access at the call site), so it can follow after 1.0 without breaking anything. Rejected: building it in 6b.

**3. Function views (`property.getter: T => V`).** Not built. `property.get` eta-expands to a function of type
`T => V` (`p.get`), and that of a typed view (`typed[W]`, 7.6) to `T => W`; a view allocated on demand is that function,
and calling it costs what `get` costs plus the function's own call (`getter_function` 1.43 / 1.30 ns against
`getRef_descriptor` 1.17 / 1.03 ns). An API method would add a name for what the language already gives. Rejected: a
`getter` member on `Property`.

**4. `invokeUnchecked`.** Not built for 1.0. After 4.1 it would save 0.5 to 0.7 ns per `get` and 0.2 to 3.4 ns per `invoke` with one to four arguments (4.1). The saving is the validation itself,
and what it validates is what a caller that "validated once" cannot have validated: the target of each call. Without it
a wrong target or argument is a `ClassCastException` from generated code on the JVM and in a native image, a missing
primitive argument silently becomes 0 on every platform (`null.asInstanceOf[Int]`), and on Scala.js in `fullLinkJS` a
wrong argument is not detected at all (13.7). The framework's own hot path already skips the descriptor: a proxy's
terminal call goes straight to the dispatcher (`ProxyMember.call`). An unchecked entry point needs no ABI or SPI change
(it calls the existing dispatcher), so it can be added after 1.0 if a measured caller needs it. Rejected: building it
in 6b.

### 4.3 Recommendation to 6c for 16.5

| Experimental feature (16.5) | Recommendation |
|---|---|
| Registry initialisation at image build time | Keep it in 16.5 as an experimental opt-in: the options of `Ap0.BuildTimeInit`, verified in CI (section 5). It stays experimental because it initialises the Scala library at build time and depends on GraalVM's class-initialisation rules; the guides of 6c document the option line and its restriction (no `scala.util.Random`, thread or open resource reachable from an object initialised at build time) |
| Call-site typed handles derived by macro | Not in 1.0; take it out of 16.5 and out of "planned for phase 6" in 7.6, and list it as a candidate after 1.0 (additive, no ABI change); measured bound in 4.2 |
| `invokeUnchecked` | Not in 1.0; take it out of 16.5 and list it as a candidate after 1.0 (additive, no ABI change); measured gain in 4.2 |
| One registry per class loader on the JVM; opt-in accessors for qualified-private members | No measurement of 6b concerns them; no recommendation |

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

Proposed correction to 13.2 in section 12.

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

The final series measured the same on B: 542 classes, growth 18,034,688 bytes (`realistic-native.txt`).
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

### 7.2 CDI RR-5: a root-driven scope that follows CDI's discovery

**Built [V]** (`bbfb0e6`, merged as `aa712f4`). Under `reflectionScope := Annotated` the extractor (`Selection`,
`Extractor.select`) now also takes as roots:

1. classes that carry an annotation whose class reaches `@reflect` through a chain of meta-annotations (a user
   stereotype that carries a scope that carries `@reflect`): breadth first, each annotation class visited once, at most
   16 links, written or inherited (8.7) as before;
2. classes that inherit `@reflect` from a base class or trait of any module (a framework's `@reflect trait Extension`
   makes every application `Extension` a root);
3. annotation classes that carry a meta-annotation (CDI's `@Qualifier`, `@InterceptorBinding`, `@Stereotype`, a scope),
   whose members CDI compares structurally; the compiler's own annotations and the directives `@notInherited` and
   `@arrays` do not count (`Selection.ignoredMetaAnnotation`);
4. the admitted classes and traits that make up the proxy shapes a selected class requests (`@proxied`,
   `@proxiedResult`, `@proxiedParameter`, as `proxies` computes them), with their signature closure, so that
   `registry.proxies` finds them described.

Event classes are reached, as before, through the signatures of the roots' observer methods. Scope `All` is unchanged
(its golden files byte-identical). The scripted test `scope-annotated` covers rules 1 to 4 and the negative cases (an
annotation class without meta-annotations, one with only the compiler's own, a class whose annotation's chain ends
without `@reflect`, and one whose chain is a cycle), and checks the registered proxy shapes; a unit test covers the exclusion list. That is RR-5 as the
CDI draft states it (its section 14, E-C1): the stereotyped `OrderService`, the bean types, and the qualifier `Premium`
of its `scoped` run are the cases of rules 1, 4 and 3. What CDI marks with `@reflect` (its scopes, `Extension`) is
CDI's part.

### 7.3 Q-39: a parallel first read of the generated sources

**Built and always on [V]** (`49a708f`). After the generator has written the module's sources and resources, the sbt
plugin reads every file modified since the generator started in parallel and discards the bytes
(`FirstRead.warm`); `managedSources`, which stamps every generated file by content one after the other, then reads
files that the scanner has already seen. An edit that rewrites one file reads one file. On a machine without on-access
scanning the read hits the page cache and costs next to nothing, so it needs no setting. Measured on the synthetic module
(2.8, `m1-*.txt`): on `master` `managedSources` took 7.4 to 10.3 s of every clean build, on B it is no longer among the
tasks over 50 ms, and the first read takes 0.48 to 0.51 s inside the generator's task; the sbt total of a clean build
fell from 52.9 and 56.3 s to 45.8 and 46.1 s (medians of two runs of five).

**Decision [D]: always on**, decided as recommended. Rejected: a setting to switch it off, which would only add an
option for a read that costs milliseconds where the scan is absent; and leaving it out, which leaves 7 to 10 s of a
clean build of 1,112 classes on this machine, and about 4 s of one of 1,000 classes where the question measured it.

## 8. Measuring tools

Everything below is a fixture, a benchmark, a script or a build option of this repository's own measurements: no
project is aggregated by `root`, nothing is published, and no build of the repository, CI included, sets the
environment variables.

| Tool | What it measures | Run |
|---|---|---|
| `ap0Perf`, `ap0PerfJmh` (`ap0/perf`) | JMH: the JDK baselines of 14.4 against the descriptors (`BaselineBenchmark`: construct, get and set of reference and primitive properties, invoke with 0, 1 and 4 arguments; direct, descriptor, `java.lang.reflect`, `MethodHandle` and `VarHandle`, the JDK objects as `static final` constants in `Handles.java`), megamorphic call sites (`MegamorphicBenchmark`, 1, 2, 8 and 64 receiver classes of `perf.mega.Shape` through one call site), the registry's lookups (`LookupBenchmark`, against `HashMap.get`), the error path (`ErrorPathBenchmark`: wrong argument, `null` for a primitive, wrong target, wrong arity, against `Method.invoke`) and the alternatives of 10.8 (`AlternativesBenchmark`) | `ap0PerfJmh/Jmh/run -prof gc`; C2 with `-jvmArgsAppend -XX:-UseJVMCICompiler` |
| `ap0Startup100`, `ap0Startup1000`, `ap0Startup10000` (`project/Startup.scala`, `ap0/startup/main`) | 14.4 "Application start-up" and "Registry bootstrap": time to first descriptor and registry bootstrap with 100, 1,000 and 10,000 classes, against the empty program; JVM cold, JVM with JDK 25's AOT cache, native image; with `SCALA_EE_STARTUP_BUILD_TIME_INIT` a fourth image initialised at build time | `ap0Startup10000/startupMeasure` |
| `ap0RealisticAnnotated` (`GenerateRealistic --annotated`) | Q-2: the realistic module under scope `Annotated` | `ap0RealisticAnnotated/measureNative` |
| `p5.jmh.ContextFormBenchmark` | The invocation-context forms A to D as a replica outside the runtime (3.1) | `ap0Phase5Jmh/Jmh/run ContextFormBenchmark` |
| `p5.checks.CallOverhead`, variants "3 distinct"; `ProxyCallBenchmark` and `ClassProxyCallBenchmark` likewise | The loop harness of 11.8 and the proxy JMH with three interceptors of different classes (2.6, 3.2) | `ap0Phase5Checks/callOverhead` |
| `Phase5Size` `FirstCallMain` | The first call of a shape split into class loading, decoding and the call; the same runs with the AOT cache (3.3) | `ap0Phase5Size100/sizeMeasure` |
| `scripts/TypeDocumentProbe.java` | The first `typeInfo` of a symbol that only a type document records, and the decode of each module's type document (2.11) | `java -cp <run-time class path> scripts/TypeDocumentProbe.java` |
| `scripts/measure-abab.ps1` | The ABAB driver of section 2: steps in a given order with the processor affinity `0xFFFF`, a wait for a quiet machine before each, own and foreign CPU time per step through a Windows job object | `pwsh -File scripts/measure-abab.ps1 -Steps <steps.json> -Out <dir>` |
| `SCALA_EE_NATIVE_PROBE_OPTIONS` (`Ap0.buildNative`) | Extra `native-image` options for an analysis build, for example `-H:+TraceInlining --parallelism=1` (3.2) or `-H:NeverInline=…` (3.5) | environment |
| `SCALA_EE_MEASURE_BUILD_TIME_INIT` (`Ap0.measureNative`) | A fourth image of a measured program, initialised at build time (5) | environment |

The interleaved bootstrap runs of 2.1 used a small script outside the repository, which reruns the argument files that
`measureNative` leaves (`<label>-jvm-with-1.args`); its source is in `boot-quiet.txt`. `scripts/verify-static.ps1`
restores the caller's `SCALA_EE_SCALA_VERSION`, `SBT_OPTS`, `LLVM_BIN` and `SBT_LOCAL_CACHE` when it ends, also on a
terminating error (6a-P fixed the first two the same day; the merge keeps its form with all four).

## 9. Handed over to 6c

| Item | For 6c |
|---|---|
| 16.5 | Promote or remove each experimental feature as in 4.3: registry initialisation at build time stays experimental (opt-in, option line of 5); call-site handles by macro and `invokeUnchecked` leave 16.5 as candidates after 1.0 |
| Native guide | The build-time-initialisation option line and its restriction (5); JDK 25's AOT cache for the JVM, which takes about half off a cold start with metadata and 64 % off the first use of a proxy shape (2.1, 3.3); `-H:NeverInline=com.anjunar.scalaee.reflection.runtime.proxy.RuntimeHandle.invoke,com.anjunar.scalaee.reflection.runtime.proxy.InterceptedHandle.invoke` with `-H:+UnlockExperimentalVMOptions` as an application's own size option for programs with many proxies, marked experimental and GraalVM-version dependent, with the sizes of 3.5 |
| Framework-author guide | Scope `Annotated` with the roots of RR-5 (7.2) as the size option for a framework that knows its roots; `All` stays the default (7.1); `subtypesOf` with type arguments is computed on every call (2.2), so a framework keeps its result |
| 11.8 | The values of 2.6 and 2.7 replace 11.8's tables (decision (4) of 11.7) |
| 14.4 | The values of section 11 as the 6b column of the budget table; the megamorphic budget of 2.4 |

## 10. Verification

Every check ran one after the other in this worktree at `f7e80ad`, the code of this report (the report's own commit
changes only `docs/` and adds `scripts/measure-abab.ps1`, which no build runs), each build in a fresh sbt server,
`verify-static` with a private, empty action cache (`-FreshCache`), `publishLocal` only into a scratch Ivy home
**[V]** (the driver's log: `final-checks-driver.txt`):

| Check | Result | Evidence |
|---|---|---|
| `scripts/verify-static.ps1 -FreshCache`, Scala 3.9.0: unit tests, golden test, forbidden-API scans, `collectionUsageCheck`, size limits, agent trace, conformance on the JVM and in a native image, registry dumps, synthetic calls, no-module checks, extension corpus, effective annotations, the checks of phases 1, 4 and 5, concurrency, allocation, isolation, duplicates, link check, `oracleCheck`, the phase-5 suite on Node.js and in the Scala Native link (`phase5Platforms`), the Scala Native conformance (`scalaNativeConformance`) | 25 steps, failed none; conformance 10 passed on the JVM and in the image, result lines identical; phase 5 30 passed on the JVM and in the image, 28 passed and 2 skipped (12, 26) on Node.js and Scala Native; `collectionUsageCheck` 0 uses not pinned | `final-verify-static.txt` |
| The same with Scala 3.10.1 (the current Next release), golden test against the oracles of 3.9.0 | 25 steps, failed none | `final-verify-static-3.10.1.txt` |
| Forbidden-API scan of both | 0 violations, 14 exempt findings as on `master` **[D]** (6a-P); the synthetic module's 1,114 generated class files 0 `invokedynamic` constants | `final-forbidden-api-scan.txt` |
| `ap0Corpus/corpusRun` (Scala 3.9.0) | PASS: scala-library (941 TASTy files, 737 generated sources), scala3-compiler (1,148, 1,096), scalatest-core (500, 288) generated and compiled without error | `final-corpus.txt` |
| `ap0JsCore/jsConformance` | PASS: every suite and registry dump in `fastLinkJS` and `fullLinkJS` identical to the JVM's but for the 13 declared pins; the phase-5 suite 30 lines, 27 identical, 2 skipped (12, 26), 3 pinned, its dump 2,363 lines identical; the synthetic dump 87,622 lines identical | `final-js.txt` |
| `sbtScalaEeReflection/scripted` (scratch Ivy home) | 12 passed, 0 failed: `adopt`, `annotation-hash`, `basic`, `cache`, `export-jars-false`, `proxy-shapes`, `publish`, `scalajs`, `scalanative`, `scope-annotated`, `stale-tasty`, `three-levels` (the `[error]` lines in the log are the failures `annotation-hash` and `stale-tasty` expect); the first run failed `scalanative` only, because the checks' shell had no `LLVM_BIN` ("'clang' not found"), and passed 11; rerun with `LLVM_BIN` set as `verify-static.ps1` sets it | `final-scripted.txt` |
| `scripts/verify-sample.ps1`, `scripts/verify-sample-js.ps1`, `scripts/verify-sample-native.ps1` (the published plugin from the scratch Ivy home) | PASS: `samples/hello` on the JVM; `samples/hello-js` with `fastLinkJS`, `fullLinkJS` and `sbt run` on Node.js; the Scala Native sample with `nativeLink` and `sbt run`; every expected line printed, the framework on the class path only as api and runtime | `final-sample.txt`, `final-sample-js.txt`, `final-sample-native.txt` |
| The budgets of 14.4 on both measuring modules | met (section 11): 4,410 bytes of class file per generated class, metadata alone 401.5 to 402.8 bytes per member (synthetic) and a median of 421.6 (realistic) | section 11 |
| CI on Linux and Windows (`ci.yml`) | success, 16 of 16 jobs at `f7e80ad`: checks, incremental and ABI scenarios, sbt plugin with scripted tests and sample, Scala.js core, link check with Scala.js and Scala Native (each on ubuntu-latest and windows-latest); size limits and corpus, Scala Next 3.10.1 (three jobs), Scala Native core checks and sample (ubuntu-latest), and generated files identical on Linux and Windows. One job, "Scala Next 3.10.1, Scala.js, Scala Native and corpus", failed in its first attempt while resolving Scala 3.10.1 (Maven Central answered HTTP 429) and passed when rerun | [run 47363861877](https://github.com/anjunar/scala-ee-reflection/actions/runs/47363861877) |

## 11. The budgets of 14.4

Measured on the final code (B and B′; A for comparison), with the method of section 2 **[V]**:

| Measure | Budget | `master` `df95dec` (A) | 6b (B, B′) | Verdict |
|---|---|---|---|---|
| Generated source per class | at most 60 lines | 49.7 lines | 49.7 lines | met |
| Generated class file per class, module class included | at most 4.5 KB | 4,410 bytes | 4,410 bytes (the same 4,904,072 bytes over 1,114 files) | met, margin 90 bytes |
| Clean build: generator's own time plus second pass, relative to plain compilation | at most 2 times | 1.45 (1.37 to 1.62); 1.62 (1.54 to 1.74) | 1.65 (1.52 to 2.01); 1.75 (1.50 to 1.81) | met in the median; one run of ten at 2.01, whose plain compilation was the fastest of all (12.9 s) |
| Edit of one class: generator plus second pass | at most 4 s | 2.63 s; 2.64 s | 2.74 s; 2.65 s | met |
| Native metadata alone per member, synthetic module | at most 450 bytes | 401.8; 402.5; 401.5 | 401.5; 402.8; 402.1; B′ 401.8 | met |
| Native metadata alone per member, realistic module (median of three builds) | at most 450 bytes | 425.1 (387.3 to 427.2) | 421.6 (417.7 to 427.9); B′ 398.5 | met |
| JVM registry bootstrap added by the index | at most 30 ms | 10.8 to 14.0 ms (two runs of 21 rounds) | 10.0 to 10.5 ms (B′, the same runs); realistic module 11.4 to 16.1 ms on both sides | met |
| Native registry bootstrap at 1,112 classes | no regression (1.6 ms) | 1.782; 1.738; 1.748 ms | 1.753; 1.773 ms (1.899 and, on B′, 1.841 in disturbed builds) | met |
| Public API above the SPI | at most 10 ns | — | HotSpot at most 4.7 ns; native image at most 5.6 ns | met |
| Public API against the direct call, HotSpot | at most direct + 15 ns | — | at most 6.6 ns | met |
| Allocation by the descriptor layer | the caller's varargs array (and its wrapper), the result, boxing | — | C2: nothing with up to one argument, `newInstance` only the object, with four arguments the caller's array and its wrapper (48 bytes); Graal JIT: nothing but the object (B′) | met |
| Through the SPI, HotSpot | at most 5 ns; construct at most direct + 2 ns | — | 0.56 to 2.32 ns; construct +0.2 ns | met |
| Megamorphic call sites | set when measured; proposed: at most direct + 15 ns at 64 receiver classes | — | C2: 6.57 and 5.76 ns (class and trait descriptor) against 2.39 direct; Graal JIT: 6.63 and 6.54 ns against 2.60: direct + 3.4 to 4.2 ns | met as proposed |
| Error path | not budgeted | — | 0.59 to 0.72 µs per failing call | — |

## 12. Contradictions in the architecture document, with proposed corrections

`docs/ARCHITECTURE.md` (revision 13) was not changed. Each correction with the old and the new sentence; the owner's
architecture revision applies them. "This report" is `docs/phase6/performance.md`.

| Section | Old sentence | New sentence |
|---|---|---|
| 1, status | "**Next step:** 6b (performance and native optimisation, under way since 2026-12-04; with 6a-X, 6a-T and 6a-P merged its final measurements can follow, the native size of class proxies among them, 11.8), then 6c and 1.0 (18, 19)," | "**Next step:** 6c and 1.0 (18, 19); 6b is done (`docs/phase6/performance.md`)," |
| 7.6, last bullet | "Fully static handles through a call-site macro, for example `Reflection.property[User](_.name): Property[User, String]` with unboxed access, are planned for phase 6 **[E]**." | "Fully static handles through a call-site macro, for example `Reflection.property[User](_.name): Property[User, String]` with unboxed access, are a candidate after 1.0, additive and without ABI change: their speed is bounded by the direct call, which a caller that knows the static type can make itself (10.8; 6b, section 4.2 of this report)." |
| 9.1, "As built in phase 3" | "In the `Annotated` scope the roots are the admitted classes that carry `@reflect` or an annotation whose class carries `@reflect`, written on them or inherited from a base class (8.7, without `@notInherited` ones);" | "In the `Annotated` scope the roots are the admitted classes that carry `@reflect` or an annotation whose class reaches `@reflect` through a chain of meta-annotations (at most 16 links), written on them or inherited from a base class (8.7, without `@notInherited` ones); the classes that inherit `@reflect` from a base class or trait of any module; the annotation classes that carry a meta-annotation other than the compiler's own and the directives `@notInherited` and `@arrays`; and the classes and traits of the proxy shapes a selected class requests, with their signature closure (CDI's RR-5, since 6b);" |
| 10.8, first sentence | "To be evaluated against measurements in phase 6, in this order:" | "Evaluated against measurements in 6b (section 4 of this report): none is built for 1.0. 1 and 3 are rejected (a `Long` read through `get` allocates nothing once the JIT inlines the descriptor; `p.get` is already a function), 2 and 4 are candidates after 1.0, additive and without ABI change. The descriptor's argument checks run without a loop for up to four arguments, one small method per count, so that the caller's argument array is scalar-replaced where the JIT inlines the call. The four were:" |
| 11.8, after the table | "**In a native image, three interceptors cost 1.7 ns more than phase 5's (+14 %)**, not profiled; phase 5's own values were 10.35, 11.80 and 12.35 ns. **[D]** This path is profiled in 6b; without a fix there, this table's values stand as the reference of section 19's overhead criterion (decision (4) of 2026-12-03)." | "In a native image three interceptors cost 12.65 ns since 6b with this harness, 1.4 ns less than before it, and as much as before in a program with four interceptor classes; on C2 three interceptors of different classes cost 7.5 to 8.9 ns instead of 22 (6b, sections 2.6, 3.1 and 3.2 of this report). **[D]** The values of 6b (section 2.6 of this report) replace this table as the reference of section 19's overhead criterion (decision (4) of 2026-12-03)." |
| 11.8, allocation bullet | "and C2 still does not scalar-replace a chain of three contexts." | "and C2 did not scalar-replace a chain of three contexts. Since 6b the runtime's contexts have a class per position (form D), and C2 scalar-replaces chains of up to three interceptors of different classes; three of one class still allocate 120 to 128 bytes, because C2 inlines a method at most twice into one chain (section 3.1 of this report)." |
| 11.8, first-use bullet | "and its first call 216 to 263 µs (phase 5: 44 to 54; not profiled) … With an AOT cache (13.6) not measured." | "and its first call 242 to 258 µs (6b), of which 66 to 72 µs load the trait's metadata class, 148 to 158 µs decode its specification and build its member descriptors, and 24 to 26 µs are the call through the proxy (phase 5: 44 to 54, because its proxy creation had decoded the trait already) … With JDK 25's AOT cache (13.6) the first proxy takes 7.4 to 7.7 µs and the first call 86 to 90 µs (6b, section 3.3 of this report)." |
| 11.8, last paragraph | "Where the handle's time goes was not profiled." | "Where the handle's time goes: section 3 of the 6b report (the context form, the native inlining of the handle into every override and its cold paths, the 56 bytes of `Exotic` on C2)." |
| 11.9, after the table | "RR-5 (a root-driven scope following CDI's discovery) is a scope change of 9.1, measured in 6b;" | "RR-5 (a root-driven scope following CDI's discovery) is built in 6b as four root rules of the `Annotated` scope (9.1);" |
| 11.9, after the table | "RR-14 is 6b;" | "RR-14's foundation, the registry initialised at image build time, is an opt-in option line of the application since 6b, verified in CI (13.4);" |
| 11.10, "Not profiled" | "**Not profiled:** three interceptors in a native image; the 0.24 ms first call of a shape on HotSpot; the 56 bytes per call that trait proxies over `Exotic` allocate on C2 while class proxies allocate nothing; and, since 6a-P, the native size of class proxies, which moves by a factor of three with runtime changes that do not touch the proxy path (11.8). 6b." | "**Profiled in 6b** (sections 3.2 to 3.5 of its report): three interceptors in a native image (no further change); the first call of a shape, which is the trait descriptor's first use (no change; the AOT cache takes 64 % off); the 56 bytes of `Exotic` on C2, the generated override's array and boxes, which C2 cannot remove because the dispatcher is over its inlining limit (accepted); and the native size of class proxies, which follows whether the compiler inlines the handle into every override, a decision over the whole program: the handle's cold paths are out of line since 6b, and only the experimental `-H:NeverInline` of an application makes the size stable." |
| 13.2, last bullet | "**Unexplained so far:** Native Image reports "Binary includes Java deserialization" for images whose framework code does no serialization, and two build warnings that its output does not show. Both are to be identified in 6b (E-19, 18)." | "**GraalVM's own notes:** Native Image 25.3 reports "Binary includes Java deserialization" for every image, a Java hello world without options included, because of the JDK's own reachable code, and "2 warnings" for every build, because its driver always passes `-H:DriverWarningsCount=2` to the builder; neither comes from the framework (6b, section 6 of this report)." |
| 13.4 | "To be tried in 6b with `--initialize-at-build-time` limited to the framework and generated classes (CDI's RR-14; 18)." | "Tried in 6b (section 5 of this report): limited to the framework and generated classes the image is rejected, because the registry is made of Scala collections that GraalVM initialises at run time; with the Scala library as well (`--initialize-at-build-time=com.anjunar.scalaee.reflection,scala`) every program tried builds and runs unchanged, with no registry bootstrap at run time and an image no larger. **[D]** It is an opt-in of the application, verified in CI (`ap0Native/nativeCompareBuildTimeInit`), not the default: it initialises the Scala library at build time, which is the application's decision (CDI's RR-14 builds on it)." |
| 14.4, "Invocation" bullets | "The two expectations of draft 0.5 hold. Warm invocation through the public API is faster than cached core reflection:" | "The two expectations of draft 0.5 hold where a framework holds its reflective objects in fields: warm invocation through the public API is faster than cached core reflection. A `Method` in a `static final` field is different: JDK 25 implements `Method.invoke` with method handles, and both JITs fold a constant one into a near-direct call of 1.0 to 2.2 ns, faster than a descriptor (6b, section 2.3 of this report)." |
| 14.4, "Invocation" bullets | "Not measured yet: megamorphic call sites (many described classes through one descriptor call site), the error path, and the AOT-cache configuration of 13.6; the first two are 6b (18)." | "Megamorphic call sites, the error path and the AOT-cache configuration of 13.6 are measured since 6b (sections 2.1, 2.4, 2.5 and 3.3 of this report)." |
| 14.4, invocation budgets, row "Megamorphic call sites" | "set when measured \| not measured" | "at most direct + 15 ns per call at 64 receiver classes (proposed by 6b, as the monomorphic budget) \| 5.8 to 6.6 ns per call at 64 receiver classes, direct + 3.4 to 4.2 ns (6b)" |
| 14.4, invocation budgets, row "Error path" | "not budgeted: message text is built only when an exception is thrown \| —" | "not budgeted: message text is built only when an exception is thrown \| 0.59 to 0.72 µs per failing call, the stack trace and the message (6b)" |
| 14.4, JVM bootstrap row, last column | "met through phase 4; not determined in 6a-T: … measured again on an idle machine in" | "met: 10.0 to 10.5 ms on an idle machine in 6b, interleaved fresh JVMs (section 2.1 of this report); not determined in 6a-T: …" |
| 14.4, "Already measured" | "a module with 10,000 classes bootstraps in 146 to 173 ms on the JVM (10.7)" | "a module with 10,000 classes bootstraps in 107 ms on a cold JVM, 66 ms with JDK 25's AOT cache and 6.6 ms in a native image (6b, section 2.1 of this report; 146 to 173 ms in 10.7)" |
| 16.4, Q-2 | "\| 6b, from its measurements (18) \|" | Decided in 6b: `All` stays the default (ADR-018); `Annotated` takes 37 % off the realistic module's native growth and is the size option for a framework that knows its roots (section 7.1 of this report) |
| 16.4, Q-39 | "\| 6b \|" | Decided in 6b: built and always on (`FirstRead.warm` in the sbt plugin), no setting (section 7.3 of this report) |
| 16.5 | "Registry initialisation at image build time; one registry per class loader on the JVM; call-site typed handles derived by macro; `invokeUnchecked`; opt-in accessors for qualified-private members." | "Registry initialisation at image build time (13.4: an option line of the application, verified in CI); one registry per class loader on the JVM; opt-in accessors for qualified-private members. Call-site typed handles derived by macro and `invokeUnchecked` are not features of 1.0 but candidates after it (10.8)." (recommendation to 6c, section 4.3 of this report; 6c decides) |
| 18, row 6b | "Under way since 2026-12-04; 6a-P is merged, so its final measurements can follow" | "Done on 2026-12-04 (`docs/phase6/performance.md`)" |
| 19, phase 1, invocation benchmarks | "*… megamorphic call sites open, 6b.*" | "*… megamorphic call sites measured in 6b, direct + 3.4 to 4.2 ns per call at 64 receiver classes, against a budget of direct + 15 ns proposed by 6b.*" |
| ADR-018, status | "Accepted; default subject to Q-2." | "Accepted; the default confirmed on Q-2 in 6b from the realistic module's measurements (section 7.1 of the 6b report)." |

The 6b criteria of section 19 are met as section 10 shows; the owner's revision marks them.

## 13. Decisions

Every decision was taken as recommended (owner's instruction of 2026-12-03); none changes the ABI, the SPI or the
generated code.

| # | Question | Decision | Rejected alternative | Section |
|---|---|---|---|---|
| B1 | A context form C2 can scalar-replace (8(b) of phase 5) | Form D: positions 0 to 2 with context classes of their own, one shared `InvocationState`; built in the runtime | Smaller contexts of one class (forms B, C), which C2 still allocates; raising C2's inlining limits, which is the application's JVM option and did not help | 3.1 |
| B2 | The native three-interceptor path (decision (4) of 11.7) | No further change; 11.8 takes the values of 2.6 | A context form for the native image alone, selected at run time, so that both are in every image | 3.2 |
| B3 | The first call per shape on HotSpot | No change: it is the trait descriptor's own first use; the AOT cache of 13.6 takes 64 % of it off | Decoding a trait's specification when its proxy class is created, which moves the cost to every proxy creation | 3.3 |
| B4 | 56 bytes per call of a trait proxy over `Exotic` on C2 | Accepted: the argument array and two boxes, as criterion (3) of 11.7 allows | Splitting large dispatchers into methods of a few cases, against the class-file budget's margin of 90 bytes | 3.4 |
| B5 | Native size of a proxy (open issue 8 of 6a-P) | The handle's cold paths out of line, built and kept: smaller wherever the compiler inlines the handle | Leaving them inline, so that every inlined override carries the first resolution and the message building | 3.5 |
| B6 | The handle's `invoke` never inlined | Not shipped; the guides of 6c may name the option for applications | Shipping the experimental option in a `native-image.properties` of the runtime JAR | 3.5 |
| B7 | The descriptor's argument array (4.1) | `ArgumentChecks.firstFailure` without a loop for up to four arguments, one method per count | Keeping the loop, which keeps the caller's array allocated on every inlined call; one method for every count, over C2's inlining limit | 4.1 |
| B8 | The four alternatives of 10.8 | None built for 1.0; 1 and 3 rejected, 2 and 4 candidates after 1.0 | Building any of them in 6b (no gain for 1 and 3; 2 and 4 are additive later) | 4.2 |
| B9 | 16.5 | Recommendation to 6c: build-time initialisation stays experimental, macro handles and `invokeUnchecked` leave 16.5 as candidates after 1.0 | Promoting any of them in 6b (6c's decision) | 4.3 |
| B10 | Build-time initialisation (13.4, RR-14) | An opt-in option line of the application, verified in CI; not the default | The default through a `native-image.properties`; a list of single Scala classes; removal | 5 |
| B11 | The native-image notes of 13.2 | GraalVM's own; nothing to change | Options that hide them, which would hide real warnings too | 6 |
| B12 | Q-2 | `All` stays the default | `Annotated` as the default; a default that depends on the platform | 7.1 |
| B13 | CDI RR-5 | Four root rules in the `Annotated` scope, built | Leaving CDI to mark every root with `@reflect` | 7.2 |
| B14 | Q-39 | Built, always on, no setting | A setting to switch it off; leaving it out | 7.3 |
| B15 | Megamorphic call sites (14.4, "set when measured") | Proposed for 14.4: at most direct + 15 ns per call at 64 receiver classes, the monomorphic budget; met with a wide margin (direct + 3.4 to 4.2 ns at 64 receiver classes (5.8 to 6.6 ns per call)) | Leaving the row without a budget, which keeps an open row in 14.4 after 1.0; a budget relative to `java.lang.reflect`, which 2.3 shows is no stable reference on JDK 25 (a constant `Method` is folded, one in a field is not) | 2.4, 11 |
| B16 | Merge of `master` `df95dec` in `scripts/verify-static.ps1` | Both changes kept: the caller's `SCALA_EE_SCALA_VERSION`, `SBT_OPTS`, `LLVM_BIN` and `SBT_LOCAL_CACHE` restored at the end and on a terminating error | Taking one side, which drops either 6a-P's trap or 6b's two further variables | 8 |
| B17 | The ABAB driver | Committed as `scripts/measure-abab.ps1`, a measuring tool beside `measure-phase1.ps1` | Keeping it outside the repository, so that the load accounting of section 2 could not be repeated | 2, 8 |
| B18 | The type-document decode on the first `typeInfo` (phase-4 report, 11.3 point 4) | No change for 1.0: about 2 ms of decode once per JVM, outside the bootstrap | Decoding per symbol on demand through an index of the document's entries, a format addition for 2 ms | 2.11 |

## 14. CI, deviations and open points

**CI [V].** [Run 47363861877](https://github.com/anjunar/scala-ee-reflection/actions/runs/47363861877) at `f7e80ad`, the code of this report: success, 16 of 16 jobs on `ubuntu-latest` and `windows-latest` (10); the job "Scala Next 3.10.1, Scala.js, Scala Native and corpus" failed in the first attempt because Maven Central answered HTTP 429 to the resolution of Scala 3.10.1 (every step failed in `update`), and passed in the second (`gh run rerun --failed`). The earlier pushes of this branch were green: run 47281354183 at `07499af` and run 47287561410 at `6eb915b`, the merge of `df95dec`. The report's own commit changes only `docs/` and adds `scripts/measure-abab.ps1`, which no build runs.

**Deviations.**

* **The native size of a class with all three proxy forms** is 39,388 bytes on B against 17,046 on `master` (3.5): the
  compiler inlines the handle there now, as it did before 6a-P. Taken as the result of the decision of 3.5, not as a
  regression of the generated code; the option of 3.5 gives 17.2 KB to an application that prefers size.
* **The generator's own time is 0.2 s longer on clean builds** (3.55 against 3.35 s, 2.8), with no 6b generator code
  running under scope `All`; the budget is met. Not explained **[A]**: the first read of Q-39 is timed apart, and its
  directory listing of the output is the only other new step after the generator.
* **The native inlining trace of 3.2** was made before the cold split and the 6a-P merge; the final code is faster there
  but was not traced again.
* **The load accounting of the driver** samples processes outside its job every 2 s (pwsh from WindowsApps leaves any
  job). In the first series one step ("S B neverinline", sizes only) counted 247.5 s of another session's native-image
  build as its own because that process's parent had a reused process id; the driver has checked start times since,
  before the second series. Sizes are not affected; that step's timings are not used.
* **The second series was finished outside the driver.** From 14:46 another session's builds kept the machine above two
  cores: the driver waited its maximum of 45 minutes before "N B4 synthetic" (run with 9.1 foreign cores, its sizes
  used, its timings not) and was stopped while waiting again. "R B4 realistic" and "S A neverinline", sizes only, ran by
  hand with the same commands; the JVM bootstrap of 2.1 and the probe of 2.11 ran in two quiet windows with the load
  recorded (`abab-series.txt`, `boot-quiet.txt`).
* **The probe of 4.1 with `-XX:InlineSmallCode=20000`** ran while the checks of section 10 ran: its allocation is
  exact, its time (5.7 ± 4.2 ns) is not used.

**Open points.**

1. `subtypesOf` with type arguments decides conformance for every candidate on every call (2.2): 114 to 128 µs on the
   synthetic module. No budget applies; a cache per applied type, or the framework keeping its result, is for 6c or
   after 1.0.
2. The 0.2 s of the generator above.
3. Whether the native compiler inlines the proxy handle depends on the whole program (3.5); only the experimental option
   makes the size stable. A GraalVM version that offers a supported way to mark a method as not inlined would let the
   runtime do it itself.
4. On C2 `invoke` with four arguments allocates the caller's array and its wrapper (48 bytes, as on `master`), because
   the descriptor's compiled `invoke` exceeds `InlineSmallCode` once it takes in the checks (4.1). A smaller compiled
   `invoke`, for example with the checks of three and more arguments kept out of line, could let C2 inline it again; an
   internal runtime change, possible after 1.0 if a caller needs it.

## 15. Commits

First-parent history of `claude/phase6b-performance-d8816b` since `a5ecf08` (oldest first):

| Commit | Content |
|---|---|
| `49a708f` | Measuring tools: the JMH baselines of 14.4, megamorphic and lookup benchmarks, start-up modules, the context-form replica, the type-document probe; Q-39's first read; `verify-static` restores its environment |
| `aa712f4` | Merge of RR-5 (the root rules of the `Annotated` scope) from a subagent branch |
| `99c500e` | Invocation contexts C2 can scalar-replace (form D, 8(b) of phase 5); the measuring options for Q-2 and build-time initialisation |
| `991e2a0` | Build-time initialisation as a CI-checked opt-in (13.4); Q-2 measured; the notes of 13.2 identified; the 10.8 benchmark |
| `db0f391` | The argument checks without a loop for up to four arguments (first form, one method); unchecked-handle variants of the benchmark |
| `20b03f1` | The native three-interceptor path profiled (inlining traces, closed-world harnesses); the first use of a shape split and run with the AOT cache; the native probe options |
| `657d275` | The proxy handles' cold paths out of line |
| `07499af` | Report 3.5 (interim): the native size of a proxy |
| `6eb915b` | Merge of `master` `df95dec` (6a-X, 6a-T, 6a-P, revisions 11 and 12): golden files regenerated, `collectionUsageCheck`, `verify-static.ps1` (B16) |
| `05c1fe1` | `ErrorPathBenchmark` (2.5) |
| `d79ff2a` | `ArgumentChecks.firstFailure`: one method per argument count (4.1) |
| `f7e80ad` | Merge of `master` `0edbb13` (revision 13, documents only) |
| this commit | This report and its evidence (`docs/phase6/performance.md`, `docs/phase6/evidence/performance/`), `scripts/measure-abab.ps1` |
