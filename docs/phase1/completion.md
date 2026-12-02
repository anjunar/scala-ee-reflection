# Phase 1: completion of the section-19 criteria

| | |
|---|---|
| Date | 2026-12-02 |
| Scope | Phase 1 of `docs/ARCHITECTURE.md` section 19 ("Then:" list), in ten milestones: the remaining SPI entry points (1), by-name parameters (2), the member categories of 7.4 and the phase-1 rows of 6.10 (3, in five parts), the error model of 7.5 (4), registry determinism, concurrency and ABI compatibility (5), the 1,000-member class and the 10,000-class module (6), error isolation (7), the corpus run (8), the allocation test (9), CI (10) |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 |
| Branch | `claude/phase1-completion-070ade`, cut from `master` at `421bbd9`; commits in section 11 |
| Status | All ten milestones built and committed; the final corpus run found three generator defects, fixed in two corrections. Final state of phase 1 `fa91f86`: every check of this repository green on Windows, JVM and native image (section 4); budgets in section 3. Second round (section 13): `master` merged, one ABI version (3) per generator release, verified at `7d958ce`/`1a8036d`. CI not run on GitHub from this branch (nothing pushed). |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report of
this repository (named); **[A]** assumed. Evidence is in [`completion-evidence/`](completion-evidence/) (`README.txt`
lists every file). `docs/ARCHITECTURE.md`, every earlier report and its evidence under `docs/`, and `spikes/**` were not
changed; nothing was pushed or merged; `publishLocal` was not run. The parent session decided two questions during the
work (section 2.11); its decisions are quoted where they apply.

## 1. Result: the phase-1 criteria of section 19

The "first step" criteria were the subject of `docs/phase1/abi2.md` and `docs/phase1/spi-finalisation.md` **[D]**; the
table covers the "Then:" list and the requirements every phase shares.

| Criterion (section 19) | Result | Evidence |
|---|---|---|
| Golden tests cover every category of 7.4 and the phase-1 rows of 6.10, including nested classes and enum cases | **Met** for every category that phase 1 implements; Java interoperability (7.4) and the 6.10 rows of phases 2 and 4 are out of scope. Section 6 maps each category to the fixture, the golden oracle and the check | `ap0/phase1-metadata` (oracle), checks 1 to 46 **[V]** `final-phase1-checks-jvm.txt`, `final-phase1-checks-native.txt`, `final-golden-test.txt` |
| Constructors, properties and methods behave as 10.3 to 10.5 specify, including overloads, defaults, several parameter lists, explicit `using` arguments, repeated and by-name parameters, value classes, objects, companions and inherited members with types as seen from the subclass | **Met** on the JVM and in the native image, with the limits of section 8 (generic members of ancestors without descriptor are described, not invocable; their defaults are not filled) | checks 1 to 20 and 26 to 46 **[V]**; differential calls over the synthetic module, JVM against native image **[V]** `final-static-summary.txt` |
| A class with 1,000 members and a module with 10,000 classes build and run (10.7) | **Met** | `final-large-class.txt` (2,740 dispatch checks), `final-large-module.txt` (10,001 classes) **[V]** |
| One class the inspector cannot read does not stop the module (R4) | **Met** | `final-isolation.txt` **[V]** |
| Every error of 7.5 is raised by at least one test, with the documented message content | **Met** for the ten exceptions this phase can raise; `InaccessibleMemberException` cannot be raised (no member is described without accessor, ADR-027 replaced that model) and the two proxy exceptions belong to phase 5 (section 8, D9) | checks 10, 12, 18 to 25, 33, 43, 44 **[V]**; `MetadataAbiException` by a unit test and the ABI script, `RegistryConflictException` by a unit test **[V]** |
| Registry queries of 9.4 return deterministic results; concurrent first access from 32 threads yields one registry and identical descriptors | **Met** for the queries that exist; `metaAnnotatedWith` and `typeInfo` are not implemented (section 9) | unit test `RegistryAssemblySuite` **[V]**; `final-concurrency-*.txt` **[V]** |
| A module with a wrong `abiVersion` is rejected at start-up with a message naming the module and the supported range | **Met**, also across builds: the runtime of `591cabe` rejects this branch's ABI 3 and ABI 4 modules | `final-abi-compat-summary.txt` **[V]**, unit test **[V]** |
| Corpus run: the Scala 3 standard library and two large third-party libraries as adopted types, without crash, generated code compiles, members outside the subset reported | **Met**: scala-library 3.9.0, scala3-compiler 3.9.0, scalatest-core 3.2.20 | section 7, `final-corpus.txt` **[V]** |
| The invocation benchmarks of 14.4 are run and their budgets set (Q-14) | **Met before this work** **[D]** `docs/phase1/spi-finalisation.md` section 8; this work adds the allocation test to CI (milestone 9) | `final-allocation.txt` **[V]** |
| Every phase: conformance suite green on JVM and native image | **Met on Windows** | `final-static-summary.txt` **[V]** |
| Every phase: on Linux and Windows, for Scala 3.9 LTS and the current Next release | **Not verified**: CI was changed, not run (nothing was pushed); only Scala 3.9.0 was built | section 10 |
| Every phase: no new forbidden-API finding | **Met** (`getSuperclass`, used by `Reflection.ofInstance` since milestone 3d, is not on the list) | `final-forbidden-api-scan.txt` **[V]** |
| Every phase: every unsupported construct introduced by the phase covered by a negative test | **Met** for the constructs of this work (R109 to R114, generic and ambiguous flattened members, inaccessible member types, inner classes, enum constructors, newArray without opt-in) | checks 6, 12, 24 to 26, 43, 45, 46; isolation check; corpus diagnostics **[V]** |

**Verdict.** Phase 1's functional criteria are met on Windows, JVM and native image. Two shared requirements stay
open: CI on Linux and Windows (changed, never run on GitHub) and the Next release of Scala. Of the 14.4 budgets
(section 3), the class file per class stays missed (4,481 bytes against 3 KB) and the clean-build ratio narrowly
(2.23 against 2), both as earlier reports found; the native budget of 12 KB per class holds narrowly (11,839 bytes,
worst case 11,879), after it broke once with milestone 1 and was restored by the `newArray` rule. *My recommendation,
kept apart from the facts:* accept the content-dependent `abiVersion` and the `newArray` rule of section 5 into the
architecture document, re-base the size budgets before phase 2, and run CI once before phase 2 starts.

## 2. Milestones

Each milestone was committed with the JVM checks green (unit tests, golden test, phase-1 checks); the full verification
with native images and the incremental scenarios ran at the baseline, after milestones 1, 10 and 3e, and at the
end (section 4).

### 2.1 Milestone 1: the SPI entry points of 10.1 (`c09303d`, correction `a639e3b`)

| Piece | What |
|---|---|
| SPI (`spi.ClassMetadata`) | `update(index, target, value)`, `constructWithDefaults(index, args, defaults: Long)`, `invokeWithDefaults(index, target, args, defaults: Long)`, `newArray(length)`; each with a default that throws, so older generated classes override nothing. `ClassMetadata.MaxDefaultParameters = 64` (the omitted parameters are a bit mask) |
| Model and format | `ParameterSpec.hasDefault`, `ConstructorSpec`/`MethodSpec.defaultsIndex`, `PropertySpec.updater`, `ClassSpec.newArray`; extension records `x f`, `x u`, `x y` within format 2 |
| Generator | Update through the case class's public `copy` when its one clause has defaults for every parameter; omitted arguments filled by the compiler's default getters in parameter order, so that a default may read earlier clauses; the getters are reached through the macro `spi.DefaultArguments.get`, because Scala 3 source cannot name `name$default$n`; the macro leaves no reference in the bytecode (javap) **[V]**. New diagnostics R109 (defaults not fillable) and R110 (not updatable) |
| API | `Property.isUpdatable`, `updated`, `updatedAny`; `Arguments` (positional, named, `Arguments.Omitted`); `Constructor.newInstanceWith`, `Method.invokeWith`; `Parameter.hasDefault`, `isByName`, `isRepeated`; `ClassDescriptor.newArray`; `MemberNotFoundException`, `AmbiguousOverloadException` |
| Correction `a639e3b` | `newArray` only where needed (section 5, decision of the parent session) and the directive `@anjunar.reflection.annotation.arrays` |
| Checks | 1 to 12 |

ABI: additive, `abiVersion` and format version unchanged. Measured right after the milestone: section 3.

### 2.2 Milestone 2: by-name parameters (`d3500e8`, correction `78494dc`)

The class token of a by-name parameter is `scala.Function0` (6.9), so validation and dispatch agree; the dispatch case
subclasses the new `spi.ByNameCall` anonymously and forwards its own by-name parameter, so the only closure lives in
framework code and generated code contains no lambda (ADR-006). Several by-name parameters nest one class each; a
by-name parameter with a default gets an anonymous `Function0` that runs the default getter whenever the callee reads
the parameter. Checks 13 to 17.

ABI: generated classes with a by-name case reference `spi.ByNameCall`, which a runtime of ABI 2 or 3 lacks; such a module
declares **ABI 4** and the runtime accepts 2 to 4 (correction `78494dc`); superseded in the second round by Q-23, every
module declares ABI 3 (section 13). A module declared the lowest version its code
needs (section 5). Format unchanged.

### 2.3 Milestone 3: the categories of 7.4 and the phase-1 rows of 6.10 (`d5997e1` to `fa91f86`)

Done last, in five parts, on the parent session's decision ("Do M4 to M10 first, then M3 as the last milestone").

| Part | Commit | What | Format, ABI |
|---|---|---|---|
| 3a | `d5997e1` | `ClassDescriptor.modifiers` (`Modifiers`: abstract, final, sealed, case, open, value class), `companion`, `ObjectDescriptor.companionClass`; `Executable.parameterLists`, `typeParameters`, `invocability`; `Method.modifiers`, `overridden`. Checks 27 to 31 | `x m` records; unchanged |
| 3b | `d08ac9f` | Inherited members as ADR-012 says: declared members stay in the specification; those of described base classes are resolved at run time from their descriptors in linearisation order, with the base type's arguments substituted (`Type.substitute`), and cached under the descriptor's lock, so every caller sees the same member objects; members of ancestors without descriptor are flattened into the first described subclass by the generator. `Member.isInherited`, `ClassDescriptor.declared`. Checks 32 to 35 | `x i`; unchanged |
| 3c | `4ba6287` | Classes, traits and objects nested in objects, at any depth (`p/O.N#`, `p.O$N`); `enclosing`, `nested`. Inner classes of class instances stay reported (R104). The value of a nested object is no longer a property of the enclosing object. Checks 36, 37 | unchanged |
| 3d | `61e70a0` | Enum cases: `EnumDescriptor` (`cases`, `valueOf`), `EnumCase` (`name`, `ordinal`, `value`, `caseClass`); singleton values through the new SPI entry point `ClassMetadata.enumCase(index)`; cases with parameters are classes of kind `EnumCase` nested in the compiler-generated companion. `Reflection.ofInstance` finds the enum for a singleton case. Checks 38, 39 | `x n`; **`abiVersion` unchanged**: `enumCase` has a default, generated code only overrides it, an older runtime never calls it |
| 3e | `2e28ace`, `338e73a` | Fixture `p1/Categories.scala` for the categories the other fixtures did not cover, `ClassDescriptor.baseType`, the errors that waited for milestone 3; a generic flattened member keeps its own type parameters in its signature; repeated parameters and a value class through the descriptors. Checks 40 to 44 | unchanged |
| Corrections | `e81f082`, `fa91f86` | Found by the final corpus run (section 7): a member whose type names a class that generated code cannot access is described, not readable or invocable (class token `Object`); a flattened method overloaded with a method of another owner with as many parameters is described, not invocable; a member overridden in an intermediate ancestor without descriptor is no longer flattened twice. Checks 45, 46 | unchanged |

### 2.4 Milestone 4: `resolveMethod` and the error model (`000941b`)

`ClassDescriptor.resolveMethod(name, arguments)` as 10.4 specifies: the overloads of matching arity whose parameters
accept the arguments' run-time classes (10.3 rules); one candidate, or the unique most specific one; otherwise
`AmbiguousOverloadException` listing the candidates, or `MemberNotFoundException` listing the overloads.
`UnknownTypeException` names the reflection plugin and the modules found, and on an empty registry says that no
metadata module was found. Checks 18 to 25; errors that depend on milestone 3 were tested there (check 43).

### 2.5 Milestone 5: determinism, concurrency, ABI compatibility (`317df89`, `759f938`)

* Unit test: every sequence result of 9.4 is ordered by `SymbolId`, independent of the order in which modules are found.
* `ap0.dump.Concurrency`: 32 threads make the process's first `Reflection.registry` call at a barrier, then visit every
  class in their own order by name, symbol and run-time class, its members and annotation views: one registry, one
  descriptor per class whichever query found it, one published member list per class, equal views. Run for the phase-1
  fixture and the synthetic module, JVM and native image, lines compared.
* `scripts/verify-abi-compat.ps1` with `scripts/AbiProbe.java`: (A) the synthetic module of the ABI 2 generator of
  `591cabe` on this runtime, compared with this build's own module; (B) this build's ABI 3 and ABI 4 modules rejected by
  `591cabe`'s runtime with the ABI message, its ABI 2 module accepted and read by the old codec.

### 2.6 Milestone 6: 1,000 members and 10,000 classes (`81a1f6b`)

`large.Wide` (667 properties, 333 methods with defaults, 1,000 annotation instances) and `large.WideCase` (70 updatable
properties, array creation): every dispatch method above 64 cases switches over ranges, now also `update` (2 ranges) and
`invokeWithDefaults` (6 ranges); `WideCase`'s 70 defaults exceed the 64-bit mask, so its constructor gets no
`…WithDefaults` case and an omission raises `NotInvocableException` (checked). The 10,000-class module builds and runs.

### 2.7 Milestone 7: error isolation (`b869867`)

A class whose extraction fails is reported as R111 with its position and left out; a compilation unit whose trees cannot
be traversed likewise. If the TASTy inspector itself fails for the module, the unreadable files are found by bisection,
reported, and the others inspected once more. `ap0IsolationCheck`: a corrupted `Overloads.tasty` and a deleted
dependency of `Annotated`; both reported, the other ten metadata classes equal the oracle byte for byte.

### 2.8 Milestone 8: corpus run (`e7abb67`, `e6cd0a5`)

Section 7.

### 2.9 Milestone 9: allocation test (`e7abb67`)

`p1.checks.Allocation`: `Property.get` (Int, String), `setAny`, `Method.invoke` with 0, 1 and 4 arguments, warmed up
200,000 calls and measured over 100,000 with `ThreadMXBean.getCurrentThreadAllocatedBytes`: 0 bytes per call;
`newInstance` allocates exactly what a direct `new` does. Under GraalVM's Graal JIT and under C2.

### 2.10 Milestone 10: CI (`1e22182`, `370611b`)

Section 10.

### 2.11 Decisions of the parent session

* Order: "Do M4 to M10 first, then M3 as the last milestone", milestone 3 in the five parts of 2.3, each its own
  commit; budgets measured after milestone 1 and at the end; "If the native budget of 12 KB per class breaks, stop and
  report before continuing."
* `newArray`: "option (a)": array creation only for classes that are the element type of an array in a described
  signature of their own module, plus a directive annotation; `NotInvocableException` naming the opt-in otherwise; a
  build setting only if trivial; measure the worst case again. ABI 4 for modules with by-name dispatch: "fine for now".

## 3. Budgets of 14.4

Measured with `scripts/measure-phase1.ps1` on the synthetic module (1,112 described classes), in detached worktrees,
with a fresh sbt server and an empty action cache, five runs per number (medians, ranges in the evidence), the method of
`docs/phase1/abi2.md` section 6 **[V]**. "Worst case" is `synth.Main` patched so that every entry point of milestone 1
is reachable (`worst-case-synth-main.patch.txt`): `newArray`, `updatedAny`, `newInstanceWith`, `invokeWith`. Native
growth is the executable with metadata minus the one without, divided by 1,112; 12 KB is read as 12,000 bytes, as the
earlier reports did.

| Measure (14.4) | Budget | After milestone 1 (`c09303d`) | After its correction (`81a1f6b`) | Final (`fa91f86`) | Status |
|---|---|---|---|---|---|
| Generated source per class | at most 60 lines | 51.5 lines | 49.7 lines | **49.7 lines** | met |
| Generated class file per class | at most 3 KB | 4,575 bytes | 4,480 bytes | **4,481 bytes** | **missed**, as before this work (4,345 bytes in `docs/phase1/spi-finalisation.md` **[D]**) |
| Clean build: (generator + second pass) / plain compilation | at most 2 | not measured | not measured | **2.23** (2.02 to 2.26); the generator itself 2.5 s, sbt's declaration of its outputs 9.7 s | **missed narrowly**, as in `docs/phase1/abi2.md` (2.13) **[D]**: the excess is sbt's output handling, not the generator |
| Edit of one class: generator + second pass | at most 4 s | not measured | not measured | **2.46 s** (2.45 to 2.60) | met |
| Native growth per class, standard `synth.Main` | at most 12 KB | 11,743 bytes | 11,739 bytes | **11,839 bytes** | met, narrowly |
| Native growth per class, worst case | at most 12 KB | **12,465 bytes** (broken) | 11,794 bytes | **11,879 bytes** | met, narrowly |
| JVM registry bootstrap added by the index | at most 30 ms | 4.8 ms | 6.3 ms | **3.4 ms** (100.1 against 96.8 ms; worst-case run 9.8 ms) | met |
| Native registry bootstrap | no regression (1.6 to 1.7 ms) | 1.64 ms | 1.69 ms | **1.70 ms**; first descriptor 1.91 ms, first invocation 2.06 ms | met within noise |

Evidence: `m1-measure.txt`, `m1-measure-worst-case-before-correction.txt`, `m1-measure-after-correction.txt`,
`m1-measure-worst-case-after-correction.txt`, `final-measure.txt`, `final-measure-worst-case.txt`.

**The break after milestone 1 and its correction.** With `newArray` generated for every class, a program that calls
`ClassDescriptor.newArray` once makes every override and every array class reachable in the native image: 12,465 bytes
per class, 465 over the budget. Following the brief I stopped and reported; the parent session chose option (a)
(section 5), after which the worst case is 11,794 bytes and the standard case unchanged.

**What milestone 3 cost.** From `81a1f6b` to `fa91f86` the standard native growth rose by 100 bytes per class
(11,739 to 11,839) and the worst case by 85 (11,794 to 11,879). The generated code barely changed (55,245 to 55,251
lines, 4,480 to 4,481 bytes of class file per class; the synthetic classes' ancestors are described, so nothing is
flattened), and the share of "metadata alone" grew by 110,592 bytes (4,411,392 to 4,521,984), so the growth is runtime
code that becomes reachable once metadata exists: inherited-member resolution, enum and nested-class support, the larger
codec **[A]** (attribution not measured per class). The margin
to 12,000 bytes is now 161 bytes in the standard case and 121 in the worst case; the next addition to the runtime or the
dispatch code may break the budget. *My recommendation:* re-base the native budget together with the class-file budget
before phase 2 adds Java members, or measure growth on a module whose classes are larger than the synthetic ones,
where the fixed runtime share weighs less.

**Machine.** The final native builds ran on an idle machine (CPU 0 to 7 % before and after); the build times (26 to
38 s) are not comparable with the earlier 40 to 68 s, which ran while other sessions' builds shared it. Sizes do not
depend on load.

## 4. Verification

**What ran when.** Every commit: the unit tests, the golden test and the phase-1 checks on the JVM. The full set (below)
ran in a detached worktree with a fresh sbt server and an empty action cache, one native build at a time:

| Commit | Static checks (JVM and native) | Incremental 14.3 | Annotations (one-shot) | Private access | ABI compatibility | 10,000 classes |
|---|---|---|---|---|---|---|
| `421bbd9` (baseline) | all pass | — | — | — | — | — |
| `c09303d` (milestone 1) | all pass but the golden test, which failed on line endings of the new oracle only (fixed in `9eaef87`) | — | — | — | — | — |
| `370611b` (milestone 10) | **differential calls failed** (D15) | s4b only (known) | pass | pass | **failed** (D15) | pass |
| `2e28ace` (milestone 3e) | all pass | s4b only | pass | pass | pass | not run (stopped for the final run) |
| `fa91f86` (final) | **all 16 steps pass** | **s4b only** (23 of 24 scenarios pass) | **pass** (5 scenarios) | **pass** (p1, p2, s1, s2) | **pass** (6 of 6) | **pass** (10,001 classes) |

**The full set** (`scripts/verify-static.ps1` and the scenario scripts): unit tests; golden test; forbidden-API scans; the
1,000-member class; the agent trace; AP0 conformance and fixture registry dumps, JVM against native image; the
synthetic module's registry dump and the differential calls over all its members, JVM against native image; the
no-module check; the extension checks and private access; the annotation checks; the phase-1 checks; concurrent first
access (phase-1 and synthetic modules); allocation; error isolation; then `verify-incremental.ps1`,
`verify-annotations-incremental.ps1` in one-shot mode, `verify-private-incremental.ps1`, `verify-abi-compat.ps1`, and the
10,000-class module.

**The final run** (`final-driver.txt`, `final-static-summary.txt`; static checks 6.8 minutes, the whole set 26.5
minutes) **[V]**:

* Phase-1 checks: 46 of 46 pass, and the result lines of the JVM and the native image are identical
  (`final-phase1-checks-jvm.txt`, `final-phase1-checks-native.txt`). Golden test: every oracle byte-identical, two runs
  of the command line byte-identical.
* Concurrent first access: 32 threads, one registry, identical descriptor instances and member lists (which now include
  inherited members) for all 51 classes of the phase-1 module and all 1,112 of the synthetic module, JVM and native image.
* Allocation: 0 bytes per call for `get`, `setAny` and `invoke` with 0, 1 and 4 arguments; `newInstance` 24 bytes, as a
  direct `new`; Graal JIT and C2.
* Differential calls over every member of the synthetic module: 1,112 classes, JVM and native image identical. Since
  milestone 3b the calls include inherited members (16,136 calls at `370611b`, 20,136 after).
* Error isolation: the corrupted `Overloads.tasty` and the class with a missing dependency are reported; the other 37
  metadata classes equal the oracle.
* Incremental scenarios: 23 of 24 pass; s4b, the stale-TASTy case of R20, fails as on `master` (D16).
* ABI compatibility with `591cabe`: (A) its ABI 2 synthetic module on this runtime gives the same call and dump lines as
  this build's module except Edge.lazily's (by-name, invocable since milestone 2); (B) this branch's ABI 3 and ABI 4
  modules are rejected by its runtime with the ABI message, the ABI 2 module is accepted and read by its codec.
* 1,000-member class: 2,740 dispatch checks, 0 failed. 10,000-class module: 10,001 classes, registry bootstrap 173 ms on
  the JVM, three descriptors with members invoked.
* Forbidden-API scan: no finding; generated code of every module has no `invokedynamic`.

**Against the run of `370611b`** (the comparison in `final-static-summary.txt`): the AP0 conformance registry digest
and the number of annotated elements of the annotation checks (77 to 106) changed because descriptors now list inherited
members; the fixture and synthetic registry dumps and the differential calls changed for the same reason and because
nested classes and enum cases are described; the phase-1 checks, golden and isolation outputs grew with the new
fixtures. Every comparison between JVM and native image is identical.

## 5. ABI and format

*Second round:* the content-dependent `abiVersion` below is superseded by Q-23: every module of this generator declares
ABI 3 and the runtime accepts exactly 3 (section 13). The `x` records and their compatibility rules are unchanged.

| Addition | Where | `abiVersion` | Format |
|---|---|---|---|
| `update`, `constructWithDefaults`, `invokeWithDefaults`, `newArray` | `ClassMetadata`, defaults that throw | unchanged | `x f`, `x u`, `x y` |
| By-name dispatch | `spi.ByNameCall`, referenced by generated code | **4** for a module with such a case | unchanged |
| Modifiers | records | unchanged | `x m` |
| Members flattened from ancestors without descriptor | records | unchanged | `x i` |
| Enum cases | `ClassMetadata.enumCase`, default that throws | unchanged | `x n` |
| Not readable properties (milestone 8) | records | unchanged | `x r` |

Rules as built (5.4): every record is an `x` extension within format 2, written only when it says something, and skipped
by a reader that does not know it, which then sees no defaults, no update, no array creation, no modifiers, flattened
members as declared ones, no enum cases and a getter where there is none (codec tests for each record **[V]**). A
module declares the lowest ABI its code needs: 4 if a dispatch case subclasses `ByNameCall`, 3 if a class delegates to a
private accessor (ADR-027), 2 otherwise. A runtime of this branch accepts 2 to 4. A new SPI method with a default changes
nothing: generated code only overrides it, and a runtime that predates it never calls it.

`newArray` rule (decision of the parent session, option a): generated for a class that is the element type of an array
in a described signature of its own module (property, parameter or result type, nested arrays included) and for a class
annotated with `@anjunar.reflection.annotation.arrays`; `ClassDescriptor.newArray` of any other class raises
`NotInvocableException` naming the directive. **Cross-module limit:** a class that appears as an array element only in
another module's signatures gets no array creation, because the case lives in the class's own metadata class, which
its own module generates; the author must annotate it. A build setting listing such classes is not trivial (it would
have to reach the generator run of the module that declares the class) and is open (section 9).

## 6. Coverage of 7.4 and 6.10

"Golden tests" here are two layers that pin each other: the generator's output for the phase-1 fixture (`ap0/phase1`,
oracle `ap0/phase1-metadata`: generated sources and the decoded model, `ap0GoldenTest`) and the checks main
`p1.checks.Phase1Checks` (46 checks, one result line each, identical on the JVM and in a native image). The fixture's
classes are in `ap0/phase1/src/main/scala/p1/Members.scala` and `Categories.scala`.

| 7.4 category | Fixture | Checks | Notes |
|---|---|---|---|
| Read-only and writable properties | `Props` (constructor `val` and `var`, `val`, `var`, `lazy val`, `def`, `def` with `name_=`), `Overloads.constant` | 40, 22 | Java bean accessors, record components and Java fields: phase 2 |
| Immutable objects | `Point`, `Pair`, `Tagged`, `Sealed`, `Catalog.Entry`, `Signal.Custom` | 1 to 4, 36, 39 | `copy` with defaults in one clause; otherwise not updatable (R110) |
| Public, protected, private | `Guarded` | 42 | Only public members are described; private access through `derives PrivateAccess` (ADR-027) is checked by `ap0/ext` **[D]** `docs/phase1/annotations-and-private-access.md`. Section 8, D9 |
| Inherited members | `Box`/`IntBox`, `Stamped`, `Version extends Ordered`, `Animal`/`Dog`, `Store`/`Names`, `Probe`, `Layered` | 32 to 35, 41, 43, 45, 46 | Declared stored, inherited resolved and cached at run time, undescribed ancestors flattened |
| Overloaded methods | `Overloads` | 18 to 20, 23 | `method(name, types)` and `resolveMethod` |
| Default parameters | `Defaults`, `Window`, `Lazy.orDefault`, `Signal.Blink` | 5 to 10, 17, 39 | Including a default that reads an earlier clause and a default of a `using` clause |
| Multiple parameter lists | `Dog.bark`, `Defaults.scaled` | 29, 6 | |
| Contextual parameters | `Dog.bark(using)`, `Defaults.contextual`, `Corners.withImplicit` | 29, 7, 26 | Passed explicitly; `implicit` clauses are passed with `using` |
| Generic methods | `Defaults.pick`, `Store.longest`, `Stamped.tagged` (flattened) | 31, 41, 43 | Invoked at the upper bounds (10.5); a generic member of an ancestor without descriptor is not invocable |
| Extension methods | `object Dog`'s `wag` | 28, 29 | Receiver is the first parameter |
| Scala objects | `Dog`, `Catalog`, `Catalog.Limits`, `Props` | 29, 37 | `ObjectDescriptor.instance` |
| Companion objects | `Dog`/`object Dog`, `Window` (none) | 30 | Compiler-generated companions not described |
| Java interoperability | — | — | Phase 2 |
| Inline methods | `Overloads.twice` | 24, 28 | Described, not invocable |
| Nested classes, enum cases | `Catalog` (and its members), `Signal`, `Planet` | 36 to 39, 43 | |
| Top-level definitions | `helper` in `Categories.scala` | 42 | Wrapper `Categories$package` not described |
| Inner classes, local and anonymous classes | `Catalog.Holder#Inner`, `Factory` | 37, 42, 43 | Not described; R104 for inner classes |

| 6.10 row (phase 1) | Fixture | Checks |
|---|---|---|
| Classes, traits, objects | throughout | 27 to 37 |
| Case classes (modifiers, `copy`-based update) | `Point`, `Pair`, `Catalog.Entry` | 1 to 4, 27, 36 |
| Enums (`cases`, `valueOf`) | `Signal`, `Planet`, `synth.edge.Color` | 38, 39 |
| Generic type parameters, bounds, variance (erased instantiation) | `Source`, `Sink`, `Store`, `Pair` | 2, 41 |
| Inheritance hierarchies (`baseType`, inherited members) | `Names`, `IntBox` | 32 to 35, 41 |
| Type aliases (dealiased) | `Person` | 42 |
| Value classes, repeated and by-name parameters (10.3) | `Meter`, `Measures`, `Lazy` | 13 to 17, 27, 44 |

## 7. Corpus run

**Libraries and why** (`ap0Corpus/corpusRun`, project `ap0/corpus`, `project/Ap0Corpus.scala`): every TASTy file of the
JAR is given to the generator as adopted types (9.1), and the generated code is compiled against the JAR.

| Library | Why | TASTy files |
|---|---|---|
| `scala-library` 3.9.0 | named by section 19 | 941 |
| `scala3-compiler_3` 3.9.0 | large, deep hierarchies, path-dependent types, inline code, capture-checking annotations; Scala 3 only | 1,148 |
| `scalatest-core_3` 3.2.20 | a widely used library outside the Scala distribution, with macros, given/implicit APIs and arity-22 families | 500 |

All three were already in the local Coursier cache; nothing new was downloaded.

**Result** (`final-corpus.txt`, generator of `fa91f86`) **[V]**:

| Library | Classes described | Generated sources | Compile | R111 (not readable) |
|---|---|---|---|---|
| scala-library | 1,537 (milestone 8: 943) | 719 | 0 errors | 0 |
| scala3-compiler | 2,786 (1,421) | 1,091 | 0 errors | 0 |
| scalatest-core | 387 (379) | 288 | 0 errors | 4 (optional dependencies not on the class path) |

The growth since milestone 8 is milestone 3: classes nested in objects and enum cases are described. The first corpus
run of milestone 8 (`e7abb67`'s generator) described 817 standard-library classes, failed to read 176 and left 520
compile errors across the three libraries; `e6cd0a5` fixed what it found (2.8). The final run after milestone 3 found
three more defects, fixed in `e81f082` and `fa91f86`: a member type naming a class that generated code cannot access
(`ArraySeq.ofBoolean.elemTag`), a flattened method overloaded with a declared generic one (`TableFor1.exists`, an
ambiguous call), and members overridden in an intermediate ancestor without descriptor flattened twice.

**Diagnostics per reason** (members outside the subset are reported, not emitted; the full list is in the evidence):

| Reason | scala-library | scala3-compiler | scalatest-core |
|---|---|---|---|
| R101 method not invocable: class type parameter is higher-kinded | 365 | | |
| R101 parameter, result or bound outside the renderable subset (all forms) | 140 | 432 | 65 |
| R101 inline method | 61 | 101 | 57 |
| R101 generic member of an ancestor without descriptor | 5 | 87 | 135 |
| R101 overloaded with a method of another owner (the call could be ambiguous) | | 6 | 28 |
| R101 experimental, compile-time-only or inaccessible definition | 1 | 3 | 8 |
| R101 context-function result, type parameters after a term clause, both bounds, intrinsics, self type | 6 | 59 | |
| R102 annotation argument outside the subset | 103 | 31 | 24 |
| R103 Java annotation not modelled | 88 | 1 | |
| R104 inner class of class instances not described | 61 | 208 | 43 |
| R105 / R110 property not writable / not updatable (type) | | 2 / 15 | |
| R109 defaults of a flattened member not filled | 1 | 11 | |
| R111 class not readable | | | 4 |
| R112 property not readable (inline, higher-kinded class, context function) | 63 | 910 | |
| R113 no class literal (F-bounded higher-kinded parameter) | 14 | | |
| R114 experimental class not described | 99 | | |

## 8. Deviations

Deviations from the architecture document (draft 0.8) or the brief, each with a proposed correction. Proposals are mine.

| | Source | What was built | Proposed correction |
|---|---|---|---|
| D1 | 5.4, 10.1: one `abiVersion` per generator | **Superseded by Q-23 (section 13): every module declares ABI 3.** Before: A module declares the lowest ABI its code needs: 4 with a by-name case, 3 with a private accessor, 2 otherwise (2.2, 5). The parent session accepted it "for now" | State the rule in 5.4: the version describes what the generated code references, not the generator; new SPI methods with defaults do not raise it |
| D2 | 7.2, 10.1: `newArray` for every class | Only for array element types of the module's own signatures and for `@arrays`; `NotInvocableException` otherwise; cross-module limit (5) | Adopt the rule and the directive in 7.2; list the cross-module limit and the missing build setting under 9.1's scope settings |
| D3 | 7.2: `companion` only | `ObjectDescriptor.companionClass` added for the other direction | Add it to 7.2 |
| D4 | 7.3: `declaringClass` | For a member flattened from an ancestor without descriptor it is the first described subclass (the ancestor has no descriptor); `isInherited` is `true` | Say so in 7.3 |
| D5 | 7.4 "Inherited members", "Default parameters" | Members flattened from ancestors without descriptor: generic ones are described with their own type parameters but not invocable; their defaults are not filled (the `DefaultArguments` macro looks up declared getters only; R109) | Either accept as phase-1 limits in 7.4, or let the macro select inherited getters and render generic signatures as seen from the subclass (open issue 3) |
| D6 | 7.4 "Inherited members": "types as seen from the descriptor's class" | Property, parameter and result types of inherited members are substituted; bounds of a method's own type parameters are not; the run-time class checked is the erasure in the declaring class | Accept; note it in 7.3 next to `tpe` |
| D7 | 7.4 | Private members of a described base class are not inherited; protected ones are, and operate through the base class's accessor | State it in 7.4 |
| D8 | 7.4 "Scala objects" | The value of an object nested in an object is not a property of the enclosing object; the nested object is its own descriptor (`nested`). `ap0/ext`'s `Ids.UserId` changed accordingly | State it in 7.4 "Nested classes" |
| D9 | 7.3 `isAccessible`, 7.5 `InaccessibleMemberException` | ADR-027 replaced metadata-only private members with the class author's accessor; no member is ever inaccessible, so the exception cannot be raised and `isAccessible` is not in the API | Remove both from 7.3 and 7.5, or keep the exception for phase 2's Java members with a note |
| D10 | 7.2 `EnumDescriptor`, `EnumCase` | 7.2 names `EnumCase[T]` without members; built: `name`, `ordinal`, `value: Option[T]`, `caseClass: Option[ClassDescriptor[?]]`; `valueOf` returns `None` for a case with parameters | Add the members to 7.2 |
| D11 | 7.1 `ofInstance` "by `value.getClass`" | For a singleton enum case (an instance of a compiler-generated subclass) it falls back to the superclass when that is a described enum | Say so in 7.1 |
| D12 | 9.4 `resolve` "names the module settings to check" | The settings of 9.1 do not exist before phase 3; the message names the plugin, the modules found and what is described | Revisit with phase 3 |
| D13 | 9.4 | `metaAnnotatedWith` and `typeInfo` are not implemented; `subtypesOf` with type arguments compares base types for equality, not conformance (as in AP0) | Open issue 1 |
| D14 | 7.2 | Not built: `fields`, `sealedChildren`, `proxyShape`, `TraitDescriptor`, `Property.constructorParameter`, `typed[W]` (7.6) | Assign them to phases in 18 |
| D15 | Brief: "verification after every milestone" | Every commit had the JVM checks green; the full run with native images and incremental scenarios ran at the baseline, after milestones 1, 10 and 3e, and at the end (section 4). The run after milestone 10 found two defects that had passed the JVM checks: the differential calls differed between JVM and native image since milestone 2 (a `null` by-name argument; the JVM's helpful `NullPointerException` message), and the ABI script failed in scenario B (a PowerShell array of one line unwrapped to a string) and in its expected-difference filter. Both are test-harness defects, fixed in `d08ac9f` and `4ba6287` | Run the full verification after each milestone that changes generated code, as the brief asked |
| D17 | 7.4 "Overloaded methods", 10.3 | A flattened method overloaded with a method of another owner that has as many parameters in its first clause is described but not invocable, because the dispatch call passes no type arguments and can be ambiguous (scalatest's `TableFor1.exists`). The rule is conservative: it also refuses overloads the compiler would resolve | Dispatch flattened members through an ascription to the declaring ancestor (`(t: Ancestor[...]).name(...)`), which selects among that ancestor's overloads only; or keep the rule and say so in 7.4 |
| D18 | 6.6, 13.1 | A member whose type names a class that generated code in the described class's package cannot access (private, protected, or qualified-private elsewhere) is described but not readable or invocable; its class token is `Object` (`ArraySeq.ofBoolean.elemTag: ClassTag.Boolean.type`). A getter would not need the type, so the rule is stricter than necessary for properties | Accept; a later refinement can keep such getters readable |
| D16 | R4, R20 | With error isolation, a stale TASTy file (incremental scenario s4b, the known failure of R20) is now reported as R111 and its class skipped, where it used to stop the generator; the incremental build still differs from a clean one | Keep s4b as the known failure; R20's fix is still open |

## 9. Open issues

1. **Registry queries.** `metaAnnotatedWith` and `typeInfo` (9.4) and conformance-based `subtypesOf[Repository[User]]`
   are not implemented. What it would take: a meta-annotation closure over the index's annotation classes (built at
   assembly, like the effective-annotation index), a `TypeInfo` for opaque types and aliases (phase 4 material), and the
   subtype test of 6.8 for the filter.
2. **CI not run.** The workflow (section 10) was changed and never run on GitHub; neither the Linux fix nor the Windows
   one-shot mode is verified there. The Next release of Scala was not built.
3. **Flattened members.** Generic members and defaults of ancestors without descriptor (D5). What it would take: the
   macro `DefaultArguments.get` selecting a getter among the receiver's members, not only its declarations, and the
   generator rendering a generic member's signature as seen from the subclass (the type parameters are already kept).
   Both enlarge the generated code of classes that extend large library traits; measure on the corpus first.
4. **`newArray` across modules.** A build setting naming classes that need array creation although no signature of
   their module uses them as an element type, read by the generator of the declaring module (D2).
5. **Class file per class.** Still above 3 KB (section 3); `docs/phase1/spi-finalisation.md` proposed re-basing the
   budget **[D]**.
6. **R20, scenario s4b.** Stale TASTy after an incremental build (D16).
7. **API members of 7.2 not built** (D14).
8. **Large library traits.** Flattening copies every public member of an undescribed ancestor into each first described
   subclass. The corpus shows the cost: scalatest-core, whose `TableFor1` to `TableFor22` extend the standard library's
   collections, went from 465,360 bytes of encoded specifications for 379 classes (milestone 8) to 1,512,666 bytes for
   387 classes (`m8-corpus-final-run.txt`, `final-corpus.txt`) **[V]**, most of it flattened collection members **[A]**.
   What it would take: describe such ancestors once as skeleton types (9.1) and resolve their members like those of
   described bases, instead of copying them into every subclass; measure native growth on such a module first.

## 10. Continuous integration

*Second round:* `master` fixed both findings below in PR #1 (run 46812879857, green on Linux and Windows), with
`scripts/SbtClient.ps1` and `-Batch`; the merge keeps that mechanism and drops this branch's `1e22182` and
`scripts/sbt-call.ps1` (section 13).

**The run this work started from** (run 46784417140, `master` at `421bbd9`, read with `gh`, `ci-run-46784417140.txt`) **[V]**:

* Linux: every step green up to "Private access - incremental scenarios and stale pairs", which failed:
  `VirtusLab/scala-cli-setup@v1` points `JAVA_HOME` at a Temurin JDK 17 for later steps, and the fresh sbt server of that
  step cannot compile `project/ClassFileReferences.java` (`java.lang.classfile` needs JDK 24 or later). The JDK 17 in
  `JAVA_HOME` is in the log excerpt of the evidence file; the compile error itself was read in the step's uploaded
  report (`pa-00-baseline.txt` of the artifact `check-reports-ubuntu-latest`) and is not kept here. Fix `1e22182`: the
  step sets `JAVA_HOME` to the GraalVM, and the stale-pair run prefers `JAVA_HOME`'s `java`.
* Windows: steps 7 to 17 green; step 18 ("Effective annotations - incremental scenarios across modules") started and
  did not finish; the job was cancelled after 69 minutes. The first `sbt --client` call of
  `verify-annotations-incremental.ps1` never returned on GitHub's Windows runner (the same script takes about a minute
  on Linux). Fix in `370611b`: `scripts/sbt-call.ps1` turns every sbt call of the scenario scripts into a one-shot
  `sbt --server -batch` when `SCALA_EE_SBT_ONESHOT=true`, which the workflow sets on Windows; every PowerShell step got a
  30-minute timeout. Locally, the one-shot mode passes the annotation scenarios (`final-annotations-oneshot.txt`)
  **[V]**; on GitHub it is **[A]**.

**Changes** (`370611b`): steps for the phase-1 checks, concurrent first access, the allocation test, error isolation,
`scripts/verify-incremental.ps1` (exit code 1 for a failure other than the known s4b) and
`scripts/verify-abi-compat.ps1` (checkout with `fetch-depth: 0` for `591cabe`), all before `scala-cli-setup` changes
`JAVA_HOME`; a second Linux job for the 10,000-class module and the corpus run. `scripts/verify-static.ps1`, the local
equivalent, runs the same checks. Nothing was pushed, so none of this ran on GitHub.

## 11. Commits

In order, on `claude/phase1-completion-070ade` from `421bbd9`:

| Commit | Milestone |
|---|---|
| `c09303d` | 1: `update`, `constructWithDefaults`, `invokeWithDefaults`, `newArray` |
| `1e22182` | CI: the GraalVM stays `JAVA_HOME` for the private-access scenarios |
| `d3500e8` | 2: by-name parameters through `ByNameCall` |
| `9eaef87` | The golden oracle `ap0/phase1-metadata` stays LF |
| `000941b` | 4: `resolveMethod`, the error model |
| `78494dc` | 2, correction: ABI 4 for modules with a by-name case |
| `317df89` | Unit tests: ABI range 2 to 4; deterministic registry queries (5) |
| `a639e3b` | 1, correction: `newArray` only where needed |
| `81a1f6b` | 6: the 1,000-member class splits `update` and `invokeWithDefaults` into ranges |
| `b869867` | 7: error isolation (R4) |
| `759f938` | 5: concurrent first access, ABI compatibility script |
| `e7abb67` | 9: allocation test (and the corpus project of 8) |
| `e6cd0a5` | 8: corpus run and the generator fixes it found |
| `370611b` | 10: CI |
| `d5997e1` | 3a: modifiers, parameter lists, type parameters, invocability, companions |
| `d08ac9f` | 3b: inherited members (and the differential-call harness fix) |
| `4ba6287` | 3c: classes nested in objects (and the ABI script fixes) |
| `61e70a0` | 3d: enum cases |
| `2e28ace` | 3e: coverage of 7.4 and 6.10 |
| `338e73a` | 3e, addition: repeated parameters and a value class |
| `e81f082` | 3, correction: two generator defects the final corpus run found |
| `fa91f86` | 3b, correction: an override in an intermediate ancestor hides the flattened member |
| `bb553fc` | This report and its evidence |
| `0db0158` | Second round: merge of `master` (6a49d3c, PR #1) |
| `7d958ce` | Second round: Q-23, every module declares ABI 3 |
| `1a8036d` | Second round: the ABI script's argument-file escaping restored |
| the commit that adds section 13 | Second round: section 13 and its evidence |

## 12. How to reproduce

From PowerShell (the sbt thin client does not work from Git Bash on this machine), in a checkout of the branch:

```powershell
scripts/verify-static.ps1 -Evidence <dir> -FreshCache
```

```powershell
scripts/verify-incremental.ps1 -FreshCache -Batch -Evidence <dir>
```

```powershell
scripts/verify-annotations-incremental.ps1 -Batch -Evidence <dir>
```

```powershell
scripts/verify-private-incremental.ps1 -Batch -Evidence <dir>
```

```powershell
scripts/verify-abi-compat.ps1 -Batch -Evidence <dir>
```

`-Batch` (since the merge of `master`, section 13) runs every sbt call as one `sbt --server -batch` process, as CI does;
without it the scripts use the thin client against one server.

```powershell
sbt --client "ap0LargeModule/largeCheck; ap0LargeClass/largeCheck; ap0Corpus/corpusRun"
```

```powershell
scripts/measure-phase1.ps1 -Tag final -Root <snapshot> -Parts clean,edit,static,native -Evidence <dir>
```

The worst-case native measurement applies `completion-evidence/worst-case-synth-main.patch.txt` to a snapshot first.
The final runs used detached worktrees of the commit measured, so that work could continue in this one.

## 13. Second round (2026-12-02): merge of `master`, Q-23, Q-26

The parent session passed on three decisions the owner took on 2026-12-02, with the instruction to apply them here, not
to push and not to merge into `master`.

**Merge of `master` (`0db0158`, a merge commit).** `master` was `6a49d3c`: PR #1 (`claude/ci-scenario-steps`), green on
Linux and Windows in run 46812879857. It points `JAVA_HOME` and `PATH` back at GraalVM after the scala-cli setup, runs
the two scenario scripts with `-Batch` (one `sbt --server -batch` process per call through the new
`scripts/SbtClient.ps1`, a time limit per call, the exit code as the verdict) and raises the job limit. It overlapped
with this branch in `.github/workflows/ci.yml` and the two scenario scripts. Resolved toward `master`'s mechanism:

* The scenario scripts are `master`'s. Dropped from this branch: the step-level `JAVA_HOME` and the stale-pair run's
  preference for `JAVA_HOME` (`1e22182`), which duplicated `master`'s fix, and the one-shot switch
  `scripts/sbt-call.ps1` with `SCALA_EE_SBT_ONESHOT` (`370611b`), which duplicated `-Batch`.
* This branch's other scripts take `-Batch` the same way: `verify-incremental.ps1` (through `sbtc.ps1`, which now calls
  `Invoke-SbtCommands`) and `verify-abi-compat.ps1`. This also removes, from them, the Linux defect PR #1 describes (a
  filter that dropped every line ending in the escape sequence `ESC[0J`).
* Workflow: `master`'s checks job with this branch's phase-1 steps (phase-1 checks, concurrency, allocation as the CI
  gate of Q-14, isolation), limit 130 minutes (`master`: 120; the three phase-1 native images add about ten); the
  incremental scenarios and the ABI run moved into a new job `scenarios` (Linux and Windows, `-Batch`, 60 and 40 minutes
  per step), so that they run beside the checks job instead of lengthening it; the `size-and-corpus` job unchanged.

**Q-23: one ABI version per generator release (`7d958ce`).** Every module this generator emits declares ABI 3
(`spi.Abi.Version`); the runtime accepts exactly 3 until 1.0 (`RegistryAssembly.MinAbi = MaxAbi = Abi.Version`). A
module of another version is rejected at start-up with the existing message, which names the module and the supported
range ("was generated for ABI 2; this runtime supports ABI 3 to 3"). The rule of milestone 2 (D1: 2, 3 or 4 by content)
and the constants `Abi.WithoutPrivateAccess`, `PrivateAccess` and `ByName` are gone; the oracles changed only in the
ABI number of every generated file's header and module class. `scripts/verify-abi-compat.ps1` now checks: (A1) this
runtime accepts this build's synthetic module as ABI 3, (A2) it rejects the ABI 2 synthetic module of `591cabe` with
that message, (B) the runtime of `591cabe` rejects this build's ext, phase-1 and domain modules, all ABI 3, with its
message ("supports ABI 2 to 2"). The comparison of call and dump lines over the old module is gone: the old module no
longer runs on this runtime.

**Q-26: `Member.isAccessible`.** It is not in the API or the code (D9 noted that the exception that went with it cannot
be raised); nothing to drop.

**Verification** (a detached worktree of `7d958ce`, fresh caches; `round2-driver.txt`) **[V]**:

| Run | Result | Evidence |
|---|---|---|
| Static checks (`verify-static.ps1`): unit tests, golden test, scans, agent trace, conformance and registry dumps JVM against native image, differential calls, no-module, extension and annotation checks, phase-1 checks, concurrency, allocation, isolation | all 16 steps pass, JVM and native image identical; against the final run of `fa91f86` only the ABI number of the modules changed (2 or 4 to 3) and timings | `round2-static-summary.txt` |
| `verify-annotations-incremental.ps1 -Batch` | 5 of 5 pass; sources, generated and compiled files and views restored | `round2-annotations-batch.txt` |
| `verify-private-incremental.ps1 -Batch` | p1, p2, s1, s2 pass | `round2-private-batch.txt` |
| `verify-incremental.ps1 -FreshCache -Batch` | 23 of 24 pass; s4b, the known stale-TASTy case of R20, fails as before (48 `sbt --server -batch` processes, 8 minutes) | `round2-incremental-batch.txt` |
| `verify-abi-compat.ps1 -Batch` | on `7d958ce` all five checks failed: rewriting the script had dropped one backslash of the escaping of the Java argument files, so java found no main class; fixed in `1a8036d`, after which A1, A2 and B (ext, phase-1, domain) pass | `round2-abi-compat-7d958ce-failed.txt`, `round2-abi-compat-summary.txt` |

`1a8036d` changes only the script, so the other runs stand for it. I amended that fix commit once, a minute after
making it and before anything else, to include a second line with the same lost backslash (the jar-name pattern); no
other commit was rewritten. Nothing was pushed or merged.

**Effect on the rest of this report.** D1 and the ABI column of section 5 describe the rule of milestone 2, now
superseded; section 10's two fixes are superseded by `master`'s; the budgets (section 3) are unaffected, since a module's
ABI number is one integer literal. Section 4's runs were made before this round.
