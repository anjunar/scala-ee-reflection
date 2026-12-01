# Spike Q-10: private access through companion-expanded derivation

| | |
|---|---|
| Date | 2026-12-01 |
| Question | Can derivation that expands inside the companion object (Q-10 of the architecture document) give the static backend opt-in access to private state, portably and without reflection? |
| Environment | Windows 11 Pro, 28 logical CPUs; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0, Scala.js 1.23.0 on Node.js 26.4.0, Scala Native 0.5.13 with LLVM 23.1.6, sbt-jmh 0.4.8 |
| Branch | `claude/q10-private-access-757713`, cut from `master` at `9c8d640` |
| Code | [`spikes/private-access/`](../../spikes/private-access/): a standalone sbt build without any dependency on this repository's modules; its [`README.md`](../../spikes/private-access/README.md) gives the command for every result |
| Evidence | [`docs/ap0r/q10-evidence/`](q10-evidence/), named after the question (`q1-…` to `q7-…`) |

Markers: **[V]** verified in this spike, with the evidence file named; **[Doc]** taken from documentation or from an
earlier report of this repository; **[A]** assumed or inferred, not verified. No production module and no other
document was changed.

## 1. Result and recommendation

**Yes.** A macro that the class author opts into, expanding in the companion object, gives the static backend index-based
access to private state, without any reflection at run time, on all four platforms **[V]**:

* **What it reaches.** Private and protected constructors (primary and secondary), private `val`s (read), private
  `var`s (read and write), private and protected methods and parameterless `def`s, private `lazy val`s. Everything is
  reached through the language's own companion access, and the compiler checks the macro's output against the same
  rule. Outside the companion, on constructor parameters without `val`, and on private members of a superclass, the
  compilation fails (section 2).
* **How it is wired.** The author writes `derives PrivateAccess` on the class. The macro expands
  `given derived$PrivateAccess: PrivateAccess[C]` in the companion: an anonymous class with one `match` per operation.
  The generator finds that member in TASTy and computes the member indices with the same function the macro used. The
  generated `C$$Reflection` gives private members ordinary dispatch indices and delegates those cases to the accessor.
  **The SPI's dispatch methods need no change.** The specification needs visibility per member and the accessor's
  layout per class (section 4).
* **Scenario (b) of the prototype.** Hydrating `OrderRecord` through its private constructor and four private `var`s,
  reading the private `val version` and never writing it gives the prototype's results (sum of unpaid totals 166333.5,
  `version` read-only). It does so on HotSpot, in a native image built with `--exact-reachability-metadata` and no
  registration, on Scala.js and as a Scala Native executable. Every result line is identical, except Scala.js printing
  `0` for `0.0` **[V]** (`q5-platform-comparison.txt`). In the same native image, a reflective construction of the same
  class fails with `MissingReflectionRegistrationError` **[V]** (`q5-checks-native-image.txt`).
* **Cost per row of scenario (b)** **[V]** (section 5):

  | | hand-written, in the companion | generated class, delegating | accessor in a field of the generated class | `java.lang.reflect`, cached |
  |---|---|---|---|---|
  | HotSpot, JMH (Graal JIT) | 5.7 ns | 8.3 ns | 6.2 ns | 34.1 ns |
  | native image | 12.6 ns | 31 ns | 25 ns | not built |
  | Scala Native (`release-fast`) | 8.3 ns | 27 ns | 23 ns | — |
  | Scala.js (Node.js) | 5 to 9 ns | 41 ns | 31 ns | — |

  The prototype's dynamic backend, estimated from its own per-operation numbers, comes to about 68 ns on HotSpot and
  about 90 ns in the native image **[A]**.
* **Incremental compilation.** The accessor is always recompiled with its class, because both are in one source file.
  The generated class is not: Zinc does not see a change to a private member as a change to the class. A layout check
  makes every stale pair fail with a clear message, at run time or at compile time. Without it a stale pair can return
  a wrong value silently **[V]** (section 7).

**Recommendation** *(my assessment)*:

1. **Offer private access in the static backend through `derives PrivateAccess`, opt-in per class, and stop counting
   private access as an argument for the dynamic backend.** Persistence's scenario (b) does not need reflection. This
   was the one capability of the dynamic backend that the static one could not reach by closing renderer limits
   (`docs/ap0r/prototype.md` 1.3), and it is also the only route on Scala.js and Scala Native.
2. **The rules** (sections 2 to 4):
   * Members the class itself declares `private` or `protected`.
   * Not constructor parameters without `val`/`var`, and not private members of superclasses. Those can be reached
     through the superclass's own accessor.
   * The accessor lives in the companion. The generator detects it in TASTy by its type and reads its name there.
   * One shared function decides the indices on both sides.
   * The specification records each class's layout. The runtime compares it once per class with the accessor's own,
     and the generated class repeats the check at compile time.
3. **Cost to the class author.**
   * One clause per class, plus the import.
   * A generic class takes a `val` in the companion instead, because `derives` asks for an accessor of the type
     argument.
   * In the bytecode, every private member the accessor uses becomes a public method with a mangled name, and private
     constructors become public **[V]**, probably as for any hand-written companion access **[A]**. Scala source cannot
     name them, but Java code can call them.
   * `derives` compiles the given to a `lazy val` whose static initialiser calls `MethodHandles.lookup()`. That
     conflicts with rule 2 of 13.1 and ADR-007 as written, although it is the compiler's code in the author's
     companion, not generated code. It works on all four platforms without registration. Decide whether to accept it,
     or to document the `val` form.
4. **Leave the macro annotation aside.** It is experimental in Scala 3.9.0, and the member it adds is in the bytecode
   but not in TASTy, so the second pass cannot name it **[V]** (section 3).
5. **Hold the accessor in a field of the generated class** rather than reading the companion's given on every call.
   It saves 2 ns per row on HotSpot, 6 ns in the native image and 10 ns on Scala.js (section 5).
6. **Before adopting it**, write an ADR that revises ADR-008 and 10.6 (section 9), build the generator side for real
   (section 10), and repeat the measurements on a machine no other session is using.

## 2. Question 1: access rules

The macro builds its trees with the reflection API of `Quotes` (`Select` by symbol). To learn what the compiler itself
checks, the spike has a second entry point, `uncheckedDerived`: the same trees without the expansion-site check, and
with object-private members and superclass members included.

| Member category | From the companion | From elsewhere | Evidence |
|---|---|---|---|
| `private val` / `var` (body or constructor) | reachable; `var` read and written | refused **[A]** | `q5-checks-*.txt` (OrderRecord, Vault), `q1-neg-outside.txt` |
| `private[this]` | reachable: Scala 3.9.0 warns "Ignoring [this] qualifier", so it is plain `private` | refused **[A]** | `q1-unchecked-jvm.txt` (`declaredLocal`) |
| Private `val`/`def` used only through `this` | reachable (see the flag below) | refused **[A]** | `q1-unchecked-jvm.txt`, `q5-checks-*.txt` (`version`, `created`, `reveal`) |
| Constructor parameter without `val` | **refused**, also from the companion: E173 "value used cannot be accessed as a member of (target : negout.Param) from anonymous class … private value used can only be accessed from class Param" | refused | `q1-neg-outside.txt` |
| `protected` member, `protected var` | reachable | refused **[A]** | `q5-checks-*.txt` (Vault.hint, Guarded) |
| Private members of a superclass | **refused** from the subclass's companion: "Malformed tree … Selection target.hidden … does not have a denotation" (with `-Xcheck-macros`; an early run without it reported "Reassignment to val counter", not kept as evidence). Reachable on a subclass instance through the superclass's own accessor | refused | `q1-neg-outside.txt`, `q5-checks-*.txt` (Sub/Base) |
| Private primary and secondary constructor | reachable | refused: E173 "constructor Vault cannot be accessed as a member of ext.Vault from anonymous class …" | `q5-checks-*.txt`, `q1-neg-outside.txt` |
| Private members of a generic class | reachable for `Box[Any]` (the class applied to the upper bound), including a method with its own bounded type parameter | — | `q5-checks-*.txt` (Box) |
| Case class with private constructor and private field | reachable; synthetic `copy` (private in Scala 3) excluded by the rule | — | `q5-checks-*.txt` (Money) |
| Value class with a private underlying `val` | reachable | — | `q5-checks-*.txt` (Meters) |
| Class nested in an object | reachable | — | `q5-checks-*.txt` (Outer.Inner) |
| Same file, but not the companion | refused: E173 "private constructor Neighbour can only be accessed from class Neighbour" | — | `q1-neg-outside.txt` |

The "from the companion" column is **[V]** throughout. In the "from elsewhere" column, the entries with a quoted error
are **[V]**. The others are marked **[A]**: the compiler reports one inaccessible member per expansion, the
constructor, so the remaining members were not refused separately; the language rule says they would be. Inner classes
of class instances, local classes and `private[pkg]` members were not tried. The architecture does not describe the
first two (7.4), and generated code can reach the third directly (10.6) **[A]**.

**The compiler checks macro output against the language's access rule** **[V]**. A macro therefore cannot be used to
reach private state outside the companion, and the macro's own expansion-site check only gives the better message
(section 8). That check is enforced after the macro has expanded, during compilation; it is not a property of
`Quotes` itself.

**The `Local` flag cannot be part of the rule** **[V]** (`q1-unchecked-jvm.txt`, `q2-inspect-tasty.txt`). Scala 3.9.0
marks a private `val`, `var` or `def` that is, so far, used only through `this` as `Local` (`private[this]`). It
clears the flag as soon as an access through another reference is type-checked, also one in macro output. Plain
constructor parameters carry `ParamAccessor | Local` permanently; `private val` constructor parameters never get it.
The pickled TASTy keeps the flags from before macro expansion: `version` is `Local` there. In `Infer`'s companion,
the flags printed by a macro expanded before the two accessors show `onlyThis`, `helper` and `neverUsed` as
`Local | Private`. Printed by one expanded after them, the same members show plain `Private`. The spike's
rule therefore excludes only `ParamAccessor` together with `Local`, which is exactly what the compiler refuses, and
renders visibility without the flag.

**In the bytecode** **[V]** (`q2-bytecode-scan.txt`), every private member the accessor uses becomes a public method
with a mangled name (`public long ext$OrderRecord$$id()`, `ext$OrderRecord$$id_$eq(long)`,
`ext$OrderRecord$$version()`). Private constructors become public (`public ext.Lonely(int)`); fields stay private.
Hand-written companion code that uses a private member presumably has the same effect (the compiler's
`ExpandPrivate` phase); the spike did not separate the two **[A]**. Scala source still cannot name these members, but
Java code can. The private `val version` stays a `private final` field that is only read through its
getter. No final field is written anywhere, so JEP 500 does not apply.

## 3. Question 2: mechanism

| Form | Where the accessor ends up | Lazy val? | Visible to the second pass? | Evidence |
|---|---|---|---|---|
| `class C … derives PrivateAccess` | `given derived$PrivateAccess: PrivateAccess[C]` in the companion; the compiler creates the companion if the source has none (Lonely, Sub) | **yes**: `Given \| Lazy`, a `VarHandle` and `MethodHandles.lookup()` in the companion's static initialiser | yes | `q2-inspect-tasty.txt`, `q2-bytecode-scan.txt` |
| explicit `given PrivateAccess[C] = PrivateAccess.derived` in the companion | `given_PrivateAccess_Money` | **yes**: `Final \| Given \| Lazy` | yes | same |
| `val access: PrivateAccess[C] = PrivateAccess.derived` in the companion | `access`, a static final field set in the companion's initialiser | no | yes | same (Box) |
| macro annotation `@privateAccessible` on the class, adding a `val` to the companion | a `val privateAccessor` in the bytecode | no | **no**: the member is absent from TASTy. Code in the same run gets "value privateAccessor is not a member of object annotuse.Ledger", and so does the second pass. Needs `-experimental` at definition and use ("class privateAccessible is marked @experimental"). Cannot create a missing companion | `q2-annotation-*.txt`, `q2-neg-annotation.txt` |

All rows **[V]**.

* **`derives` on a generic class** compiles, but the given is `given [A](using PrivateAccess[A]): PrivateAccess[Cell[A]]`,
  as the derivation rules for a type class of kind `*` prescribe **[Doc]** (Scala 3 reference, type class derivation).
  Every use then fails with "No given instance of type spike.pa.PrivateAccess[neggeneric.Cell[String]] … no implicit
  values were found that match type spike.pa.PrivateAccess[String]" **[V]** (`q2-neg-generic.txt`). Generic classes
  use the `val` form for the class applied to the upper bounds of their type parameters (`Box[Any]`, as in 10.5).
  Wildcard arguments are refused by the macro with that hint **[V]** (`q7-neg-misuse.txt`).
* **The lazy given.** The derived and the explicit given compile to the Scala 3.8+ lazy-val scheme. Its static
  initialiser runs `MethodHandles.lookup().findVarHandle(OrderRecord$, "derived$PrivateAccess$lzy1", Object)` **[V]**
  (`q2-bytecode-scan.txt`). 13.1 rule 2 forbids exactly this ("no alias given without parameters") in framework and
  generated code, and ADR-007 forbids calls of `MethodHandles.lookup` there. Here the code is the compiler's
  desugaring of `derives` in the author's companion, so neither rule applies by its scope, but the framework's opt-in
  causes it. It ran without any registration in the native image, on Scala.js and on Scala Native **[V]**.
* **Coding rules of 13.1 in the macro's output** **[V]** (`q2-bytecode-scan.txt`, all 11 accessor classes and the
  generated stand-ins):
  * no `invokedynamic`, no lazy-val machinery, no `ClassTag`, no `java.lang.reflect` or `MethodHandles`;
  * each operation is one `match` on literal indices, compiled to a `tableswitch`;
  * the default case calls a framework helper, so the macro emits no string concatenation.

  The `invokedynamic` sites in the fixture are all in hand-written code (string concatenation in `toString` and
  friends).
* **`-Xcheck-macros`.** Every project compiles with it. It found one real defect in the spike's first macro: helpers
  built quotes with the macro's outer `Quotes` instead of the `Quotes` of the splice they ran in. The failure was
  `ScopeException: Expression created in a splice was used outside of that splice`. The fix builds each dispatch body
  with its splice's own `Quotes` **[V]**.
* **Index agreement.** `Layout` holds the selection rule, the order (`Symbol.declarations`), the four index spaces and
  the layout text. It is written against `Quotes`, and the macro and the TASTy Inspector both hand one out. The
  inspector, standing in for the generator, ran the same `Layout.render` over the fixture's JAR. Its 11 layouts are
  textually identical to the 11 that the accessors report at run time, on all four platforms **[V]**
  (`q2-layout-agreement.txt`). That rests on two things: both sides run the same compiler version, which ADR-002
  already requires, and the rule ignores the `Local` flag (section 2).
* **What TASTy holds.** The given's right-hand side is the unexpanded call `spike.pa.PrivateAccess.derived[ext.OrderRecord]`,
  because inline expansion runs after pickling **[V]** (`q2-inspect-tasty.txt`). The generator therefore sees the
  opt-in and the class's own symbols, not the expansion.
* **Not invocable.** The rule marks inline methods and methods with by-name or repeated parameters as not invocable;
  none was exercised. The F-bounded `Box.max[C <: Comparable[C]]` was meant to be marked too, but the spike's check did
  not catch it. The macro instantiated `C` to its bound, the result passed `-Xcheck-macros`, and the call worked on
  every platform **[V]**. Whether that tree is sound was not examined (section 10).

## 4. Question 3: integration

The spike's sketch, hand-written where the generator would write code (`meta/`):

* **Detection** (`inspect/`) **[V]**. The generator runs the TASTy Inspector as today (ADR-002). For each described
  class it looks for a member of the companion whose type has the base type `PrivateAccess[C]`. That finds
  `derived$PrivateAccess`, `given_PrivateAccess_Money` and `access` alike; a class without such a member has no
  private dispatch. The name is read from TASTy rather than fixed, because the given's name depends on the form.
  `derives` always gives `derived$PrivateAccess`, a public member that the generated source can name as
  `C.derived$PrivateAccess` **[V]**.
* **Specification.** Private and protected members are listed like public ones, with their visibility. Each gets an
  ordinary dispatch index in the class's own index spaces, and the generator maps it to the accessor's index from
  `Layout`. The class records the layout text, or a hash of it, for the check below **[A]** (the spike writes a few
  spec lines, not the codec of ADR-024).
* **Generated class** (`meta/src/main/scala/ext/OrderRecord$$Reflection.scala`) **[V]**. Public cases dispatch as
  today. Private cases delegate: `case 1 => _root_.ext.OrderRecord.derived$PrivateAccess.get(0, target)`. The class
  also carries `PrivateAccess.checkedLayout[C]("<layout>")`, a macro call that recomputes the layout from the
  first-pass class at compile time of the generated file and fails if it differs, and a `verifyPrivateAccess()` that
  compares the same text with `accessor.layout` at run time.
* **SPI.** The dispatch methods are unchanged: private members are ordinary indices. One addition is needed: a hook
  such as `ClassMetadata.verifyPrivateAccess()`, called by the runtime once when it materialises a descriptor that has
  private members. One string comparison per class **[V]**.
* **Runtime.** `isAccessible` (7.3) becomes true for private members of opted-in classes. The availability report and
  diagnostics name the reason for the others ("private; the class does not derive PrivateAccess") **[A]**.
* **Where the accessor is read.** Reading `C.derived$PrivateAccess` on every call costs a lazy-val read per call.
  Keeping it in a field of the generated class (`OrderRecordCached$$Reflection`) is cheaper (section 5), but it
  initialises the companion object when the runtime first instantiates the generated class. That is on first use of
  the descriptor, not at registry assembly, so 13.1 rule 6 still holds **[A]**.
* **Inherited private members.** The subclass's companion cannot reach them, but the superclass's accessor works on a
  subclass instance **[V]** (Sub/Base). A subclass descriptor could delegate inherited private members to the
  ancestor's accessor; not designed here.
* **Platforms.** Nothing JVM-specific is involved: no `ServiceLoader`, no reflection, no proxies **[V]**.

## 5. Question 4: the persistence scenario

**Workload.** As in the prototype's 4.3 and 5.5:

* A row is an array of boxed values `(Long, String, Double, Boolean)`.
* (a) calls the public primary constructor of `Order`.
* (b) calls the private no-argument constructor of `OrderRecord` and sets its four private `var`s.
* Levels:
  * `direct`: hand-written code in the companion, the fastest possible.
  * `accessor`: the companion's `PrivateAccess` alone.
  * `SPI`: the generated class, as the runtime calls it, comparable with the prototype's `SPI` rows.
  * `SPI, field`: the accessor held in a field of the generated class.
  * `java.lang.reflect`: cached `Constructor`/`Field` objects with `setAccessible(true)`, HotSpot only; what the
    dynamic backend does underneath.

**How it was measured.**

* **Native image, Scala.js and Scala Native.** The prototype's timed loops (`spike.app.Bench`, copied from
  `ap0/dynamic-ext-app/…/Bench.scala`): rounds of at least 100 ms, 5 warm-up, 9 measured, median and range. Each
  workload is called through a `Function0`; the `direct (a)` row shows the loop's own cost.
* **HotSpot.** JMH with the prototype's settings: one fork, 5 × 1 s warm-up, 5 × 1 s measurement, `-prof gc`; Graal
  JIT (GraalVM's default) and C2.
* **Repetition and load.** The native image ran four times, JMH with Graal, Scala.js and Scala Native three times each, JMH with C2 once. Other sessions ran builds, tests and image builds on
  this machine throughout; `q4-load-timeline.txt` samples the busiest processes every few seconds. The tables report
  the cleanest run, whose direct rows and ranges show a quiet machine. All runs are in the evidence. Absolute numbers
  from different sittings are not comparable; the ratios within one run are the result.

### 5.1 HotSpot (JMH, Graal JIT)

ns per operation, score ± JMH's 99.9 % error. Run 2 is reported because it is the cleanest of three: its (a) `direct`
row, 6.3 ns, is close to the prototype's 5.6 and 5.8 ns, so the machine was in a comparable state. Runs 1 and 3 and
the C2 run are in `q4-summary.txt`. **[V]** (`q4-jmh-graal-2.txt`)

| Workload | direct | accessor | SPI, delegating | SPI, field | java.lang.reflect |
|---|---|---|---|---|---|
| (a) `Order` from a row, public constructor | 6.28 ± 2.21 | — | 6.33 ± 1.12 | — | — |
| (b) `OrderRecord` from a row: private constructor and 4 private `var`s | 5.74 ± 0.67 | 6.06 ± 1.19 | **8.29 ± 2.23** | **6.18 ± 0.80** | **34.12 ± 3.25** |
| get private `val version` | — | — | 1.43 ± 0.12 | 1.23 ± 0.20 | 5.02 ± 0.35 |
| set private `var amount` | — | — | 1.46 ± 0.07 | — | 7.23 ± 0.59 |

Allocation per operation (`gc.alloc.rate.norm`) **[V]**: 40 B for every hydration (the object itself), 0 for get
and set, at every level including reflection.

Run 3 agrees within the errors: (b) direct 7.18, accessor 5.98, SPI 8.37, SPI with field 6.47, reflection 33.92 ns.
Run 1 ran while another session built a native image and is not usable; its errors are as large as its scores.

**C2** (`-XX:-UseJVMCICompiler`, one run, `q4-jmh-c2-1.txt`) shows the same order with larger errors: (b) direct
6.34 ± 2.87, accessor 6.40 ± 1.03, SPI 10.68 ± 5.03, SPI with field 4.58 ± 2.54, reflection 35.46 ± 5.26. Getting
`version` costs 1.30 ns through the SPI and 2.95 ns through `Field.get`; setting `amount` 0.76 and 5.95 ns **[V]**.

### 5.2 Native image (timed loops)

ns per operation including the loop's own cost, as the prototype measured. Run 1 is the cleanest of four. The last
column is the lowest round of all four runs, a bound that interference cannot lower. **[V]**
(`q4-bench-native-image-<n>.txt`, `q4-summary.txt`)

| Workload | run 1, median (range) | run 2, median | lowest round, runs 1 to 4 |
|---|---|---|---|
| (a) `Order`: direct | 6.52 (6.40 to 6.75) | 6.59 | 6.39 |
| (a) `Order`: SPI, public constructor | 6.44 (6.36 to 7.46) | 6.71 | 6.36 |
| (b) `OrderRecord`: direct, companion code | 12.60 (12.50 to 14.86) | 12.68 | 12.05 |
| (b) `OrderRecord`: accessor | 12.57 (12.37 to 13.69) | 12.46 | 12.19 |
| (b) `OrderRecord`: SPI, delegating | **31.27** (30.79 to 32.03) | 35.13 | 30.79 |
| (b) `OrderRecord`: SPI, accessor in a field | **24.83** (24.51 to 25.28) | 28.58 | 24.50 |
| construct `OrderRecord()`: SPI | 10.25 (10.04 to 10.72) | 10.70 | 10.02 |
| set private `var amount`: SPI | 5.38 (5.28 to 5.52) | 9.18 | 5.28 |
| get private `var amount`: SPI | 10.17 (9.17 to 14.72) | 10.70 | 9.17 |
| get private `val version`: SPI | 7.76 (7.71 to 7.91) | 9.93 | 7.68 |
| get private `val version`: SPI, field | 7.36 (7.19 to 9.09) | 34.75 | 7.04 |

### 5.3 Scala.js and Scala Native (timed loops)

The lowest and highest median of three runs each; ns per operation including the loop **[V]**
(`q4-bench-js-<n>.txt`, `q4-bench-scala-native-<n>.txt`, `q4-summary.txt`).

| Workload | Scala.js, `fullLinkJS`, Node.js 26.4.0 | Scala Native, `release-fast`, Immix GC |
|---|---|---|
| (a) `Order`: direct | 0.82 to 0.89 | 7.17 to 7.54 |
| (a) `Order`: SPI, public constructor | 3.93 to 4.11 | 8.11 to 9.77 |
| (b) `OrderRecord`: direct, companion code | 4.77 to 9.23 | 8.25 to 9.05 |
| (b) `OrderRecord`: accessor | 3.33 to 7.40 | 16.29 to 18.79 |
| (b) `OrderRecord`: SPI, delegating | **40.48 to 41.19** | **27.31 to 28.56** |
| (b) `OrderRecord`: SPI, accessor in a field | 30.88 to 31.26 | 22.61 to 28.06 |
| get private `val version`: SPI | 15.25 to 15.58 | 6.48 to 7.31 |
| get private `val version`: SPI, field | 6.37 to 6.55 | 5.69 to 6.37 |
| set private `var amount`: SPI | 11.88 to 11.99 | 4.63 to 4.95 |

* **On Scala.js the delegation costs most**: 33 to 38 ns per row over the accessor alone, for five delegated calls.
  Reading the companion's lazy given is the largest part: `version` through the SPI costs 15.4 ns, through the field
  6.4 ns. JavaScript engines evidently do not inline the lazy-val read and the two levels of dispatch the way HotSpot
  does **[A]**.
* **On Scala Native the accessor alone is already twice the hand-written row** (16.3 against 8.3 ns). Its optimiser
  without LTO apparently does not inline across the accessor's virtual calls **[A]**.
* **Where the generated class runs in a JavaScript engine or in Scala Native,** holding the accessor in a field is
  worth it, and so would be collapsing the two levels into one.

### 5.4 Compared with the prototype

The prototype measured scenario (b) only once, cold, through the descriptor API: 1,000 rows in 9.03 ms on the JVM and
0.54 ms in the native image (`docs/ap0r/prototype-evidence/dynamic-optin-ext-checks-*.txt`) **[Doc]**. Its warm numbers
are per operation (its 5.5), so the comparison goes through them:

* **HotSpot, same run.** Through the generated class, scenario (b) costs 8.3 ns per row, or 6.2 ns with the accessor
  in a field. Hand-written code costs 5.7 ns. Cached `java.lang.reflect` with `setAccessible(true)`, the dynamic
  backend's mechanism without its dispatch, costs 34.1 ns: **4.1 to 5.5 times the accessor route** **[V]**. From the
  prototype's per-operation `SPI` rows, its dynamic backend would cost about 6.5 + 4 × 15.4 = 68 ns per row, and its
  static backend 5.9 ns for scenario (a), which this run reproduces with 6.3 ns **[A]**, derived from its sitting 2.
* **Native image.** Delegation adds 18.7 ns to the 12.6 ns of a hand-written row, about 3.7 ns per private call (five
  calls), or 2.5 ns with the accessor in a field **[V]**. In the prototype's sitting, the dynamic backend added about
  20 ns per call over direct code (construct 25.5 against 5.9 ns, set 23.8 against 2.4 ns), so one row of (b) would
  cost about 91 ns: 25.5 + 4 × 23.8, less the loop cost of 7.3 ns counted in each of the four set rows **[A]**. The
  static route's 31 ns is therefore roughly three times faster, but the two sittings differ: the prototype's (a)
  `direct` row was 12.1 ns, against 6.5 ns here.
* **Through the public API** both would pay the descriptor layer's 12 to 750 ns per call that the prototype measured
  (its open issue 2) **[Doc]**. That layer, not the backend, would set the throughput an ORM sees until it is fixed.

### 5.5 What the numbers say

* The accessor itself costs what hand-written companion code costs on HotSpot and in the native image, twice that on Scala Native, and less on Scala.js **[V]**: one
  virtual call and one `tableswitch` per member.
* The generated class adds a second virtual call and switch per member, plus the read of the companion's lazy given.
  Holding the accessor in a field of the generated class removes the given's read. That saves 2 ns per row on
  HotSpot and 6.4 ns in the native image **[V]**, at the price of initialising the companion when the generated class
  is instantiated (section 4).
* Throughput of scenario (b) through the SPI, at these numbers: about 120 million rows per second on HotSpot and
  32 million (40 million with the field) in the native image, single-threaded **[V]**.

## 6. Question 5: platforms

| Platform | Build | Checks | Evidence |
|---|---|---|---|
| HotSpot (GraalVM JDK 25.0.4.1) | sbt `app/run` | 14 of 14; reflective construction of `ext.OrderRecord` succeeds (control) | `q5-checks-jvm.txt` |
| Native image | `native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces`, no `reachability-metadata.json` anywhere on the class path; 24 to 61 s, 13.6 MiB; the builder lists 89 types and 336 methods registered for reflection, its own and the JDK's and Scala's internals (the prototype's static image: 93 and 340) | 14 of 14, every line identical to HotSpot; reflective construction of `ext.OrderRecord` fails with `MissingReflectionRegistrationError` | `q5-native-image-build.txt`, `q5-checks-native-image.txt` |
| Scala.js 1.23.0, Node.js 26.4.0 | `fastLinkJS` for the checks, `fullLinkJS` for the benchmark | 14 of 14; differs from HotSpot only in two lines, where JavaScript prints `249750` and `0` for the doubles `249750.0` and `0.0` (Scala.js semantics of `Double.toString` **[Doc]**) | `q5-checks-js.txt`, `q5-platform-comparison.txt` |
| Scala Native 0.5.13 | debug mode, Immix GC, MSVC linker, for the checks; `release-fast` for the benchmark | 14 of 14, every line identical to HotSpot | `q5-checks-scala-native.txt` |

All rows **[V]**. The layouts printed on the four platforms are identical (`q2-layout-agreement.txt`). The native
image's control line shows that no reflection registration for `OrderRecord` exists in the image. The spike's first
image still contained a reflective benchmark workload on a class literal, which the builder may have registered on its
own. That workload now lives in a separate main (`JvmBench`) that the image does not contain **[V]**.

## 7. Question 6: incremental compilation

`scripts/zinc-experiments.ps1` applies four edits to `OrderRecord`. Before each edit it compiles the restored state.
It ran on an sbt server with a fresh, private action cache, because sbt 2 replays cached compile results, failures
included, for inputs it has seen. A first attempt against the shared cache showed the cache, not Zinc (`README.md`,
"Notes").

| Edit | What Zinc recompiled | Run with the layout check | Run without it (`--no-verify`) | Generated class compiled again, not regenerated |
|---|---|---|---|---|
| A: rename `private var customer` to `client` | `Persistence.scala` only (class, companion and its expansion); **not** the generated class, not the app | `StaleAccessorException`: "the generated metadata expects the layout [… p1 private customer …], the accessor in the companion was expanded for [… p1 private client …]; compile again" | correct results: indices and types unchanged, only the specification's name is stale | compile error: "stale generated metadata for ext.OrderRecord: the generator recorded the private layout … but the class as compiled now has … Run the generator again." |
| B: retype `amount: Double` to `BigDecimal` | the same | `StaleAccessorException` | `ClassCastException: class java.lang.Double cannot be cast to class scala.math.BigDecimal` | compile error, as above |
| C: insert `private var discount: Double` before `amount` | the same | `StaleAccessorException` | the amount is written into `discount` without error, then `ClassCastException: class java.lang.Boolean cannot be cast to class java.lang.Double` | compile error, as above |
| D: insert `private var archived: Boolean` after `paid` | the same | `StaleAccessorException` | **wrong value, no error**: `version false` (it reads `archived`) | compile error, as above |

All rows **[V]** (`q6-<edit>-<step>.txt`; `q6-0-baseline.txt` and `q6-9-restored.txt` show the state before and after).

* **The companion's expansion is never stale.** A companion must be in the same source file as its class, so Zinc
  recompiles both together and the macro expands again **[V]**.
* **The generated class is stale until the generator runs again.** Zinc does not count private members as part of a
  class's API, so a change to them invalidates nothing in other files **[V]**. In the production build the generator
  reads TASTy, which changes with every private member, so it would rewrite `C$$Reflection` and the second pass would
  compile it **[A]**; this spike has no generator to show it. If the generator ever misses such a change, the
  compile-time check fails the build, and the run-time check fails the first use of the class's descriptor. Without
  either check, edit D shows a silent wrong value.
* **The check is cheap.** It is one string comparison per class at run time, plus one macro expansion per generated
  class at compile time. A hash of the layout would do as well **[A]**.

## 8. Question 7: ergonomics

What the author writes, compared with the prototype's dynamic backend:

```scala
// static backend, this spike: one clause; the companion is created if missing
final class OrderRecord private () derives PrivateAccess:
  private var id: Long = 0L
  ...

// a generic class: the accessor for the class applied to its upper bounds
object Box:
  val access: PrivateAccess[Box[Any]] = PrivateAccess.derived

// dynamic backend, docs/ap0r/prototype.md 4.1: an annotation, plus the build's opt-in
@privateAccess
final class OrderRecord private ():
  ...
```

Both are one line in the class. The dynamic backend also needs `reflectionDynamicExtensions := true` and the dynamic
backend selected in the build. The static form needs neither, but it makes members public in the bytecode (section 2).

| Situation | What happens | Evidence |
|---|---|---|
| No opt-in | the generator finds no accessor; private members stay metadata only, with a reason **[A]**. Generated code that referenced a missing accessor would not compile: "value derived$PrivateAccess is not a member of object negmissing.Plain" **[V]** | `q7-neg-missing.txt` |
| `PrivateAccess.derived` outside the companion (another object, another class's companion, inside the class itself, for a class without a companion) | the macro's message: "PrivateAccess.derived[Vault] must be expanded in the companion object of ext.Vault, the only place outside the class that may access its private members; it is expanded in negmisuse.Elsewhere$._$macro. Write `derives PrivateAccess` on the class, or `given PrivateAccess[Vault] = PrivateAccess.derived` in `object Vault`." **[V]**. Without the macro's check the compiler still refuses (section 2) | `q7-neg-misuse.txt` |
| A trait | "PrivateAccess: negtrait.Named is a trait; private access is for classes" **[V]** | `q7-neg-trait.txt` |
| `derives` on a generic class | the declaration compiles; every use reports a missing `PrivateAccess[String]` **[V]**. Not helpful; an `@implicitNotFound` text on `PrivateAccess`, or a refusal in the macro when it expands for an abstract type argument, would say what to do **[A]** | `q2-neg-generic.txt` |
| Wildcard type arguments (`PrivateAccess[Pair[?, ?]]`) | "… has wildcard type arguments; derive the accessor for the class applied to the upper bounds of its type parameters, e.g. PrivateAccess[Pair[Any, Any]]" **[V]**. The spike's first macro crashed here with an `AssertionError`; production needs such guards for every unusual type | `q7-neg-misuse.txt` |
| A constructor parameter without `val` the author expected to reach | silently not in the layout; the generator would report it **[A]** | `q1-unchecked-jvm.txt` |
| The macro annotation without `-experimental` | "class privateAccessible is marked @experimental … may only be used under experimental mode" **[V]** | `q2-neg-annotation.txt` |

## 9. Contradictions with the architecture document and the reports

* **ADR-008 and 10.6** state that "`private` and `protected` members never get accessors" and list private accessors
  as explicitly unsupported (16.6). This spike provides them, through the route that 10.6 itself names. ADR-008's
  principle ("no mechanism bypasses access control") still holds: the accessor uses the language's companion access,
  and the compiler checks it **[V]**. Adopting it needs a revised ADR.
* **13.1 rule 2 and ADR-007** forbid alias givens without parameters, and calls of `MethodHandles.lookup`, in
  framework and generated code. The recommended opt-in, `derives`, produces exactly such a given, whose initialiser
  calls `MethodHandles.lookup()`. It does so in the author's companion, written by the compiler (section 3).
* **The prototype** (`docs/ap0r/prototype.md` 1.1 and 4.3) says scenario (b) is not possible with the static backend.
  That holds without an opt-in only.
* **The brief** speaks of a well-known name for the accessor. `derives` gives a fixed name (`derived$PrivateAccess`);
  the other forms do not, so the generator reads the name from TASTy.
* **The brief** lists `private[this]` as its own category. In Scala 3.9.0 it is the same as `private`, with a warning.

## 10. Open issues

1. **The generator side is a sketch.** The spike writes `C$$Reflection` by hand and runs `Layout.render` in a separate
   inspector program. Still to do in the generator: the spec record for visibility and layout, the mapping of indices,
   the reasons for members that are not reachable, and the availability report.
2. **The lazy given** (sections 3 and 9): accept it in the author's companion, or recommend the `val` form, or both.
3. **F-bounded methods**: `Box.max[C <: Comparable[C]]` was invoked with `C` instantiated to a bound that still refers
   to `C`. It passed `-Xcheck-macros` and worked, but the tree was not examined; until then such methods should be
   marked not invocable, as the static renderer does (10.5).
4. **Not exercised**: by-name, repeated and defaulted parameters of private methods, multiple parameter lists,
   `using` clauses, `private[pkg]` members, annotations on private members (8.4, 8.7), opaque types in private
   signatures, enums.
5. **Inherited private members** (section 4): delegation to the superclass's accessor is possible but not designed.
6. **HotSpot numbers** come from a busy machine (section 5); repeat them on a quiet one.
7. **Size and build time** of the accessors were not measured beyond their class files: 2.4 to 3.6 KB per class on the
   JVM, against 2.2 to 3.6 KB for the generated classes **[V]** (`target/` after `app/compile`).
8. **Generated-class identity of the module list**: the spike's `Modules` maps names to `new C$$Reflection()`, a
   stand-in for `MetadataModule.load` and the platforms spike's module list; nothing new there.

## 11. Reproduction

See [`spikes/private-access/README.md`](../../spikes/private-access/README.md): one command per evidence file, and the
two shell variables that Scala Native and the incremental experiments need.
