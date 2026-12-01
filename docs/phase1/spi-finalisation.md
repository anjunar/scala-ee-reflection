# Phase 1: the SPI shape finalised, and a cheap descriptor layer

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | The five SPI changes the platforms spike recommends (`docs/platforms/spike.md` 1, 7), decided or built before the SPI is frozen; the per-call cost of the descriptor layer above the SPI (open issue 2 of `docs/ap0r/prototype.md`); both execution backends measured again at the API level; invocation budgets for 14.4 (Q-14) |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0, JMH 1.37 (sbt-jmh 0.4.8) |
| Branch | `claude/phase1-spi-a024f8`, cut from `master` at `9c8d640`; commits in section 14 |
| Status | Milestones 1 to 6 done and verified on Windows, JVM and native image, both backends; milestone 3 corrected twice (section 4). Milestone 7 described, not built (section 9). CI workflow extended, not run (not pushed). |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report of
this repository (named); **[A]** assumed. Evidence is in [`docs/phase1/spi-evidence/`](spi-evidence/) (`README.txt` lists
every file). `docs/ARCHITECTURE.md`, `docs/ap0/**`, `docs/ap0r/**`, `docs/phase1/abi2.md` and its evidence,
`docs/platforms/**` and `spikes/**` were not changed; nothing was pushed or merged; `publishLocal` was not run.

## 1. Result

| Milestone | What changed | Numbers | `abiVersion` |
|---|---|---|---|
| **1. Discovery seam** | `anjunar.reflection.internal.Discovery` (the JVM's variant in `src/main/scalajvm`) is the only `ServiceLoader` caller of api and runtime; the dynamic backend's module lookup is behind it. `spi.ModuleList` (fixed name `anjunar.reflection.generated.Modules`, generated once per linked program, never in a library JAR), `spi.ReflectivelyInstantiable` | Behaviour identical to `master` for both backends, JVM and native image: every result file of the differential run **[V]** | 2 (additive) |
| **2. `Type.Constant` with a kind** | `Constant(value, kind: ConstantKind)`; equality, interning, `show`, canonical key, codec, macro and both generators decide by kind | One registry-dump line changes (`Constant(10)` → `Constant(10,Int)`); golden files unchanged; P14 to P20 of the spike checked on the JVM by a unit test **[V]**, on Scala.js **[A]** | 2 (public API change, format unchanged) |
| **3. Dispatch on `AnyRef`** | `ClassMetadata` without type parameter; targets `AnyRef`, results `Any`; no bridges. The form of the cast corrected twice: a shared `val t` broke incremental scenario s5a, a cast per case cost native size; final: shared `val t` with the `match` ascribed | Class file per class **4,903 → 4,345 bytes (−11.4 %)**; native growth per class 11,964 bytes (budget 12 KB; `master` 11,754); with the same runtime the generated form adds 30 bytes per class over `master`'s (bridges gone, dispatch code a little larger); generated code binary compatible with `master`'s runtime and the other way round; incremental scenarios as on `master` **[V]** | 2 (binary compatible) |
| **4. One dispatch method** | Prototype with an operation code, measured in six variants | Class file −1.3 to −1.9 %, typer −2.3 to +1.3 % (all forms within 9 %): **not adopted**, separate methods stay **[V]** | — |
| **5. Descriptor layer** | Precomputed checks per member, no text unless an exception is thrown, no copy of a varargs array, no state reads on the call path; error model and validation of draft 0.7 unchanged | Through the public API **0.5 to 7.5 ns above the SPI on HotSpot** (5.9 ns at most in a quieter sitting; target 30 ns; `master`: 9 to 390 ns), at most 5.2 ns in the native image; the layer allocates nothing (`master`: 40 to 1,056 bytes per call); every message identical **[V]** | 2 (runtime only) |
| **6. Measurements** | Both backends at the API level, `master` and final, HotSpot (Graal JIT, C2) and native image, persistence workload (a) | Static against dynamic through the API: **3.00× (Graal), 2.27× (C2), 2.00× (native image)**, medians over seven workloads (a second sitting: 2.96, 2.63, 1.76; prototype: 1.03 and 1.10); hydration of a row 6.8 ns static, 9.4 ns dynamic (`master`: 344 ns) **[V]** | — |
| **7. Platform guard** (optional) | Not built: a compile-only check cannot catch JVM-only APIs (Scala.js and Scala Native compile against the JDK's classes); a link check is what guards. Described in section 9 | — | — |

**Verdict.** The SPI shape for phase 1 is settled and stays ABI 2: the discovery seam and the module list are in place for Scala.js and Scala Native, constant types carry their kind (verified on the JVM; on Scala.js assumed), the dispatch contract has no bridges, and one dispatch method per class is not worth an ABI change. The descriptor layer no longer hides the backends: a call through the public API now costs a few nanoseconds above the generated dispatcher and allocates nothing of its own, so the API-level comparison the owner wants is possible, and it shows the static backend 2.3 to 3.0 times as fast as the reflective one on HotSpot and 1.8 to 2.0 times in the native image. Of the budgets of 14.4, the class-file budget (3 KB) stays missed (4.3 KB) and the native budget (12 KB per class) is met narrowly (11,964 bytes). *My recommendations, kept apart from the facts:* freeze the SPI as it is now; adopt the invocation budgets of section 8; re-base the class-file budget on the measured 4.3 to 4.5 KB; build the link check of section 9 with phase 3's plugin work.

The other sections: what changed per milestone (2 to 6), the API-level comparison of both backends (7), proposed
invocation budgets (8), the platform guard (9), platform semantics for the architecture document (10), the ABI version
(11), deviations (12), open issues (13), method and reproduction (14).

## 2. Milestone 1: discovery seam

**What changed** (commit `7edf4cf`) **[V]**:

| Piece | Where | What |
|---|---|---|
| `Discovery` | `reflection-api/src/main/scalajvm/anjunar/reflection/internal/Discovery.scala` | `private[reflection] object`, the only code in `reflection-api` and `reflection-runtime` that calls `java.util.ServiceLoader`: `reflectionProviders()` (the runtime) and `metadataModules()` (every `MetadataModule` provider, then the modules of every `MetadataModuleSource` provider; both anchors skipped by type name without being instantiated). The JVM's file, also used by the native image; Scala.js and Scala Native would add their own file in `src/main/scalajs` and `src/main/scalanative` (the spike's port has both) |
| `spi.ModuleList` | `reflection-api/src/main/scala/anjunar/reflection/spi/ModuleList.scala` | `abstract class ModuleList extends ReflectivelyInstantiable { def modules: Array[MetadataModule] }`, `ModuleList.ClassName = "anjunar.reflection.generated.Modules"`. Its Scaladoc states the rule: **generated once per linked program, never in a library JAR**, with the shape of the generated class. Nothing generates it yet (phase 3); the JVM does not use it |
| `spi.ReflectivelyInstantiable` | `reflection-api/src/main/scalajvm/.../spi/ReflectivelyInstantiable.scala` | A plain marker trait on the JVM. On Scala.js and Scala Native it carries `@EnableReflectiveInstantiation`, which concrete subclasses inherit. `ReflectionProvider` and `ModuleList` extend it |
| Callers | `Reflection.scala` (`ProviderHolder`), `RuntimeProvider.scala` (`RegistryAssembly.assemble()`) | Call `Discovery`; their checks (no provider, two providers, ABI range, duplicate ids, sorting) are unchanged |
| Build | `build.sbt`, `frameworkSettings` | `src/main/scalajvm` is a source directory of the framework modules (the directory sbt's `projectMatrix` uses for its JVM row) |

**"The dynamic backend's resource discovery behind `Discovery`."** The runtime used to look up `MetadataModuleSource`
providers itself; that lookup is now inside `Discovery.metadataModules()`, so the dynamic backend's discovery is reached
only through the seam. The resource reading itself (`ClassLoader.getResources("META-INF/scala-ee-reflection/modules")`
and the per-slot resources) stays in `reflection-backend-dynamic`: `reflection-api` must not do I/O (5.1) and the
forbidden-API scan allows `getResources` only in the dynamic backend's module (deviation R1 of the prototype). A
platform without the dynamic backend (Scala.js, Scala Native) has no such provider type to look up. **[V]** for the
code; the reading of the brief is mine.

**Behaviour unchanged** **[V]** (`m1-differential.txt`): `scripts/differential-ap0r.ps1` on a detached snapshot of
`master` plus this change, compared file by file with the same script on a detached snapshot of `master`: the
conformance lines (JVM and native image, both backends), the fixture registry dumps (162 lines, JVM and native), the
synthetic registry dumps (61,371 lines, JVM and native), the differential calls (17,249 lines, JVM and native), the
extension checks (static, dynamic, dynamic with the opt-in; JVM and native), the agent trace's recorded metadata, the
no-module check and the golden test are identical. What differs: timings; the forbidden-API scan counts five more
classes in `reflection-api` and names `anjunar/reflection/internal/Discovery$` as the one user of `ServiceLoader`
(before: `ProviderHolder$` and `RegistryAssembly$`). The static conformance executable grew from 16,007,168 to
16,072,704 bytes, exactly 64 KiB; that this is the granularity of the executable's sections rather than code is **[A]**.

**ABI:** additive (one new SPI class, one new supertype of `ReflectionProvider`, which generated code does not extend).
`abiVersion` stays 2.

## 3. Milestone 2: `Type.Constant` with an explicit kind

**What changed** **[V]**:

| Where | Before | After |
|---|---|---|
| Model (`Type.scala`) | `Constant(value: Boolean \| Byte \| … \| String)` | `Constant(value: …, kind: ConstantKind)`; `enum ConstantKind { Boolean, Byte, Short, Char, Int, Long, Float, Double, String }`; `Type.constant(v)` overloaded per kind, so the kind comes from the static type of the argument, which every platform resolves at compile time |
| Equality, interning | element-wise `Objects.equals` of the boxed value | the same, now over value and kind: constants of different kinds are different types even where the values compare equal (Scala.js) |
| `show`, canonical key | chosen by the run-time class of the boxed value (`Float` first) | chosen by the kind. Texts are the JVM's of draft 0.7 for every kind (`1`, `1L`, `1.0`, `1.0f`, `'a'`, `"a"`, `true`); an integral floating text gets `.0` where the platform printed it without a decimal point (Scala.js prints `1.0` as `1`); in the canonical key `Byte` and `Short` constants get a `:byte`/`:short` suffix, so that the order of unions (6.6 rule 3) is total |
| Codec (`SpecCodec`) | the writer picked the tag (`K i`, `K d`, …) by matching the boxed class | the tag is the kind; the reader passes the kind it read to `TypeFactory.constant(value, kind)`. The text format is unchanged |
| `TypeConversion` (macro and generator) | matched `Constant.value` by class | matches the compiler's constant tags (`IntConstant`, `DoubleConstant`, …) |
| `TypeToken` macro | `Type.Constant(<literal>)` | `Type.constant(<typed literal>)`, so the expansion carries the kind in its static types |
| Generator (`Renderer`, `JvmModel`) | literal type and class token by boxed class | by kind; `Byte` and `Short` constants still have no literal syntax and do not render |

**Both backends:** the dynamic backend has no code of its own for constant types; its generator's `JvmModel` uses the
kind. **Golden files:** unchanged. The golden model prints the canonical key, whose texts did not change for any kind
with literal syntax, and the codec's text is unchanged; the oracle therefore needs no update. The new unit test
`constant types carry their kind` in `SpecCodecSuite` is the oracle for the kinds: it builds the seven constants of the
spike's probe P14 and checks their kinds, texts, canonical keys, the seven `K` records of P18, the decoded model and the
seven interned instances of P19/P20b, and that a constant whose value is boxed as another kind's class fails on the
JVM (`ClassCastException`) instead of being silently reinterpreted **[V]**.

**Effect on the outputs** **[V]** (`m2-m3-differential.txt`): exactly one line of the synthetic registry dump differs,
on the JVM and in the native image, because the dump prints `Type.toString`:

```text
< property synth/edge/Limits.Max. … tpe=Constant(10) … toString=property synth.edge.Limits.Max: 10 lookup=true
> property synth/edge/Limits.Max. … tpe=Constant(10,Int) … toString=property synth.edge.Limits.Max: 10 lookup=true
```

This is the line the spike found printed as `10f` on Scala.js. Not verified here: the behaviour on Scala.js and Scala
Native (milestone 7 describes what it would take); that the change fixes P14 to P20 there is **[A]**, from the cause the
spike identified (the kind came from the boxed value).

**ABI:** the public `Type` model changes (a breaking change of the public API before 1.0, as the spike proposed); the
encoded format and the dispatch contract do not. `abiVersion` stays 2.

## 4. Milestone 3: dispatch on `AnyRef` without bridges

**What changed** **[V]**: `ClassMetadata` lost its type parameter: `construct(index, args): Any`,
`get(index, target: AnyRef): Any`, `set(index, target: AnyRef, value: Any): Unit`,
`invoke(index, target: AnyRef, args: Array[Any]): Any`, `instance: Any`; `MetadataModule.load` returns `ClassMetadata`.
The signatures no longer mention the described class, so the compiler generates no bridges. Generated cases cast the
target to the described type (the class applied to the upper bounds of its type parameters, or `O.type`); the runtime, the
dynamic backend, the hand-written test metadata and the golden oracle follow. Why `Any` for results and `AnyRef` for
targets: a target is always a reference (the runtime has checked that it is a non-null instance of the described class);
a result may be a value class, which conforms to `Any` but not to `AnyRef`.

**The form of the cast, corrected twice** **[V]** (`m3-correction-s5a.txt`, `m3-native-variants.txt`).

1. *`a442952`* cast once per method, `val t = target.asInstanceOf[User]`, followed by the `match` over `t.name`, `t.tags`,
   … It passed every check of the differential run, but scenario s5a of 14.3 (`scripts/verify-incremental.ps1`) failed on
   the snapshot of milestone 5: introducing `type Tags = Map[…]` for `User.tags` leaves the generated source unchanged, so
   Zinc does not recompile `User$$Reflection`, but a clean build writes a different `User$$Reflection.tasty` (and with it a
   different TASTY attribute in the otherwise identical class file); the clean TASTy names `Tags` and `Aliases$package`. A
   scratch experiment with six forms of the same dispatcher isolates the cause: the alias lands in the TASTy only when the
   `match` is the last expression of a block that declares the local `t`. Typing that block avoids the local in the
   block's type and widens the cases' paths `t.tags` to the declared type, the alias. `master`'s form passed because its
   target was a method parameter. Two forms avoid it: the `match` ascribed to the result type, or a cast in every case.
2. *`e1507f7`* adopted a cast in every case (`target.asInstanceOf[User].tags`), the smallest class file of the
   four-method forms (4,289 bytes per class) and no slower to type (section 5). s5a passed again.
3. *`fb1fae9`* adopts the ascribed `match` instead (`val t = …; ((index: @switch) match { … }): Any`), after the native-image
   measurement of milestone 6 showed what a cast in every case costs there: about 180 bytes of machine code per
   described class, which put the image's growth per class above the budget of 14.4 (12 KB). Native executables of
   `synth.Main` with each generated form and otherwise identical class paths:

| Generated form (synthetic module) | Executable | Growth per described class | Code area | Class file per class |
|---|---|---|---|---|
| `master` (`ClassMetadata[T]`, bridges) | 27,529,216 B | 11,915 B | 13.97 MiB | 4,903 B |
| `a442952` (shared `val t`) | 27,566,080 B | 11,949 B | 14.09 MiB | 4,345 B |
| `e1507f7` (a cast in every case) | 27,762,688 B | **12,125 B** | 14.21 MiB | 4,289 B |
| **final, `fb1fae9` (shared `val t`, `match` ascribed)** | **27,561,984 B** | **11,945 B** | 14.08 MiB | **4,345 B** |

   (Runtime, API and application classes of the final state in all four; `master`'s generated classes run with them,
   `m3-abi-compat.txt`.) The final form has `a442952`'s class files byte for byte in size and its native size, and the
   incremental behaviour of `master` (`final2-incremental-summary.txt`: every scenario but the known s4b). Removing the
   bridges does not shrink the native image: the bridges disappear (998 fewer compilation units) but the dispatch methods'
   code grows by about as much (+0.1 MiB code area). Against `master`'s own runtime the growth per class was 11,754 bytes
   (`docs/ap0r/prototype.md` 5.3); the 161 bytes between that and the 11,915 above come from this branch's runtime code,
   which only a program with metadata reaches **[A]** for the attribution, the sizes **[V]**.

**Generated class file per class** (synthetic module, 1,112 metadata classes, module class excluded;
`scripts/ClassFileSizes.java`) **[V]** (`m3-class-file-sizes.txt`, `m4-class-file-sizes.txt`):

| Bytes per class | `master` (`ClassMetadata[T]`) | **Final (= `a442952`'s form, ascribed)** | Final against `master` |
|---|---|---|---|
| **total** | **4,903** | **4,345** | **−558 (−11.4 %)** |
| bridge methods | 413 | 0 | −413 |
| constant pool without the specification | 2,310 | 2,086 | −224 |
| bytecode (the casts) | 503 | 526 | +23 |
| local variable tables, line numbers, stack maps | 241 + 165 + 112 | 269 + 176 + 121 | +48 (the local `t`) |
| specification (largest string constant) | 947 | 947 | 0 |
| with the module class, per described class | 5,036 | 4,478 | −558 (−11.1 %) |
| generated source lines per class | 44.1 | 49.7 | +5.6 (`val t` and the ascription; budget 60) |

References from generated classes to other classes and members, as the forbidden-API scan counts them: 143,783 on
`master`, 111,224 with the shared `val t` (−22.6 %) **[V]** (`m2-m3-differential.txt`). The budget of 14.4 (3 KB per
class) stays out of reach, as `docs/phase1/abi2.md` 7.1 predicted.

**Binary compatibility within ABI 2** **[V]** (`m3-abi-compat.txt`): every dispatch method keeps its JVM descriptor
(`get(ILjava/lang/Object;)Ljava/lang/Object;`, `construct(I[Ljava/lang/Object;)Ljava/lang/Object;`, …). Run on the JVM
in all four combinations of {`master`'s generated classes, milestone 3's} × {`master`'s api, runtime and application
classes, milestone 3's}: the synthetic registry dump (61,371 lines) and the 17,249 differential calls (every
constructor, getter, setter and method through the public API) are identical for both generated forms under each
runtime; between the runtimes only milestone 2's one line differs. Classes generated against the generic form override
the new methods through their bridges, and the other way round. `abiVersion` stays 2. (Run with `a442952`'s form; the final form differs from it only by the
ascription, which changes no method descriptor and leaves the class files of the same total size **[V]**.)

**Behaviour unchanged** **[V]**: the differential runs of milestones 2 and 3 and of the final state equal `master`'s
results apart from milestone 2's one line (`m2-m3-differential.txt`, `final-differential.txt`, `final2-differential.txt`); the
size-limit check of a
class with 1,000 members (all dispatch methods split into ranges) passes with 2,334 dispatch checks (`m3-large-class.txt`,
and again on the final state); CI runs it from now on.

## 5. Milestone 4: one dispatch method with an operation code — not adopted

**Prototype** **[V]** (`m4-prototype-diff.txt`): `dispatch(op, index, target: AnyRef, value: Any, args: Array[Any]): Any`
in place of `construct`, `get`, `set` and `invoke` (op 0 to 3; `annotationInstance` stays separate). Each operation is an
inner `@switch` on the index; above 64 cases an operation's branch switches on the range and calls private range
methods, as with separate methods (the range splitting of 10.7 kept). `set` gets its value as a parameter rather than in
`args`, so that the runtime would not allocate a one-element array per `set`. Built on milestone 3 in a scratch
worktree, in the same cast forms as the separate methods (shared `val t`, ascribed, cast per case); only the generated
code and its compilation were needed for the two measures, so the runtime was not adapted.

**Method of the typer measurement** (deviation B4): the second pass alone, outside sbt — the Scala 3.9.0 compiler on the
1,013 generated sources of each variant, with the class path the second pass uses, in one JVM with `-Yprofile-enabled`
(`scripts/SecondPassProfile.java`). Sittings a and b ran one JVM per variant (6 runs, the first discarded); the machine
was disturbed in sitting a (CPU load 60 to 76 % from another project's builds before two of the variants). Sitting c
compiled all six variants interleaved, round by round in one JVM, 8 rounds with the first discarded, so that a
disturbance falls on all variants alike; CPU load 0 % before and 2 % after. **Sitting c is the basis of the decision.**
Absolute times are lower than `abi2.md` 7.2's 10.5 s of typer in sbt's server: the compiler here is warmer and sbt's
incremental-compiler phases are absent; the comparison between variants does not depend on that.

**Results** (synthetic module, 1,112 described classes) **[V]** (`m4-class-file-sizes.txt`,
`m4-second-pass-c-interleaved.txt`; typer wall time, median of 7 rounds with range, ms):

| Variant | Class file per class | Typer (sitting c) | All compiler phases (sitting c) |
|---|---|---|---|
| `master`: `ClassMetadata[T]`, bridges | 4,903 B | 2,287 (2,127 to 2,714) | 4,173 |
| four methods, shared `val t` (`a442952`) | 4,345 B | 2,502 (2,193 to 2,905) | 4,180 |
| **four methods, match ascribed (final)** | **4,345 B** | **2,427 (2,160 to 2,837)** | **4,110** |
| four methods, cast per case (`e1507f7`) | 4,289 B | 2,293 (2,123 to 2,633) | 4,024 |
| one method, ascribed | 4,264 B | 2,371 (1,973 to 2,685) | 4,023 |
| one method, cast per case | 4,232 B | 2,323 (2,138 to 2,432) | 4,045 |
| **one method against four, same cast form** | **−1.3 % (per case), −1.9 % (ascribed)** | **+1.3 % (per case), −2.3 % (ascribed)** | +0.5 %, −2.1 % |

Sittings a and b (`m4-second-pass-a-*.txt`, `-b-*.txt`) agree within their noise: in b the six medians lie between
2,589 and 4,203 ms with overlapping ranges.

**Decision: keep separate methods.** The brief's rule adopts one method only if it saves at least 10 % on one of the two
measures without costing the other; it saves 1.3 to 1.9 % of the class file, and its typer time is within the noise of
the four-method forms (−2.3 to +1.3 %). What one method saves in method headers and parameter tables (−173 bytes per
class), its nested switches spend on stack-map frames (+109 bytes). Separate methods also keep three properties one
method would lose: the ABI stays 2 (a single entry point is a new contract that an older runtime does not call, section
11); `get` and `set` stay small, separately inlinable bodies; and a value-class target is never cast before the
operation is known (a shared cast would unbox `null` for `construct` of a described value class). No variant changes
the second pass measurably: the typer medians of all six forms lie within 9 % of each other, and the removal of the
bridges (milestone 3) does not show in typer time either, as expected, since bridges are made after typing.

## 6. Milestone 5: the descriptor layer

**What cost the time** (draft 0.7 and `master`, `reflection-runtime/.../Descriptors.scala`) **[V]** by reading the code;
the amounts are the prototype's measurements (`docs/ap0r/prototype.md` 5.5) **[D]**:

| Per call | `Method.invoke` | `Constructor.newInstance` | `Property.get` / `setAny` |
|---|---|---|---|
| the member's signature text (`Owner.name(p: T, …)` with `Type.show` of every parameter type), built before any check | every call | every call (twice when a check failed) | `property Owner.name` text, every call |
| one message fragment per argument (`s"parameter '${p.name}'"`) | every argument, every call | every argument, every call | — |
| a copy of the arguments into a new array | every call | every call | — |
| target check through `owner.runtimeClass`, a volatile read of the descriptor's state | yes | — | yes |
| per-argument check through `Primitives.boxed(cls)`, a chain of up to nine class comparisons | yes | yes | yes (`setAny`) |

**What changed** **[V]**:

* **Precomputed checks per member.** `ArgumentChecks` holds, per parameter, the class a non-null argument must be an
  instance of (the box for a primitive) or `null` when every value passes (a parameter whose run-time class is `Object`),
  and whether `null` is rejected. `ValueCheck` is the same for a property's value. Built once, when the descriptor's
  members are built.
* **The member holds what the call needs in final fields:** the dispatch index, the owner's run-time class for the target
  check, the checks, the `ClassMetadata`. No volatile read on the call path.
* **No text unless an exception is thrown.** The successful path compares and dispatches. When a check fails, the
  member calls the validation of draft 0.7 (`Validation.target`, `.arguments`, `.value`) with the signature text built
  only then; it repeats every check in the old order and throws the old exception with the old message. Because the
  slow path is the reference, a fast check can only ever send a valid call through the slow path, never an invalid one
  past it; the two decide alike (`ValueCheck.accepts` is `Validation.value` without the throw).
* **No copy of the argument array beyond what validation needs.** A varargs call `m.invoke(t, a, b)` passes an
  `immutable.ArraySeq.ofRef` over a fresh array; that array goes to the dispatcher as it is, after validation. An
  immutable sequence cannot change between validation and dispatch, and generated code and the dynamic backend only read
  the array. Any other sequence (`list*`, `vector*`) is copied once, so that what was validated is what is
  dispatched (Scala varargs are immutable sequences; a mutable buffer cannot be passed as `buf*`). A call without
  arguments that is not an array sequence gets one shared empty array. One case is not defended: `arr*` with the
  caller's own `Array[Any]` also arrives as an array sequence over that array, so a caller that changes its array from
  another thread during the call races with its own call (deviation S5, open issue 5).
* **Order of checks and error model unchanged:** not invocable, then the target (null, then class), then the count, then
  each argument in order (null for a primitive, then the class without widening); for `setAny`: read-only, target, value.
  7.5's exception types, ADR-014 (no wrapping) and 10.3's rules are those of draft 0.7.

**Checks** **[V]**:

* `DescriptorCallSuite` (new, `reflection-runtime`): the caller's array reaches the dispatcher unchanged (identity), a
  `List` or a `Vector` is copied once, and every message of 7.5 for methods, constructors and properties, in the order of
  checks, compared as text; run against the descriptor code before this milestone, the message test passes there too, so the expected texts are draft 0.7's (`m5-suite-against-old-runtime.txt`).
* Differential runs on the snapshot of milestone 5 and on both final states (`m5-differential.txt`, `final-differential.txt`, `final2-differential.txt`): every result file of both backends equals milestone 3's and `master`'s (apart from milestone 2's line), on the JVM and in the native image, including the 17,249 calls with their exception messages and the conformance checks of the error model (wrong count, read-only, wrong type, `null` for an `Int`).
* Incidental: the extension programme's persistence probe "(a) 1000 rows" took 0.42 ms before (milestones 2 and 3) and 0.02 ms after in the static native image, 6.0 and 1.7 ms on the JVM, 0.40 and 0.02 ms with the dynamic backend and the opt-in in the native image (`m5-differential.txt`; one cold pass each, informative only).

**Result** (section 7.1) **[V]**: through the public API 0.5 to 7.5 ns above the SPI on HotSpot and at most 5.2 ns in the
native image (target: at most 30 ns on HotSpot); the layer allocates nothing beyond the caller's varargs array.

## 7. Milestone 6: both backends at the API level

**Conditions** **[V]** (`m6-*/summary.txt`, `m6-*/load-*.txt`): five sittings, one after the other, each from a detached
snapshot with a freshly started sbt server and a private, empty action cache: `master` static (19:41 to 19:53), static on
`8b8594d` (19:53 to 20:07), dynamic on `8b8594d` (20:07 to 20:18), `master` dynamic (20:18 to 20:28), and static on the
final commit `fb1fae9` (20:50 to 21:05, after the second correction of milestone 3). The dynamic backend does not use the
generated dispatch code, so its `8b8594d` sitting stands for the final state; the static tables below use the `fb1fae9`
sitting. The prototype's workloads, unchanged: JMH `ap0Jmh` (Graal JIT, Oracle GraalVM's default, and C2 with
`-XX:-UseJVMCICompiler`; one fork, 5 × 1 s warm-up, 5 × 1 s measurement, `-prof gc`; median of the five iterations) and the
timed loops of `ext.app.Bench` (HotSpot Graal, HotSpot C2, native image; 9 rounds of at least 100 ms after 5 warm-up
rounds; each operation called through a `Function0`, which costs about 8 ns on HotSpot and 4.6 ns in the image, visible
in the `direct` rows). Workloads: construct `Target(Int, String)`; get and set `var name`; invoke with 0, 1 and 4
arguments; **the persistence-like workload (a)**, construct `Order(Long, String, Double, Boolean)` from a row of boxed
values. Arguments are boxed once in the set-up; the API calls are varargs calls, the SPI calls take prepared arrays.
**Load:** the CPU load before the parts was 0 to 25 % in the first four sittings; in the final static sitting another
project's builds ran again (70 % at the start, 67 % and 39 % before the two JMH parts), and its JMH `direct` rows are 5 to
20 % slower than in the `8b8594d` sitting. Numbers of the quieter `8b8594d` sitting are given where they matter.

### 7.1 The descriptor layer before and after (milestone 5)

ns per operation, median (JMH, HotSpot, static backend); "API − SPI" is the cost of the layer above the SPI;
allocation per operation from `gc.alloc.rate.norm` **[V]** (`m6-master-static/`, `m6-final2-static/`):

| Workload | Graal: `master` API | Graal: final API (alloc.) | Graal: SPI | **Graal: API − SPI** | C2: `master` API | C2: final API (alloc.) | C2: SPI | **C2: API − SPI** |
|---|---|---|---|---|---|---|---|---|
| construct `Target(Int, String)` | 198.8 | 4.73 (48 B) | 2.50 | **2.2** | 226.3 | 5.29 (48 B) | 2.81 | **2.5** |
| get `name` | 13.7 | 1.10 (0 B) | 0.59 | **0.5** | 22.6 | 1.12 (0 B) | 0.62 | **0.5** |
| set `name` (`setAny`) | 33.1 | 1.97 (0 B) | 1.06 | **0.9** | 46.9 | 1.86 (0 B) | 1.05 | **0.8** |
| invoke `zero()` | 10.3 | 1.23 (0 B) | 0.58 | **0.7** | 41.5 | 1.96 (0 B) | 1.06 | **0.9** |
| invoke `one(Int)` | 50.1 | 2.64 (24 B) | 1.05 | **1.6** | 117.2 | 4.70 (24 B) | 1.63 | **3.1** |
| invoke `four(Int, Int, Int, Int)` | 329.8 | 5.55 (32 B) | 1.96 | **3.6** | 368.0 | 10.08 (48 B) | 2.63 | **7.5** |
| (a) hydrate `Order` from a row | 344.3 | 6.82 (72 B) | 3.79 | **3.0** | 391.9 | 8.71 (72 B) | 4.44 | **4.3** |

**The target is met** with room: at most 7.5 ns above the SPI on HotSpot in the loaded sitting, 5.9 ns in the quieter
`8b8594d` sitting (target 30 ns); 18 to 60 times faster than `master` for the calls with arguments. Native image (timed
loops, the loop overhead cancels out in the difference): `master` API 63 to 734 ns, final API 3.5 to 11.9 ns, final SPI 2.0
to 7.3 ns, so the layer costs at most 5.2 ns there **[V]**.

**Allocation** **[V]**: get, set and invoke without arguments allocate nothing; invoke with 1 and 4 arguments 24 and 32
bytes (Graal), the caller's varargs array; construct 48 bytes (the `Target`, 24, and the array of two, 24); hydrate 72
bytes (the `Order`, 40, and the array of four, 32). C2 keeps the `ArraySeq` wrapper of the varargs call in some
workloads (+16 bytes: invoke with 4 arguments 48 bytes). Before: 40 to 1,056 bytes per operation. **The descriptor layer
itself allocates nothing**; what remains is the caller's array (and its wrapper where C2 keeps it) and the results; the
arguments were boxed in the set-up, and the small `Int` results come from the `Integer` cache. In the native image the same
holds (8 to 24 bytes for the arrays, 32 and 56 with the constructed objects).

### 7.2 Static and dynamic backend side by side

As `docs/ap0r/prototype.md` 5.5, final state, ns per operation (median) **[V]**:

**HotSpot, Graal JIT (JMH)**

| Workload | direct | static SPI | dynamic SPI | static API | dynamic API | dynamic / static, SPI | dynamic / static, API |
|---|---|---|---|---|---|---|---|
| construct | 2.56 | 2.50 | 6.01 | 4.73 | 7.37 | 2.4 | 1.56 |
| get | 0.33 | 0.59 | 6.25 | 1.10 | 6.56 | 10.6 | 5.96 |
| set | 0.91 | 1.06 | 7.80 | 1.97 | 8.93 | 7.4 | 4.53 |
| invoke 0 | 0.43 | 0.58 | 6.50 | 1.23 | 7.10 | 11.2 | 5.77 |
| invoke 1 | 0.37 | 1.05 | 6.92 | 2.64 | 7.92 | 6.6 | 3.00 |
| invoke 4 | 0.37 | 1.96 | 8.28 | 5.55 | 10.42 | 4.2 | 1.88 |
| (a) hydrate | 3.58 | 3.79 | 6.66 | 6.82 | 9.39 | 1.8 | 1.38 |
| **median** | | | | | | **6.6** | **3.00** |

**HotSpot, C2 (JMH)**

| Workload | direct | static SPI | dynamic SPI | static API | dynamic API | dynamic / static, SPI | dynamic / static, API |
|---|---|---|---|---|---|---|---|
| construct | 2.41 | 2.81 | 6.14 | 5.29 | 8.91 | 2.2 | 1.68 |
| get | 0.36 | 0.62 | 6.26 | 1.12 | 7.05 | 10.1 | 6.29 |
| set | 0.86 | 1.05 | 12.48 | 1.86 | 8.92 | 11.9 | 4.80 |
| invoke 0 | 0.38 | 1.06 | 6.59 | 1.96 | 8.26 | 6.2 | 4.21 |
| invoke 1 | 0.43 | 1.63 | 6.97 | 4.70 | 10.66 | 4.3 | 2.27 |
| invoke 4 | 0.45 | 2.63 | 8.10 | 10.08 | 13.66 | 3.1 | 1.36 |
| (a) hydrate | 4.18 | 4.44 | 7.15 | 8.71 | 12.26 | 1.6 | 1.41 |
| **median** | | | | | | **4.3** | **2.27** |

**Native image (timed loops, loop overhead of about 4.6 ns included in every row)**

| Workload | direct | static SPI | dynamic SPI | static API | dynamic API | dynamic / static, SPI | dynamic / static, API |
|---|---|---|---|---|---|---|---|
| construct | 6.02 | 6.43 | 11.58 | 9.01 | 15.32 | 1.8 | 1.70 |
| get | 4.84 | 6.05 | 11.96 | 5.90 | 12.51 | 2.0 | 2.12 |
| set | 1.40 | 1.95 | 11.04 | 3.54 | 12.86 | 5.7 | 3.63 |
| invoke 0 | 4.76 | 6.09 | 12.59 | 6.59 | 13.40 | 2.1 | 2.03 |
| invoke 1 | 4.63 | 5.97 | 12.81 | 7.34 | 14.68 | 2.1 | 2.00 |
| invoke 4 | 4.62 | 6.76 | 13.43 | 11.92 | 19.47 | 2.0 | 1.63 |
| (a) hydrate | 6.86 | 7.33 | 11.74 | 10.98 | 17.01 | 1.6 | 1.55 |
| **median** | | | | | | **2.0** | **2.00** |

The static rows of the quieter `8b8594d` sitting give medians of 2.96 (Graal), 2.63 (C2) and 1.76 (native image) for the
API ratio and 7.1, 5.5 and 2.1 for the SPI ratio (`m6-tables.txt` has the full rows of every sitting). Readings, **[V]**
unless marked:

* **The API-level comparison is now informative.** Before milestone 5 the layer above the SPI cost 10 to 100 times the
  backend and the two backends were indistinguishable at the API (prototype: median ratio 1.03 on HotSpot, 1.10 in the
  image; again here: `master`'s dynamic backend cost 10.8 to 187.7 ns through the API on Graal, its static backend 10.3 to
  344.3 ns, and the layer's own cost varied between the two `master` sittings by up to a factor of two). Now the static
  backend is **2.3 to 3.0 times as fast as the dynamic one through the public API on HotSpot** and **1.8 to 2.0 times in
  the native image** (medians over the seven workloads, two sittings), and 4.3 to 7.1 (HotSpot) and 2.0 to 2.1 (image) times
  through the SPI alone.
* **Decision rule P2** (`docs/ap0r/decision-rule.md`: static at least twice the throughput, median over workloads, HotSpot
  or native): met on HotSpot at the API level in both sittings (2.27 to 3.00); in the native image 1.76 and 2.00, at the
  threshold. The prototype found P2 only at the SPI level.
* **What the dynamic backend costs where it costs most:** reads and writes of a property and invocations without
  arguments (6 to 12 times the static backend through the SPI on HotSpot, about 6 to 12 ns per call), the cost of
  `Method.invoke` and `Field` access through cached reflective objects. Construction and the persistence workload (a) cost
  it least (1.4 to 1.7 times through the API).
* The dynamic backend allocates where it adapts arguments: its `set` builds a one-element array per call (24 bytes on Graal
  through the SPI), and in the native image its get, set and invoke allocate 8 to 16 bytes per call; the cause of the
  latter (boxing inside the reflective call in the image) is **[A]**.
* C2's dynamic `set` is faster through the API (8.9 ns) than through the SPI (12.5 ns): the SPI benchmark passes a value
  the JIT cannot see through, the API call inlines into the benchmark method; an artefact of the workload **[A]**.

### 7.3 The persistence-like workload (a) as throughput

Rows per second through the public API, final state (from the medians above) **[V]**: HotSpot Graal **147 million**
(static, 6.82 ns) and **106 million** (dynamic, 9.39 ns); C2 115 and 82 million; native image (loop included) 91 and 59
million. `master`: 2.9 million (static) on HotSpot and 1.4 million in the image. The hydration of a four-column row through
the public API now costs 1.9 times the direct constructor call on HotSpot (6.82 against 3.58 ns), of which 3.0 ns are the
layer above the SPI and the varargs array.

### 7.4 Native executable of the synthetic module (static backend, final state)

`ap0Synthetic/measureNative` on `fb1fae9` **[V]** (`m6-final2-static/summary.txt`), against `master` as measured by
`docs/ap0r/prototype.md` 5.3 and `docs/phase1/abi2.md` 7.4 **[D]**:

| | `master` | Final (`fb1fae9`) | Difference |
|---|---|---|---|
| with metadata | 27,344,896 bytes (26.08 MiB) | 27,578,368 bytes (26.30 MiB) | +233,472 |
| without metadata | 14,274,560 (13.61 MiB) | 14,274,560 (13.61 MiB) | 0 |
| application reachable, no metadata | 22,908,928 (21.85 MiB) | 22,913,024 (21.85 MiB) | +4,096 |
| **growth per described class** (budget 12 KB) | 11,754 bytes (abi2.md: 11,769) | **11,964 bytes** | +210 |
| of which metadata (with − reachable) | 4.23 MiB | 4.45 MiB | +0.22 MiB |

The sitting on `8b8594d`, with the first correction's cast in every case, measured 27,762,688 bytes and 12,126 bytes per
class, above the budget; the comparison of the generated forms in section 4 (`m3-native-variants.txt`) is what led to the
second correction. Registry bootstrap in the image 1.83 ms with metadata, 1.09 ms without (abi2.md: 1.70 and 0.94 ms) and
on the JVM 92.7 and 88.0 ms (abi2.md: 98.7 and 80.9 ms), both from the `8b8594d` sitting **[V]**/**[D]**.

## 8. Proposed invocation budgets for 14.4 (Q-14)

*My proposal, kept apart from the measurements it rests on.* Warm, single-threaded, a monomorphic call site, the default
(static) backend, measured with `ap0Jmh` (HotSpot, Graal JIT and C2) and `ext.app.Bench` (native image), the workloads of
section 7 (construct; get; set; invoke with 0, 1 and 4 arguments; hydration of a four-column row). The budgets leave
about a factor of two over today's worst workload, so that they catch regressions of the kind milestone 5 removed without
failing on noise:

| Measure | Budget | Measured (final, worst workload) | Mark |
|---|---|---|---|
| Public API above the SPI, HotSpot (Graal JIT and C2) | **at most 10 ns** per call | 7.5 ns (C2, invoke with 4 arguments, in the loaded sitting; 5.9 ns in the quieter one); Graal 3.6 ns | [V] |
| Public API above the SPI, native image | **at most 10 ns** | 5.2 ns (invoke with 4 arguments; the loop overhead cancels out) | [V] |
| Public API against the direct call, HotSpot | **at most direct + 15 ns** | +9.6 ns (C2, invoke with 4 arguments, loaded sitting); Graal +5.2 ns | [V] |
| Allocation by the descriptor layer | **none**: per call at most the caller's varargs array (and its `ArraySeq` wrapper where the JIT keeps it), the result, and boxing | 0 bytes for get, set and invoke without arguments; otherwise exactly the array and the result (section 7.1) | [V] |
| Through the SPI, static backend, HotSpot | at most 5 ns for get, set and invoke with up to 4 arguments; at most direct + 2 ns for construct | 0.6 to 2.6 ns; construct +0.4 ns at most | [V] |
| Error path | not budgeted: message text is built only when an exception is thrown | — | — |
| If the dynamic backend is kept: through the SPI, HotSpot | at most 15 ns | 6.0 to 12.5 ns | [V] |
| Megamorphic call sites (many described classes through one descriptor call site) | to be set when measured (14.4 lists them; not measured here) | — | open |

A CI gate on these numbers would need a quiet runner; on shared machines the JMH `direct` rows and the error bars decide
whether a run counts. I would gate on the allocation budget (deterministic) in every CI run, and on the time budgets in
a nightly run.

## 9. Milestone 7 (optional): a guard against JVM-only APIs

**Not built; described instead.** The reason is a contradiction with the brief, not only the size of the change:

**A compile-only check cannot catch JVM-only APIs.** Scala.js type-checks against the host JDK's classes, so code that
calls `java.util.ServiceLoader` or `java.lang.reflect.Proxy` compiles for Scala.js; it fails only when the linker cannot
find the method in the Scala.js javalib, and only if the call is reachable from a linked entry point
(`docs/platforms/spike.md` 3, `q2-orig-scalajs-link.txt`) **[D]**. Scala Native resolves the JDK classes against its
javalib in its NIR linker in the same way; its javalib even has `ServiceLoader`, `java.util.stream` and `java.nio.file`,
so the unchanged ABI 2 runtime passed NIR linking **[D]**. A `projectMatrix` row that only compiles `reflection-api` and
`reflection-runtime` for Scala.js and Scala Native would therefore pass with the very `ServiceLoader` calls that
milestone 1 moved behind `Discovery`. What guards is **linking a program that reaches the whole API** on each platform.

**What it would take** (estimates **[A]**, the pieces **[D]** from the spike, which built every one of them in a
standalone build):

1. `project/plugins.sbt`: `sbt-scalajs` 1.23.0 and `sbt-scala-native` 0.5.13 (both load together in sbt 2.1.2).
2. `reflection-api` and `reflection-runtime` as `projectMatrix` with `jvmPlatform`, `jsPlatform` and `nativePlatform`
   for Scala 3.9.0. The JVM row keeps its project id, but every reference to the two projects in `build.sbt`
   (`dependsOn`, `reflectionApi / Compile / packageBin` in `reflected` and in the forbidden-API task, the golden task, the
   dynamic backend and the compiler projects) must name the JVM row explicitly (`reflectionApi.jvm(...)` or a
   `LocalProject`); about 25 references, plus the CI and script commands that name the projects.
3. The platform files of the seam, from the spike's port: `src/main/scalajs` and `src/main/scalanative` variants of
   `anjunar.reflection.internal.Discovery` (lookup of `RuntimeProvider` and `anjunar.reflection.generated.Modules` by
   name) and of `spi.ReflectivelyInstantiable` (with `@EnableReflectiveInstantiation`). Milestone 1 already put the JVM
   variants into `src/main/scalajvm`, the directory the matrix uses.
4. A link-check program per platform (a `main` that calls `Reflection.registry`, the descriptor API, the codec's reader
   and writer), linked by `fastLinkJS` and by `nativeLink`. `fastLinkJS` needs neither Node.js nor a C toolchain;
   `nativeLink` needs clang (on `ubuntu-latest` from apt; this machine has LLVM 23.1.6); the spike also showed that the NIR
   linker reports missing classes before it calls clang, so a clang stub suffices for a link-only check.
5. A CI job (Linux is enough) running the two links.

Cost: one session of build work; the main risk is the project-reference rewrite in `build.sbt` and the plugin, not the
platforms. I recommend doing it together with phase 3's plugin extraction, which rewrites the same references.

## 10. Platform semantics that cannot be made identical

For the architecture document (10.3, 13, 14.1; the spike's change 5). Rows marked **[D]** are the spike's findings
(`docs/platforms/spike.md` 3.3, 5.2, 8), not re-run here; what this work changes is marked **[V]** or **[A]**.

| Area | JVM and native image | Scala.js | Scala Native | Rule for the architecture document |
|---|---|---|---|---|
| Discovery | `ServiceLoader`, one provider per module (ADR-005, 13.2) | no `ServiceLoader` (PF1) | link-time `ServiceLoader` reads one service file per service and only configured providers (PF2) | The internal `Discovery` decides per platform (milestone 1, **[V]** for the JVM). Scala.js and Scala Native: the generated `spi.ModuleList` of the linked program, looked up by its fixed name, and the runtime provider by its fixed name, both through `Reflect.lookupInstantiatableClass` **[D]**; the build generates the list once per linked program, never in a library JAR (phase 3) |
| Numeric arguments (10.3 "no numeric widening") | an `Int` parameter rejects `3L`, `3.0`, `3.toByte` | rejects `3L` and `'c'` (boxed objects there), **accepts `3.0` and `3.toByte`**: one JavaScript number, `Integer.isInstance(3.0)` is true (P05, P06) **[D]** | as the JVM **[D]** | 10.3 holds on Scala.js for `Long` and `Char` only; conformance checks must not test numeric widening on Scala.js. Not fixable in the runtime without a check per numeric kind that the platform cannot express |
| Class names in messages | `java.lang.Integer`, `java.lang.Double` | the smallest box that holds the value: `1` is a `java.lang.Byte`, `1.5` a `java.lang.Float`; `()` is `java.lang.Void` (P02, P07, P10) **[D]** | as the JVM; messages of JDK exceptions are shorter (P21, P23) **[D]** | Messages that name the class of a number are platform-dependent; conformance lines must not print them (the AP0 lines do not **[D]**) |
| Number formatting | `1.0`, `1.0E21`, `0.1` | `1`, `1e+21`, `0.10000000149011612` for `0.1f` (P12, P13) **[D]** | as the JVM **[D]** | With milestone 2 a constant type's text comes from its kind, and an integral floating text gets `.0`, so `Constant(1.0, Double)` shows `1.0` on every platform **[A]** (not run on Scala.js); other digits of `Float`/`Double` texts stay platform-dependent |
| Constant types | the kind followed the boxed class | `1`, `1.toByte`, `1.0`, `1.0f` became one type (P14 to P20b) **[D]** | as the JVM **[D]** | Fixed by milestone 2: the kind is part of the type **[V]** on the JVM; on Scala.js **[A]** |
| Casts in generated code | checked: a bad cast is a `ClassCastException` | `fastLinkJS`: `UndefinedBehaviorError`; `fullLinkJS`: **not checked**, nor array indexes and `null` dereferences (P21 to P23, PF6) **[D]** | checked **[D]** | Generated code must not rely on a `ClassCastException`; the runtime's validation (10.3) is the only check on Scala.js in production. Milestone 5 keeps every check of 10.3 on the path before the dispatcher **[V]** |
| Array parameters | element type checked (`Array[String]` rejects `Array[UUID]`) | as the JVM **[D]** | **not checked**: every reference array is `scala.scalanative.runtime.ObjectArray`; array class names differ (P25, P26, PF12) **[D]** | The element type of an array parameter is as unchecked as a type argument (10.3 "Generic parameter types"); array class names must not be compared across platforms |
| Encoded text | one byte per character (string constants, image heap) | one byte per character in the JavaScript output | **UTF-16**, two bytes per character (PF13) **[D]** | Size budgets per platform; ADR-024's text costs twice as much on Scala Native |
| Threads | as specified (9.7) | single-threaded | multithreading not tested (spike 9) **[D]** | 9.7 holds trivially on Scala.js; on Scala Native unverified |
| Proxies | JDK interface proxies (ADR-023) | none | none | Proxy entry points stay out of `MetadataModule` (10.1 as written would not link once called, PF7 **[D]**); a separate, JVM-only SPI class in phase 5. This work adds none **[V]** |
| Reflection backend | dynamic backend possible (prototype) | impossible: no `Method.invoke` **[D]** | impossible **[D]** | The dynamic backend is JVM and native image only |

## 11. The ABI version

`abiVersion` stays **2** for every change of this work, under the rules of 5.4 ("changes are additive within a major
version"; the runtime accepts a documented range):

| Change | Kind | Why 2 stays valid | Mark |
|---|---|---|---|
| `spi.ModuleList`, `spi.ReflectivelyInstantiable`, `ReflectionProvider extends ReflectivelyInstantiable` | additive | new types; no generated class extends `ReflectionProvider`; nothing generates a module list yet | [V] (build and differential run) |
| `Type.Constant(value, kind)` | public API, not ABI | the encoded format (`K i 1`, …) is unchanged; generated code does not construct `Type` values | [V] (golden test unchanged) |
| `ClassMetadata` without type parameter, `AnyRef` targets | dispatch contract, binary compatible | every method keeps its JVM descriptor; classes generated by `master` run with this runtime and the other way round, with identical registry dumps and 17,249 identical calls | [V] (`m3-abi-compat.txt`) |
| Descriptor layer (milestone 5) | runtime only | no SPI change | [V] |

A runtime of this branch therefore still accepts exactly ABI 2 to 2 (`RegistryAssembly.MinAbi`/`MaxAbi`), and modules
generated before this work need no rebuild. Had milestone 4 been adopted, it would have been an ABI change in substance
(new code would rely on a method an older runtime does not call) and would have needed ABI 3 with a runtime range 2 to 3.

## 12. Deviations

### 12.1 From the architecture document (draft 0.7)

| # | Section | Document | This work | Mark |
|---|---|---|---|---|
| S1 | 10.1 | `abstract class ClassMetadata[T]` with `construct(...): T`, `get(index, target: T)`, …, `instance: T` | `abstract class ClassMetadata` with `construct(...): Any`, `get(index, target: AnyRef)`, `set(index, target: AnyRef, value)`, `invoke(index, target: AnyRef, args)`, `instance: Any`; `MetadataModule.load(slot): ClassMetadata` | [V] |
| S2 | 10.1, 4.4 | the generated class `extends ClassMetadata[User]` and its dispatch methods take `target: User` | `extends ClassMetadata`; one `val t = target.asInstanceOf[User]` per dispatch method and the `match` ascribed to the result type (`((index: @switch) match { … }): Any`); range methods take `t: User` | [V] |
| S3 | 9.3 step 1, ADR-005 | "`ServiceLoader.load(classOf[MetadataModule]).stream()` yields the providers" | the JVM's `Discovery` does exactly that; on other platforms the module list (10.1 gains `spi.ModuleList`); ADR-005 holds for the JVM and the native image only | [V] for the JVM |
| S4 | 6.3 | `Constant(value)` | `Constant(value, kind)` with `ConstantKind` | [V] |
| S5 | 7.3 | `newInstance(args: Any*)`, `invoke(target, args: Any*)` say nothing about the arguments' array | the array of an `ArraySeq` varargs sequence reaches the dispatcher without a copy; a caller that mutates its own array during the call races with its call (`Arguments.array`) | [V] |
| S6 | 10.1 | `newProxyInstance(shape, InvocationHandler)` on `MetadataModule` | not added (as the brief and the spike require); a separate, JVM-only SPI class in phase 5 | [V] |
| S7 | 14.4 | invocation budgets "follow the first invocation benchmarks" | proposed in section 8 | — |
| S8 | 13.5 JVM row | "only the `ServiceLoader` resources of the framework's two provider types" | three since the prototype (deviation R6 of `docs/ap0r/prototype.md`); the recorded resources are unchanged by this work | [V] |

### 12.2 From the brief

| # | Brief | Done | Why |
|---|---|---|---|
| B1 | "Move … the dynamic backend's resource discovery behind one internal `Discovery`" | the backend's discovery (the `MetadataModuleSource` lookup) is behind `Discovery`; the resource reading stays in the backend module | `reflection-api` must not do I/O (5.1); the forbidden-API scan allows `getResources` only in the backend module (section 2) |
| B2 | Milestone 2: "golden files" | the golden oracle did not need a change | the decoded model prints canonical keys, whose text is unchanged for every kind with literal syntax; the unit test is the oracle for kinds (section 3) |
| B3 | Milestone 2 and 3 "one commit each", verified each | committed separately; the native-image and dynamic-backend checks of both ran once, on the state with both | the combined run shows exactly milestone 2's one-line change and nothing else; milestone 2 alone passed the unit tests, the golden test and the JVM conformance run |
| B4 | Milestone 4: "measure class-file size per class and the second pass (its typer time, `-Yprofile-enabled` as in `abi2.md` 7.2)" | the typer time measured outside sbt, with the same compiler on the same generated sources, in one warm JVM per variant (`scripts/SecondPassProfile.java`) | sbt's action cache restores outputs of states it has seen; a separate compiler run measures exactly the second pass, repeatably; `abi2.md` used sbt's server, so absolute numbers differ, the comparison between variants does not depend on it |
| B5 | Milestone 7: "a compile-only check … that guards against JVM-only APIs" | not built | a compile-only check cannot guard: Scala.js and Scala Native compile against the JDK's classes; only linking finds missing APIs (section 9) |
| B6 | Measurements "with nothing else compiling" | recorded instead | other projects' builds (an sbt 2.1.1 server with workers of up to 7.7 GB, sbt servers with `-Xmx12G`) and another session's sbt server ran during most of this work; the process lists are in the evidence (section 14) |
| B7 | "One commit each" | milestone 3 has three commits: `a442952` and two corrections, `e1507f7` and `fb1fae9` | the first form failed scenario s5a of 14.3, found only by the incremental run on the snapshot of milestone 5; the first correction cost native size, found only by milestone 6; history is not rewritten (section 4) |

## 13. Open issues

1. **Scala.js and Scala Native not run.** Milestones 1 and 2 implement the spike's changes on the JVM; the platform
   variants of `Discovery` and `ReflectivelyInstantiable` exist only in the spike's port, and no build of this branch links
   for Scala.js or Scala Native (section 9). That milestone 2 fixes P14 to P20 on Scala.js is **[A]**.
2. **Generating the module list** (phase 3): per linked program, never in a library JAR; how sbt-scalajs and
   sbt-scala-native let a plugin add a source to the linked program only is open (spike, section 9).
3. **Linux.** Every measurement and check of this work ran on Windows. The CI workflow runs the checks on Linux and
   Windows once pushed (not pushed by this work).
4. **The class-file budget of 14.4** (3 KB) stays missed: 4,345 bytes per class after milestone 3 (4,478 per described class with the module
   class). The remaining large items are the constant pool of the dispatch code (2.1 KB) and the specification (0.95 KB);
   `abi2.md` 7.1's third proposal (a module-wide type and symbol table) was not tried. I recommend re-basing the budget on
   the measured value, as `abi2.md` did.
5. **The caller's array is not defended against the caller** (section 6): a caller that passes its own array as
   `arr*` and changes it from another thread during the call can make the dispatcher see an unvalidated value. The
   alternative, a copy on every call, is what milestone 5 removed. Recorded as deviation S5 for the architecture
   document to decide.
6. **Megamorphic call sites.** The benchmarks call one class's metadata; a real application calls many through the same
   descriptor code, where `metadata.get(...)` is a megamorphic virtual call (ADR-006 names the cost). Not measured
   (14.4's "monomorphic and megamorphic call sites" remains open).
7. **`update`, `…WithDefaults`, `newArray`** (10.1) are still not in the SPI. Each will add dispatch code per class;
   with dispatch on `AnyRef` they add no bridges.
8. **Measurements on a quiet machine.** See section 14 for what ran besides this work; JMH's own error bars and the
   `direct` rows show the machine's state per run.
9. **The native budget is met narrowly.** 11,945 bytes per described class against 12 KB (section 4); every further
   SPI entry point of 10.1 (`update`, `…WithDefaults`, `newArray`) adds dispatch code per class. About 161 bytes per class
   of today's growth come from runtime code that only a program with metadata reaches **[A]**; not analysed further.
10. **Generated-code form and the compiler.** The s5a failure came from a typer detail (avoidance of block-local values
   widens paths to declared types). Any generated block whose last expression mentions a block-local stable value has the
   same effect; the emitter's Scaladoc records the rule. A golden or unit test that fails on such a form was not written;
   the incremental scenario s5a is the only check, and it is not in CI (PowerShell, Windows only).
11. **Measurement of the first final state.** The sittings of section 7 for the static backend were taken on `fb1fae9`; a
   first static sitting on `8b8594d` (cast per case) is kept as `m6-final-static/`; its call costs agree with the final
   ones within the machine's variation (static API medians differ by at most 1.9 ns, the API ratios by up to 0.36), its
   native size is the one of the first correction.

## 14. Method, conditions, commits, reproduction

**Verification of each milestone** **[V]**: every check ran on a detached snapshot worktree in the session's scratch
directory (the milestone's code on top of the previous commit), so that work in the checkout could not touch a running
build: `scripts/differential-ap0r.ps1` (both backends in one sbt server: three backend switches; per backend the
conformance main on the JVM and in a native image, the fixture and synthetic registry dumps on both, the 17,249
differential calls on both, the forbidden-API scans; with the static backend also the generated-class scan, the agent
trace, the no-module check, the golden test and the unit tests; the extension checks with and without the opt-in), its
result files compared file by file with the same run on a snapshot of `master` (`m1-differential.txt`,
`m2-m3-differential.txt`, `m5-differential.txt`, `final-differential.txt`, `final2-differential.txt`). `scripts/verify-incremental.ps1 -FreshCache` (14.3) ran on the
snapshot of milestone 5 and on both final states (`m5-incremental-summary.txt`, `final-incremental-summary.txt`,
`final2-incremental-summary.txt`).

**Measurements** **[V]**: from detached snapshots of `master` and of the final commit, one at a time, each with a freshly
started sbt server and a private, empty action cache (`scripts/measure-phase1.ps1`, method of `docs/phase1/abi2.md` 6):
JMH (`ap0Jmh`, Graal JIT and C2, one fork, 5 × 1 s warm-up, 5 × 1 s measurement, `-prof gc`, median and range of the five
iterations, `jmhjson` part added here) and the timed loops of `ext.app.Bench` (HotSpot Graal, HotSpot C2, native image;
median of 9 rounds of at least 100 ms with range). The second pass of milestone 4 was measured outside sbt
(`scripts/SecondPassProfile.java`, section 5): two sittings with one JVM per variant (six runs, the first discarded) and one
sitting with all variants interleaved in one JVM (eight rounds, the first discarded).

**Machine state.** Not quiet. Besides this work ran: the sbt servers and test workers of another project on this machine
(sbt 2.1.1, servers with `-Xmx6G` and `-Xmx12G`, workers of up to 7.7 GB committed; between about 18:00 and 18:20 they
left less than 1 GB of physical memory and, for a while, less than 1 GB of commit charge free), another session's sbt
server (`sbt-cache-q6`, from about 18:05; probably the Q-10 spike), IntelliJ IDEA and desktop applications. Every
measurement records the process list and the CPU load before each part (`load-*.txt`); JMH's error bars and the `direct`
rows show the state per run. The final static sitting of milestone 6 ran while the other project built again (section 7).

**Commits** (branch `claude/phase1-spi-a024f8`):

| Commit | Content |
|---|---|
| `7edf4cf` | Milestone 1: discovery seam (`Discovery`, `spi.ModuleList`, `spi.ReflectivelyInstantiable`) |
| `347fa74` | Milestone 2: `Type.Constant` with an explicit kind |
| `a442952` | Milestone 3: dispatch on `AnyRef` without bridges; CI step for the 1,000-member class |
| `e1507f7` | Milestone 3, correction: a cast in every case, so that incremental builds equal clean builds again (s5a) |
| `a199415` | Milestone 4: one dispatch method with an operation code, measured and not adopted |
| `8b8594d` | Milestone 5: descriptor layer without per-call text, copies or state reads |
| `fb1fae9` | Milestone 3, second correction: one cast per method again, with the `match` ascribed (native size) |
| the commit that adds this report | Milestone 6: API-level measurements of both backends; this report |

**Reproduce** (PowerShell, project root; the thin client does not start from Git Bash on this machine):

```powershell
scripts/differential-ap0r.ps1 -Evidence <dir>                                       # verification, both backends
scripts/verify-incremental.ps1 -FreshCache -Evidence <dir>                          # 14.3
scripts/measure-phase1.ps1 -Tag <tag> -Root <snapshot> -Backend static -Parts jmhjson,calls,native -Evidence <dir>
scripts/measure-phase1.ps1 -Tag <tag> -Root <snapshot> -Backend dynamic -Parts jmhjson,calls -Evidence <dir>
java scripts/ClassFileSizes.java target/out/jvm/scala-3.9.0/ap0-synthetic/reflect-classes/synth
java -Xmx4g -Xss4m scripts/SecondPassProfile.java --compiler <compiler jars> --classpath <cp> --sources <generated sources> --work <dir> --runs 6
sbt --client "reflectionApi/testFull; reflectionRuntime/testFull; ap0LargeClass/largeCheck"
```
