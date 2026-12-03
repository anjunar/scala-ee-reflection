# Phase 6a: the type system and the renderer before the API/ABI freeze

| | |
|---|---|
| Date | 2026-12-03 |
| Scope | Session 6a-T of phase 6: milestone 6 of phase 4 (the renderer's "at first" limits of 16.6 and ADR-026: opaque types in parameters, F-bounds, higher-kinded class and method type parameters with R112 and R113, lower and upper bounds, top-level definitions); P1 of phase 4 (Q-7, signature skeletons by default); `null` for value-class parameters (10.3); `@unreflected` on members (9.1); P8 of phase 2 (defaults of an occurrence written through a secondary constructor); CDI requirements RR-23 (built) and RR-13 (decided); corrections to 6.3, 6.10, 7.4, 10.3, 10.5, 16.6 and 19 |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB, shared with other sessions; Oracle GraalVM 25.3 (JDK 25), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the static set), Scala.js with Node.js as in the Scala.js core |
| Branch | `claude/phase6a-types-2b42b0`, cut from `master` at `5345ed4` (ABI 4); `master` did not move during the work; commits in section 15 |
| Status | **Done.** Work items 1 to 6 built or decided (section 1), code final at `e1436c0`; every check green with Scala 3.9.0 and 3.10.1, on the JVM, in native images and on Node.js; CI run 47170066229 green on Linux and Windows; every size budget of 14.4 met, the JVM bootstrap budget not determinable on the shared machine (open issue 7); no ABI change. `master` `fc08cd7` (revision 11, 6a-X) merged into the branch and verified again (section 16). Nothing merged into `master` |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/types/`](evidence/types/) as `.txt` files.
`docs/ARCHITECTURE.md`, every earlier report and its evidence, `spikes/**` and the other repositories were not changed;
`scala-ee-cdi/docs/ARCHITECTURE.md` was read only. Nothing was merged into `master`; only this branch was pushed.
`publishLocal` was not run. Every decision below was taken as recommended, by the owner's instruction of 2026-12-03
("nimm bei jeder Entscheidung deine eigene Empfehlung und frag nicht nach"); each names the alternative it rejects.

**ABI.** No ABI version changed: everything is additive under ABI 4 and format 2 (section 9). Two extension records are
new, `x N` (value classes) and `x K` (the constructor an annotation occurrence calls); a reader without them skips them
and behaves as before. The module index is unchanged. Session 6a-P, which changes the index format, was told the
sub-tags in the shared notes (`6a-T-codec-subtags.md`).

## 1. Result

| Work item | Result | Where; evidence |
|---|---|---|
| 1. Milestone 6 of phase 4: the renderer's limits of 16.6 and ADR-026 | **Built** **[V]**: F-bounds, higher-kinded class and method type parameters, lower and upper bounds, bounds on other type parameters (generic helpers); opaque parameter types (CDI RR-20, `neg.Thermo` proxyable); top-level definitions (one wrapper object per file); R112 gone from the corpus, R113 lifted where a lambda to `Nothing` serves. Refinements stay unsupported (decided). Corpus warnings R101/R112/R113 before and after: scala-library 590 → 31, scala3-compiler 589 → 423, scalatest-core 236 → 227; R113 14 → 0 | 2; `phase4-checks-jvm.txt`, `corpus-reasons.txt` |
| 2. P1 / Q-7: signature skeletons on by default | **Built** **[V]**: `--signature-skeletons` defaults to `true`, `false` keeps the smaller output; golden files regenerated; native budget met (402.2 bytes per member synthetic, median 422.8 realistic) | 3, 11; `golden-diff.txt`, `measurement/` |
| 3. `null` for value-class parameters (10.3) | **Built** **[V]**: rejected with `ArgumentTypeException` (`… of value class X does not accept null`) for parameters, property values and type parameters bounded by a value class, by the shared runtime on every platform | 4; `phase4-checks-jvm.txt`, `phase4-native.txt`, `js-conformance.txt` |
| 4. `@unreflected` on members (9.1) | **Built** **[V]**: the member is not described, one R122 info per member | 5; `phase4-checks-jvm.txt` |
| 5. P8 of phase 2: defaults through a secondary constructor | **Built** **[V]**: the occurrence records the constructor it calls (`x K`), the runtime merges that constructor's defaults | 6; `phase4-checks-jvm.txt`, `api-tests.txt` |
| 6. CDI requirements | **RR-23 built** **[V]** (no annotation is copied from a Java-defined element); **RR-13 decided, not built** (CDI keeps raw classes in `@Typed`); RR-20 built with item 1 | 7 |
| 7. Contradictions to 6.3, 6.10, 7.4, 10.3, 10.5, 16.6, 19 | **Proposed**: old and new sentences, plus 6.5, 8.1, 9.1 and the phase-4 report | 12 |

| Requirement of every phase | Result | Evidence |
|---|---|---|
| Conformance suite green on the JVM and in a native image | **Met** **[V]**: every check of `verify-static` on the JVM and in native images, phase-4 lines identical | 10 |
| On Linux and Windows | **Met** **[V]**: CI run 47170066229 on `e1436c0`, every job green on `ubuntu-latest` and `windows-latest` | 14 |
| For Scala 3.9 LTS and the current Next release | **Met** **[V]**: `verify-static` with 3.9.0 and 3.10.1 locally, the golden test byte-identical; the CI job "Scala Next 3.10.1" green | 10, 14 |
| No new forbidden-API finding | **Met** **[V]** (0 violations, 14 exempt findings, as before) | 10 |
| Every unsupported construct of the phase covered by a negative test | **Met** **[V]**: refinements in a parameter (`Forms.refined`, R101 with reason), a class whose literal cannot be written (R113, unit test of `Renderer.literalArgument`), `null` for value classes, `@unreflected` members, the Q-7 answers with and without skeletons | 2 to 5 |
| The budgets of 14.4 | **Met** **[V]** for every size budget (native metadata per member, class file and source per class) and, at the median, the build times; the JVM bootstrap added by the index could not be measured on the loaded machine (open issue 7) | 11 |

## 2. Milestone 6 of phase 4: the renderer's limits

Commits `e39d499` (generic helpers, opaque parameters, top-level wrappers) and `fb50694` (R113, erased definitions).

**The cause of the limits.** A direct dispatch case instantiates every type parameter at its upper bound (10.5). That
fails to type-check for an F-bound (`max[T <: Ordered[T]]` has no `Ordered[?]` that is an `Ordered` of itself), for a
higher-kinded parameter (no proper type is its bound), for a parameter with a lower and an upper bound once other
parameters are fixed, and for a bound that names another type parameter. Phase 1 therefore marked such members not
invocable (R101; R112 for properties of a class with a higher-kinded parameter).

**Generic helpers.** Such a member is now dispatched through a private polymorphic method of the metadata class, its
helper, which declares the class's and the member's type parameters with their declared bounds, casts the target and
the arguments to types written in terms of them, and calls the member with them as explicit type arguments
(`Generic.scala`):

```scala
private def `invoke$0`[M0 <: _root_.java.lang.Comparable[M0]](target: _root_.scala.Any, args: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
  target.asInstanceOf[_root_.ext.Ranking].max[M0](args(0).asInstanceOf[M0], args(1).asInstanceOf[M0])

private def `invoke$1`[M0[L0_0] <: _root_.scala.collection.Iterable[?]](target: _root_.scala.Any, args: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
  target.asInstanceOf[_root_.ext.Ranking].sizeOf[M0](args(0).asInstanceOf[M0[_root_.scala.Int]])
```

(golden file `ap0/ext-metadata/src/main/scala/ext/Ranking$$Reflection.scala`.) The dispatch case calls the helper
without type arguments: the compiler instantiates each by its lower bound, which satisfies every bound, and inside the
helper the parameters are abstract, so every cast erases to the erasure of its bound, as the compiler's own call would.
No cast to `Nothing` and no result of type `Nothing` is written (they would throw). Only members whose direct case does
not type-check get a helper; every other member's code is as before, and the golden files of the fixtures without such
members are unchanged but for the type documents of section 3. A member of a class with a higher-kinded parameter
takes a helper whenever it needs a target; constructors (`construct$n`), getters, setters and `copy`-based updates
take helpers as methods do. The validation (10.3) checks the erasure of each parameter's bound, so `sizeOf` rejects a
value outside `Iterable` before the helper's cast **[V]** (`phase4-checks-jvm.txt`).

**Names.** A helper's name holds a `$` and is written in backticks, as the metadata class's own name is; its type
parameters are `C0`, `M0` and lambda parameters `L0_0`, which hold none, because Scala 3.9 warns about a type parameter
whose name holds a `$` even in backticks (E230) **[V]**. A type lambda inside a type argument is written without
variance annotations (Scala allows them only in a type definition); the corpus found 116 such compile errors in
scala-library's second pass before this was fixed **[V]**. Decided as recommended; rejected: a cast to a type with
wildcards (`Ordered[?]`), which does not satisfy an F-bound, and dropping F-bounded members from dispatch.

**Opaque parameter types (CDI RR-20).** A parameter whose type is an opaque type of the module, applied or not, takes
the erasure of the opaque type's underlying type as its run-time class (the translucent super type; `Celsius =
Double` gives `double`), so validation rejects `null` and a wrong class as for the underlying type, and the dispatch
case casts to the opaque type, which only generated code inside the opaque type's scope could not do; outside it the
cast to the opaque type is a cast to its upper bound **[V]**: `warmer(Celsius(20.0), 1.5)` is `21.5`,
`codeLength(Code(a, b))` is `2`, `null` and a `String` are rejected (`phase4-checks-jvm.txt`). The value passes through,
as 10.3 says. The proxy side, 6a-P's: `neg.Thermo`, whose method takes an opaque type and was the negative check's
example of R131, is proxyable now; the negative check lists it among the registered shapes and its generated proxy
class compiles (`build.sbt`, `ap0Phase5Negative`) **[V]**: "registered exactly the proxyable [neg.Fine], …, [neg.Thermo], …" (`verify-static-3.9.0.txt`, step phase5-static). Decided as recommended; rejected: run-time class
`Object` for every opaque parameter, which would let any value through the validation to a `ClassCastException` in
generated code.

**Top-level definitions.** The wrapper of a file's top-level definitions, `p.<file>$package` (binary name
`p.<file>$package$`), is described as an object of its own when it declares a public term: its `val`, `var`, `def`,
extension methods and defaults, members invoked through the wrapper object; one descriptor per file, so that a package
with several files has several (`p4.TopLevel$package`, `p4.TopLevelMore$package`); a private definition is not
described **[V]**. The wrapper's name is writable in source with Scala 3.9.0 and 3.10.1 (`_root_.p4.TopLevel$package`,
`classOf[_root_.p4.TopLevel$package.type]`) **[V]**, which contradicts the phase-4 report ("the binary name is not
writable in source"): see section 12. It is found by `registry.findObject("p4.TopLevel$package")` and in
`classes`; the golden oracles of `ap0-ext` and `ap0-phase1` gained one wrapper each (`ext.TopLevel$package`,
`p1.Categories$package`). Decided as recommended; rejected: calls through the package path (`p4.twice(4)`), which
resolve overloads across all files of the package, so a descriptor per file could dispatch to another file's member,
and a descriptor per package, which no class literal names.

**Higher-kinded classes: R112 and R113.** A property of a class with a higher-kinded type parameter is read through a
getter helper: R112 for that reason is gone (59 in scala-library before). A class whose higher-kinded parameter is
bounded by the class's own parameters (`+CC[x] <: IterableOps[x, CC, CC[x]]`) had no metadata class, because not even
`classOf[C[?, ?]]` type-checks for it (the compiler's recursion limit) **[V]**. Its literal is now written with a lambda
of the parameter's arity to `Nothing`, `classOf[IterableFactoryDefaults[?, [L0_0] =>> Nothing]]`, which meets every
upper bound **[V]** (`r113-probe.txt`: five scala-library classes compile with it, `?` fails). The same argument types
a target where a direct case needs one (`Emitter.describedType`); members that use the parameter go through helpers.
R113 stays for a parameter whose own parameters are higher-kinded or that has a lower bound, where the lambda to
`Nothing` is not enough (`Renderer.literalArgument`). Fixture `p4.Seqish`, of the shape of `IterableFactoryDefaults`:
described, its members read and invoked on a `Box1` **[V]**. Corpus: all 14 R113 classes of scala-library are
described and compile, among them `IterableFactoryDefaults`, `MapFactoryDefaults`, `SortedMapOps`,
`immutable.MapOps` and `EvidenceIterableFactoryDefaults`; no class of the corpus keeps R113 **[V]**. A unit test pins
the arguments `Renderer.literalArgument` writes and where it keeps R113 (`RendererSuite`). Decided as recommended;
rejected: `Class.forName` for such classes (dynamic loading, ruled out by ADR-026) and leaving them undescribed.

**Java classes.** The helpers serve Java methods alike: `p2j.Bean.max`, `<T extends Comparable<T>> T max(T, T)`, was
the phase-2 check's example of an F-bounded method that is not invocable; it is invocable now, `max("a", "b")` is
`"b"` (check 17 of the phase-2 checks, updated) **[V]**.

**Erased definitions.** The corpus run found that a described wrapper may declare `erased` definitions:
`scala.compiletime.erasedValue` is `erased`, and a dispatch case that calls it does not compile ("declared as
`erased`, but is in fact used") **[V]**. An `erased` member, and a method with an erased parameter, is now described,
not invocable or readable, with the reason "erased definition or erased parameter", as an inline method is.

**Refinements stay unsupported** (decided before this work, 16.6): a parameter `p: Pet { def name: String }` keeps
R101 with its reason **[V]** (`Forms.refined`).

**Corpus diagnostics per reason** **[V]** (`corpus-reasons.txt`; warnings R101, R112, R113 of the corpus run;
"before": `master` at `5345ed4`; "after": the head of this branch):

| Reason (categories of the phase-4 report, section 7) | scala-library | scala3-compiler | scalatest-core |
|---|---|---|---|
| Class type parameter higher-kinded: methods (R101) | 365 → 0 | 0 → 0 | 0 → 0 |
| Class type parameter higher-kinded: properties (R112) | 59 → 0 | 0 → 0 | 0 → 0 |
| Class without class literal (R113) | 14 → 0 | 0 → 0 | 0 → 0 |
| Type parameter bound outside the subset: methods | 39 → 1 | 3 → 3 | 37 → 28 |
| Type parameter bound outside the subset: constructors | 16 → 0 | 0 → 0 | 0 → 0 |
| Method type parameter with a lower and an upper bound | 1 → 0 | 24 → 0 | 0 → 0 |
| Refinement in a parameter type: methods | 3 → 4 | 42 → 43 | 0 → 0 |
| Refinement in a parameter type: constructors | 0 → 0 | 14 → 14 | 0 → 0 |
| Other parameter type outside the subset: methods | 32 → 11 | 349 → 219 | 28 → 28 |
| Other parameter type outside the subset: constructors | 50 → 0 | 24 → 11 | 0 → 0 |
| Generic member of an ancestor without descriptor (milestone 5) | 5 → 5 | 87 → 87 | 135 → 135 |
| Flattened overload (milestone 5) | 0 → 0 | 6 → 6 | 28 → 28 |
| Context function result or property type | 0 → 0 | 29 → 29 | 0 → 0 |
| Type parameters after a term clause | 3 → 3 | 7 → 7 | 0 → 0 |
| Experimental, compile-time-only or inaccessible | 1 → 4 | 3 → 3 | 8 → 8 |
| Other (intrinsics, erased, self type of a constructor's class) | 2 → 3 | 1 → 1 | 0 → 0 |
| **Warnings R101, R112, R113** | **590 → 31** | **589 → 423** | **236 → 227** |

All diagnostics (warnings and infos): scala-library 1,041 → 493, scala3-compiler 1,868 → 1,687, scalatest-core
364 → 355. Described classes: scala-library 1,537 → 1,557 (the 14 former R113 classes and six wrappers), scala3-compiler
2,786 → 2,791 (wrappers); every second pass compiles **[V]** (`corpus-reasons.txt`, `corpus.txt`). The rise of
"experimental" in scala-library is the wrapper `scala.compiletime.package$package`, whose `uninitialized` and
`deferred` are compile-time-only; "refinement" rises by one where a member that was not invocable for an earlier reason
now reports its refinement.

What remains: refinements (also in bounds: scalatest-core's 28 `T <: AnyRef { def size: Int }`); in scala3-compiler's
230 other parameter types, 104 type members of a self type (`TreeInfo.this.Tree`), 51 context function types inside a
parameter type, 10 abstract type members and about 65 path-dependent or inaccessible types (`Value`, `Ref | RefSet`,
`SpecGroup`); the members of milestone 5 (generic members of ancestors without descriptor, flattened overloads), which
stays after 1.0 (decision P7 of phase 4). R109 grows by two in scala-library: members that are invocable now whose
default getters take type parameters (7.4) **[V]**.

## 3. P1 / Q-7: signature skeletons by default

Commit `fb8b8ce`. `--signature-skeletons` defaults to `true` (`Generator.Options`, `Extractor`, `Main`), as the owner
decided on P1 of phase 4; `--signature-skeletons false` gives the smaller output of before, and
`AP0_SIGNATURE_SKELETONS=false` switches it off for every fixture and the corpus run (inverted from phase 4's `true`).
No new plugin setting: `reflectionGeneratorOptions ++= Seq("--signature-skeletons", "false")` does it.

**Checks.** The two Q-7 checks of the phase-4 checks expected the answers without skeletons. With them:
`unify(Repository[T <: User], Repository[String])` is `Mismatched` (was `Undecided`), and `ArrayBuffer[String]` against
`collection.Seq[String]` is `Yes`. The phase-4 check compared `ArrayBuffer[String]` with `Seq[String]` and said "the
compiler says yes"; `Seq` is `scala.collection.immutable.Seq`, which `ArrayBuffer` does not extend, and the algebra
now answers `No`. The check asks the compiler itself now (`scala.compiletime.testing.typeChecks`): `true` for
`collection.Seq`, `false` for `Seq` **[V]** (`phase4-checks-jvm.txt`). Correction proposed for the phase-4 report's
RR-8 paragraph (section 12).

**Golden files.** Every fixture's type document grows: `ap0-domain` from 2 declarations (271 bytes) to 48 (12,322
bytes), `ap0-app` from 0 to 8 (860 bytes), the others by 4 to 9 declarations **[V]** (`golden-diff.txt`). Nothing else
of the golden files changes with P1.

**Cost.** The type documents of the corpus grow from 293, 775 and 54 declarations (44,914, 77,530 and 9,824 bytes) to
562, 1,115 and 297 (117,518, 156,411 and 90,787 bytes) for scala-library, scala3-compiler and scalatest-core
**[V]** (`corpus.txt`; phase 4 measured the same sizes with the option, `docs/phase4/evidence/m4-corpus-signature-skeletons.txt`
**[D]**). The generator's time did not change measurably in phase 4's runs with and without the option (15.0 against
16.2 s, 22.9 against 23.2 s, 28.2 against 29.2 s **[D]**); this work's corpus runs, on a machine shared with other
sessions, vary by more than that between runs of the same code and are not compared. The native budget with skeletons
on by default is in section 11.

## 4. `null` for value-class parameters (10.3)

Commit `36bfa6f`. Scala does not reject `null` for a value-class parameter: the generated unboxing of
`args(0).asInstanceOf[Grams]` turns `null` into the zero value (`Grams(0.0)`), also for `G <: Grams` instantiated at
its bound **[V]**; 10.3's assumption of a `NullPointerException` was wrong (section 12). The rule now is the
primitive one: the token decides. A parameter, a property's value and a type parameter bounded by a value class reject
`null` with `ArgumentTypeException`: "p4.Scales.heavier(a: Grams, b: Grams): parameter 'a' of value class p4.Grams
does not accept null" **[V]**. An `Option[Grams]` is a reference and accepts `null`. The generator records which
parameters reject it in an `x N` record (section 9); the runtime's `ValueCheck` treats them as primitives in the fast
path and `Validation.value` throws in the slow path, in the shared runtime, so Scala.js and native images behave alike
**[V]** (the five value-class lines of the phase-4 checks pass in a native image and on Node.js with fastLinkJS and
fullLinkJS: `phase4-native.txt`, `js-conformance.txt`). Decided as recommended; rejected: a new exception type (an API addition just before the freeze,
for a case `ArgumentTypeException` already names), and leaving the zero value.

## 5. `@unreflected` on members (9.1)

Commit `0201826`. `@unreflected` on a `val`, `var`, `def`, a secondary constructor or a primary-constructor parameter
with `val` or `var` leaves the member out of the descriptor; a left-out getter takes its setter along, and a member
flattened from an ancestor that carries it is left out in the subclass too. Each member gets one info R122, "member
`level` of p4.Partly is not described: @unreflected (9.1)", in the build output and in `reflectionReport` like every
diagnostic **[V]** (`phase4-checks-jvm.txt`, fixture `p4.Partly`). `@unreflected` on the primary constructor leaves it
out as a private one is: no constructor, and the constructor `val`s keep no constructor parameter, which 7.3 already
allows where the primary constructor is not described; `copy`-based updates do not need it **[V]** (fixture
`p4.Closed`). Decided as recommended; rejected: a warning (the user asked for it), ignoring the annotation on the
primary constructor, and an error for a member that other members' generated code uses (none does: every case is
independent).

## 6. P8 of phase 2: defaults through a secondary constructor

Commit `ab5a184`. An annotation occurrence written through a constructor other than the primary one records it:
`AnnotationSpec.constructor` holds that constructor's `SymbolId` (empty for the primary constructor). The generator
records the known defaults of every constructor of an annotation class, not only of the primary one: Scala lets only
one overloaded alternative define defaults, so the default getters `$lessinit$greater$default$n` belong to the one that
has some. The runtime's `values` merges the defaults of the constructor the occurrence calls
(`registry.annotationDefaults(type, constructor)`, cached per constructor) **[V]**:

| Occurrence | `values` before | `values` now |
|---|---|---|
| `@Weight` (primary, defaults `grams = 5, unit = "g"`) | `grams = 5, unit = "g"` | the same |
| `@Weight(kilos = 2.5)` (secondary `this(kilos: Double)`) | `kilos = 2.5, grams = 5, unit = "g"` | `kilos = 2.5` |
| `@Span(1, 2)` (primary without defaults) | `from = 1, to = 2` | the same |
| `@Span(length = 3)` (secondary `this(length: Int, label: String = "span")`) | `length = 3` | `length = 3, label = "span"` |

The record is one per class, `x K (nat:occurrence sym:constructor)+`, written after the last member and only for a
class with such an occurrence; an occurrence is named by its position in the order of `AnnotationSpec.instance`,
which the generator's numbering of typed instances and the codec now share (`SpecCodec.mapAnnotationOccurrences`).
The phase-2 fixture `p2.Overloads` has seven such occurrences (`@Over`, `@Twin` and `@specialized` through secondary
constructors); its golden file gains the record and nothing else **[V]** (`golden-diff.txt`). Nested annotations
(`AnnotationValue.Nested`) hold explicit arguments only, as before. Decided as recommended; rejected: records at each
annotation's place as `x t` and `x q` do (six forms, one per kind of place, for a rare case), and the cheap rule of the
phase-2 report (merge only if every explicit name is a primary parameter), wrong for overloads that share names.

## 7. CDI requirements

**RR-23** (no R102 for the compiler's `@throws` on an override of a Java method) — built, commit `0201826`. The
warning did not come from the override: 8.7's inheritance copied the `@throws[Exception]` that the class-file reader
puts on the Java method `AutoCloseable.close` into every `close()` of a Scala class, and the copy has no typed instance
(its argument is a type argument) **[V]**. Rule now: nothing is copied from a Java-defined ancestor element. ADR-022
already models no Java annotation, and the Scala annotations on Java elements are the class-file reader's artefacts.
`p4.Closer.close` has no annotation and no R102; a `@throws` written in source (`p4.Thrower.read`) stays declared, with
its R102 **[V]** (`phase4-checks-jvm.txt`). Decided as recommended; rejected: suppressing R102 when the occurrence has
no source position, which would keep a copied annotation nobody wrote.

**RR-13** (annotation type arguments) — decided, not built. CDI keeps `@Typed(classOf[A], classOf[B])` with raw classes
(its 4.2), which the argument subset of 8.6 already carries as `ClassRef`, so RR-13 is "not needed" by CDI's own
words. Adding `typeArguments` to `AnnotationData` before the API freeze, for no consumer, would widen the frozen API;
should the owner prefer `@Typed[A | B]` later, it is an additive record of the annotation, like `x t`. Decided as
recommended; rejected: building it now.

**RR-20** (invocable signatures with opaque types) — built with milestone 6 (section 2).

## 8. Platforms

Everything of this work is generated code and shared runtime code; no platform has its own path **[V]**:

| Platform | Check | Result |
|---|---|---|
| JVM | phase-4 checks (`ap0Phase4Checks/phase4Checks`), phase-1, phase-2, phase-5 checks, the extension checks | PASS, 133 phase-4 lines (`phase4-checks-jvm.txt`) |
| Native image (GraalVM 25.3, `--exact-reachability-metadata`) | `phase4Native`, `phase1Checks`, `phase2Checks`, `phase5Native`, `extChecks` | JVM and native lines identical: 133 (phase 4), 53 (phase 1), phase 2 and 5 as before (`phase4-native.txt`, `verify-static-3.9.0.txt`) |
| Node.js (Scala.js core, fastLinkJS and fullLinkJS) | `ap0JsCore/jsConformance` with the phase-4 suite | PASS: the 133 phase-4 lines and the 1,585 registry-dump lines identical; 13 pinned differences of 13.7, all of them occurred (`js-conformance.txt`) |
| Scala Native | `linkCheck` | links, as before (no promise, 13.7) |

Three of the pinned differences are new: extension-check lines that phase 6 adds print the class of a boxed number
(`(Integer)` on the JVM, `(Byte)` on Scala.js) for an opaque parameter's refusal, the higher-kinded `sizeOf` and the
top-level wrapper's `answer`. They are pinned as the existing lines of that kind are (`project/JsCore.scala`). Two
phase-4 lines were made platform-neutral instead: the value-class result is compared by its value, not its text, and
the P8 fixture writes `@Weight(kilos = 2.5)`, whose text is the same on both (`2.0` prints as `2` on Scala.js).

## 9. SPI, format and ABI

All additive under ABI 4, format 2; `abiVersion` unchanged:

| Record | Where | Meaning | A reader without it |
|---|---|---|---|
| `x N nat*` | after a constructor's or method's block | the flattened positions of parameters whose value class rejects `null` | accepts `null`, which the unboxing turns into the zero value |
| `x N` | after a property's records | the property's value class rejects `null` | the same for `set` |
| `x K (nat sym)+` | after the last member | occurrences, by position in the instance order, that call a non-primary constructor, with its `SymbolId` | merges the primary constructor's defaults, as before |
| `x w` | after a secondary constructor of an annotation class | its parameters' defaults (existing record, now also for secondary constructors) | sees no defaults there |

SPI: `ParameterSpec.rejectsNull`, `PropertySpec.rejectsNull` and `AnnotationSpec.constructor`, each with a default,
so models built by hand are unchanged. The codec suite `Phase6CodecSuite` checks the round trip, a reader without the
records, the order of `x K` against the instance numbers, and malformed records **[V]** (`api-tests.txt`).
Coordinated with 6a-P through the shared notes: 6a-T takes `N` and `K`; the module index is unchanged.

## 10. Verification

Locally, on Windows, each check in its own `sbt` process or through `scripts/verify-static.ps1 -FreshCache` (a fresh
server with a private, empty action cache) **[V]**:

| Check | Scala 3.9.0 | Scala 3.10.1 | Evidence |
|---|---|---|---|
| `verify-static.ps1 -FreshCache` with the extras `phase4Native` and `phase2Checks` (unit tests, golden test, forbidden-API scans, conformance on the JVM and in native images, phase-1, phase-2, phase-4 and phase-5 checks, link check, oracle, Scala.js and Scala Native platforms of phase 5) | every step ok at `e1436c0`: at `fb50694` all but two; both fixed in `e1436c0` and rerun green (phase-1 check 42 expected no top-level wrapper; a phase-4 line printed an identity hash) | every step ok at `e1436c0`; golden test byte-identical to the 3.9.0 oracles | `verify-static-3.9.0.txt`, `verify-static-3.10.1.txt` |
| Forbidden-API scans | PASS, no new finding | PASS (0 violations, 14 exempt findings, as before) | the same |
| Unit tests (`Phase6CodecSuite`, `RendererSuite` new) | all pass | all pass | `api-tests.txt` |
| Corpus run (`ap0Corpus/corpusRun`), all three second passes compile | PASS at `fb50694` | — (CI runs it with 3.9.0) | `corpus.txt`, `corpus-reasons.txt` |
| Phase-4 checks, JVM and native image | 133 lines, identical | 133 lines, identical | `phase4-checks-jvm.txt`, `phase4-native.txt` |
| Scala.js core conformance (`ap0JsCore/jsConformance`) | PASS at `e1436c0` | — | `js-conformance.txt` |
| R113 probes (scala-cli) | five scala-library literals compile with the lambda to `Nothing`; `?` exceeds the recursion limit | — | `r113-probe.txt` |

**Found by the checks and fixed.** The corpus run found the `erased` members (section 2). The first CI run found that
the fixture's `opaque type Grams` in `TopLevelTypes.scala` clashes with the value class `p4.Grams` in a clean
compile; the local incremental builds had compiled the two files in different runs and never saw it. Renamed to
`Ounces` (`e1436c0`); the later local runs compiled the phase-4 fixture from clean. The Scala.js conformance found the
number texts of section 8.

## 11. The budgets of 14.4

Method of phase 4 (`docs/phase4/report.md`, section 10) **[D]**: two detached snapshot worktrees, before = `master` at
`5345ed4`, after = `e1436c0` (code of this branch, skeletons on by default); `scripts/measure-phase1.ps1 -Parts
clean,edit,static,native` on the synthetic module (five runs per number, a fresh sbt server with a private, empty action
cache), then `ap0Realistic/measureNative` alternating before and after three times, then the synthetic native part
once more on each side; process affinity `0xFFFF`, which sbt, its forks and the image builder inherit **[V]**
(`measurement/`). The script's header says 28 logical CPUs because it ran inside the driver, whose processor count was
read before the affinity was set; the processes it started ran on the 16 of the mask. Other sessions built on the
machine throughout (CPU load 39 to 70 % at the start and end of the parts): sizes do not depend on it, times do.

| Measure (14.4) | Budget | Before (`5345ed4`) | After (`e1436c0`) | Verdict |
|---|---|---|---|---|
| Generated source per class | at most 60 lines | 49.7 lines | 49.7 lines | met |
| Generated class file per class, module class included | at most 4.5 KB | 4,398 bytes | 4,410 bytes (module class files 147,971 → 159,934 bytes: the type document with skeletons) | met |
| Native metadata alone per described member, synthetic module (12,140 members), two builds | at most 450 bytes | 404.2, 397.5 | 402.2, 407.6 | met |
| Native metadata alone per described member, realistic module (17,659 members), three builds | at most 450 bytes | 424.7, 405.2, 425.6; median 424.7 | 427.5, 422.8, 401.3; median 422.8 | met in every build |
| Executable with metadata, realistic module, median of three | — | 44,138,496 bytes | 44,179,456 bytes (+40,960, 0.09 %) | — |
| Clean build: generator's own time plus second pass, relative to plain compilation | at most 2 times | 1.44 (0.63 to 1.73) | 1.73 (1.36 to 2.13) | met at the median; one run of five above, under load |
| Edit of one class: generator plus second pass | at most 4 s | 2.77 s (2.51 to 4.06) | 2.92 s (2.66 to 10.97) | met at the median; outliers under load |
| Native registry bootstrap at 1,112 classes, two builds | no regression | 1.78, 1.72 ms | 1.77, 1.74 ms | met |
| JVM registry bootstrap added by the index | at most 30 ms | 13.9, 30.9 ms | 31.6 ms, not determinable (−289 ms) | **not determined** (open issue 7) |

**Sizes.** The native metadata per member is the same on both sides within the spread of builds of the same code
(phase 4 saw 372.5 to 417.3 on the realistic module at one commit); the type documents that skeletons add are data in
the module class, 12 KB on the synthetic module, and no runtime code path or collection type was added that the
size would show. The generator's own time is 3.46 against 3.42 s for the clean build and 1.66 against 1.77 s for the
edit; the second pass 25.9 against 24.0 s.

**Times under load.** The plain compilation of the same application sources took 17.1 to 39.6 s on the before side
and 15.5 to 17.7 s on the after side, which moves the clean-build ratio more than anything this work changed. The
JVM bootstrap budget is the difference of two medians, with and without metadata; the runs without metadata, the same
code on both sides, gave 108.5, 91.9, 91.9 and 436.2 ms, so the difference measures the load, not the index. The
medians with metadata, 122.3 and 122.8 ms before and 123.5 ms after (146.5 ms in the disturbed run), are equal within
the noise. Phase 4 measured 14.3 ms on an idle machine at `ff2e371` **[D]**. This work adds no code to the bootstrap
path: the type documents that skeletons enlarge are decoded on the first `typeInfo` query, not at bootstrap
(`Registry.moduleTypeInfo`) **[V]**; the module class loads 12 KB more string constants. To be measured again on an
idle machine (6b).

## 12. Contradictions in the architecture document, with proposed corrections

`docs/ARCHITECTURE.md` was not changed. Each correction with the old and the new sentence; the owner's architecture
revision applies them.

| Section | Old sentence | New sentence |
|---|---|---|
| 6.3, bullets after the model | "Higher-kinded types are phase 4 (6.10)." | "Members whose signatures use higher-kinded types are invocable through generic helpers since phase 6 (10.5); a class whose higher-kinded parameter is bounded by its own parameters is described as well (12.5, R113)." |
| 6.5, after the table | "Whether skeletons should also be produced for classes that occur only in member signatures (for example the collection hierarchy behind a `List[User]` property) is open: it widens what conformance can decide and enlarges metadata **[Q-7]**." | "Skeletons are also produced for classes that occur only in member signatures (for example the collection hierarchy behind a `List[User]` property), by default since phase 6 (decision on P1 of phase 4, Q-7): it widens what conformance can decide and enlarges metadata (section 11 of `docs/phase6/types.md`); the generator option `--signature-skeletons false` leaves them out." |
| 6.10, row "Higher-kinded types" | "Methods with higher-kinded bounds not invocable **[U]** at first" | "Members with higher-kinded type parameters or bounds invocable through generic helpers (10.5, phase 6)" |
| 6.10, row "Opaque types" | "Values pass through" | "Values pass through; a parameter of an opaque type is validated against the erasure of its underlying type and invocable (phase 6, CDI RR-20)" |
| 7.4, row "Generic methods" | "Invoked with type parameters instantiated to their upper bounds. Methods with F-bounded or higher-kinded bounds are not invocable at first." | "Invoked with type parameters instantiated to their upper bounds; where that does not type-check (F-bounds, higher-kinded parameters, a lower and an upper bound, a bound that names another type parameter) through a generic helper (10.5, phase 6)." |
| 7.4, row "Inline methods" | "Described, not invocable." | "Described, not invocable; so are `erased` definitions and methods with an erased parameter, which exist only at compile time (phase 6)." |
| 7.4, row "Top-level definitions" | "The synthetic wrapper object of top-level definitions (`<file>$package`) is not described." | "The synthetic wrapper object of a file's top-level definitions (`<file>$package`) is described as an object when it declares a public term, one descriptor per file; its members are invoked through the wrapper (phase 6)." |
| 8.1, "Known defaults" | "As built, the runtime merges the defaults of the primary constructor, also into an occurrence written through a secondary constructor, whose parameters are different ones: its `values` then show the primary constructor's defaults beside the secondary constructor's arguments **[V]** (E-40, section 17). **[D]** Every occurrence will record which constructor it calls, as an extension record that a reader of format 2 skips, and the runtime then fills `values` with the defaults of that constructor (decision on P8 of phase 2). Not built yet: it comes with the next change of the annotation records." | "An occurrence written through a constructor other than the primary one records it (extension record `x K`, which a reader of format 2 skips), and the runtime fills `values` with the defaults of that constructor: `@Weight(kilos = 2.5)` through `this(kilos: Double)` holds `kilos` only, not the primary constructor's defaults (decision on P8 of phase 2, built in phase 6)." |
| 9.1, "Not described" | "Not described: local and anonymous classes, compiler-synthesised companions, the synthetic wrappers of top-level definitions (`<file>$package`), non-public classes." | "Not described: local and anonymous classes, compiler-synthesised companions, non-public classes; the synthetic wrapper of a file's top-level definitions (`<file>$package`) only when it declares no public term." |
| 9.1, "As built in phase 3" | "`@unreflected` keeps a class out in every scope; on members it has no effect yet." | "`@unreflected` keeps a class out in every scope; on a member (a `val`, `var`, `def`, a constructor, a constructor parameter with `val` or `var`) it leaves the member out, a getter with its setter (phase 6). Each class or member left out is one info, R122." |
| 10.3, row "`null`" | "So far the runtime rejects it for primitive parameters only (E-27); a `null` for a value-class parameter then fails in the generated unboxing with a `NullPointerException` **[A]**." | "The runtime rejects it for primitive parameters (E-27) and, since phase 6, for value-class parameters, property values and type parameters bounded by a value class, with `ArgumentTypeException` (\"… of value class X does not accept null\"); without that check the generated unboxing turns `null` into the zero value, it throws no `NullPointerException` **[V]**." |
| 10.3, row "Members that cannot be dispatched" | "inline method, constructor of an abstract class, signature outside the renderable subset, a bound that refers to type parameters, a type naming a class that generated code cannot access, …" | "inline or erased method, constructor of an abstract class, signature outside the renderable subset (refinements, type members of a self type, path-dependent and context function types), a type naming a class that generated code cannot access, …" |
| 10.5, first paragraph | "Members whose bounds are F-bounded or higher-kinded are marked `NotInvocable` at first and revisited in phase 4." | "Where that does not type-check (an F-bound, a higher-kinded parameter, a lower and an upper bound, a bound that names another type parameter, any member of a class with a higher-kinded parameter), the member is dispatched through a private generic helper of the metadata class that declares the class's and the member's type parameters with their bounds and calls the member with them; the dispatch case calls the helper without type arguments (phase 6)." |
| 12.5, R112 | "Property described but not readable: its class has a higher-kinded type parameter, or its type is a context function type, …" | "Property described but not readable: its type is a context function type, …" |
| 12.5, R113 | "Class not described: its class literal cannot be written (a higher-kinded type parameter whose bound refers to the class's type parameters)" | "Class not described: its class literal cannot be written (a higher-kinded type parameter whose bound refers to the class's type parameters and whose own parameters are higher-kinded or that has a lower bound; with neither, a lambda to `Nothing` serves since phase 6)" |
| 16.6 | "Local classes, anonymous classes, inner classes of class instances; the wrapper objects of top-level definitions." | "Local classes, anonymous classes, inner classes of class instances." |
| 16.6 | "Invocation of inline methods; initially also of methods with F-bounded or higher-kinded type parameters and of members with opaque types in their signature." | "Invocation of inline and erased methods." |
| 16.6 | "Classes whose class literal cannot be written (R113) and experimental classes (R114); invocation of experimental members." | "Classes whose class literal cannot be written even with a lambda to `Nothing` (R113) and experimental classes (R114); invocation of experimental members; refinement types in signatures (R101)." |
| 19, phase 1 | "Open: `null` for value-class parameters is not rejected by the runtime yet (10.3)." | "`null` for value-class parameters rejected since phase 6 (10.3)." |
| 19, phase 2 | "limits: F-bounded generic methods not invocable, as for Scala;" | "F-bounded generic methods invocable since phase 6, as for Scala;" |

Two earlier reports are contradicted as well; they are read-only and stay as they are:

* `docs/phase4/report.md` says the binary name of a top-level wrapper "is not writable in source". It is, with Scala
  3.9.0 and 3.10.1, as `_root_.p4.TopLevel$package` and `classOf[_root_.p4.TopLevel$package.type]` **[V]** (section 2).
* `docs/phase4/report.md` (RR-8, Q-7) says `ArrayBuffer[String]` conforms to `Seq[String]` and "the compiler says yes".
  `Seq` is `scala.collection.immutable.Seq`; the compiler says no, and the algebra with skeletons answers `No` **[V]**
  (section 3). The statement holds for `collection.Seq[String]`.

## 13. Decisions

Every decision was taken as recommended (owner's instruction of 2026-12-03); none needs the owner, none changes the ABI.

| # | Question | Decision | Rejected alternative | Section |
|---|---|---|---|---|
| T1 | How to dispatch a member whose direct case does not type-check | A private generic helper per member that declares the type parameters with their bounds; the dispatch case calls it without type arguments | A cast to a wildcard type (does not meet an F-bound); leaving such members not invocable | 2 |
| T2 | Names in helpers | Backticked `` `invoke$n` ``; type parameters `C0`, `M0`, `L0_0` without `$` (E230) | `$` in type parameter names, warned by Scala 3.9 | 2 |
| T3 | Run-time class of an opaque parameter | The erasure of the underlying type; the dispatch case casts to the opaque type | `Object`, which lets any value reach a `ClassCastException` in generated code | 2 |
| T4 | Top-level definitions | One descriptor per file, the wrapper object `p.<file>$package`, members invoked through it | Calls through the package path (overloads across files); one descriptor per package (no class literal names it) | 2 |
| T5 | R113 | A lambda of the parameter's arity to `Nothing` in the class literal and target types; R113 stays where that is not enough | `Class.forName` (dynamic loading, ADR-026); leaving such classes undescribed | 2 |
| T6 | `erased` definitions, found by the corpus once wrappers were described (`scala.compiletime.erasedValue`) | Described, not invocable or readable, reason "erased definition or erased parameter" | Treating them as experimental (R114 would hide the whole wrapper); leaving wrappers with erased members out | 2 |
| T7 | P1, Q-7 | Signature skeletons on by default; `--signature-skeletons false` and `AP0_SIGNATURE_SKELETONS=false` switch them off; no plugin setting | A plugin setting (an API addition before the freeze for what a generator option does) | 3 |
| T8 | The Q-7 check | Asks the compiler (`typeChecks`) instead of a hard-coded answer | Keeping the phase-4 expectation, which was wrong for `immutable.Seq` | 3 |
| T9 | `null` for a value-class parameter | `ArgumentTypeException`, decided by the token, as for primitives | A new exception type; keeping the silent zero value | 4 |
| T10 | `@unreflected` on members | Left out, one R122 info each; on the primary constructor it is left out too | A warning; ignoring it on the primary constructor | 5 |
| T11 | P8 | One `x K` record per class, occurrences by instance position | Records at each annotation's place; merging only when every explicit name is a primary parameter | 6 |
| T12 | RR-23 | Nothing is copied from a Java-defined element | Suppressing R102 for occurrences without a source position | 7 |
| T13 | RR-13 | Not built; CDI keeps raw classes in `@Typed` | Adding `typeArguments` to `AnnotationData` before the freeze, for no consumer | 7 |
| T14 | Merge of `fc08cd7`, collection usage | Called-constructor positions read as `collection.Seq` (pinned calls) | `collectionUsageUpdate` with `ArrayBuffer.apply$mcII$sp` | 16 |

## 14. Continuous integration, deviations and open issues

**CI.** Run 47163513920 on `fb50694` failed in three jobs on the clash of section 10 (`opaque type Grams`) and in
"Scala Next 3.10.1" on an HTTP 429 of Maven Central while sbt was downloaded. Run 47170066229 on `e1436c0`: every
job green, "Scala Next 3.10.1" after one rerun of that job (HTTP 429 again, this time for `scala3-library_3`) **[V]**.
It runs the corpus, the scripted tests and the sample, the incremental and ABI scenarios, the Scala.js conformance and
the link check on Linux and Windows. The commit of this report changes only `docs/`.

**Deviations from the assignment.**

* The phase-4 report's statement that the binary name of a top-level wrapper is not writable in source, and its Q-7
  expectation, were wrong (section 12); the checks follow the compiler now.
* Two checks of earlier phases changed their expectation because this work changed the behaviour they pinned: check
  17 of phase 2 (`Bean.max` is invocable) and check 42 of phase 1 (the top-level wrapper is described).
* Three Scala.js pins were added (section 8), in the style of the existing ones.

**Open issues.**

1. **Milestone 5 of phase 4** (generic members of ancestors without descriptor, flattened overloads): not built, after
   1.0 by decision P7. It is the largest remaining group in the corpus: 227 generic members and 34 flattened overloads (section 2).
2. **Refinements** stay unsupported (16.6); so do type members of a self type, path-dependent types and context
   function types inside a parameter type, which scala3-compiler uses (section 2). Not needed by the CDI requirements.
3. **R113 remains possible** for a higher-kinded parameter bounded by the class's own parameters whose own parameters
   are higher-kinded or that has a lower bound; no class of the corpus has one. `Renderer.literalArgument` keeps R113
   there, and `RendererSuite` pins it.
4. **`erasedValue` by name.** The compiler treats `scala.compiletime.erasedValue` as erased without the flag;
   `Extractor.isErased` names it. Should a later Scala release add another such definition, the corpus run finds it
   as it found this one.
5. **Merge with 6a-X.** Both change `project/JsCore.scala` (6a-X the signature of `compare`, this work three pins).
   6a-X's `collectionUsageCheck` counts collection uses in the api and the runtime; this work adds a `find` in
   `Registry.annotationDefaults` and the decoding of `x N` and `x K` in `SpecCodec`, so the list may need `collectionUsageUpdate` after
   the merge.
6. **Corrections of section 12** for the architecture revision; the two statements of the phase-4 report stay as they
   are (read-only).
7. **JVM registry bootstrap added by the index (14.4, at most 30 ms)** not determined: the machine was shared with
   other sessions' builds, and the runs without metadata scattered more than the budget (section 11). Every size
   budget is met. To be measured on an idle machine, best by 6b with its own measurements.

## 15. Commits

On `claude/phase6a-types-2b42b0`, from `master` at `5345ed4`:

| Commit | Content | Section |
|---|---|---|
| `e39d499` | Generic helpers, opaque parameters (RR-20), top-level wrappers | 2 |
| `36bfa6f` | `null` rejected for value-class parameters and properties, `x N` | 4 |
| `0201826` | `@unreflected` on members (R122), no annotation copies from Java elements (RR-23) | 5, 7 |
| `ab5a184` | P8: the constructor an annotation occurrence calls, `x K` | 6 |
| `fb8b8ce` | P1: signature skeletons by default; Q-7 checks; golden files | 3 |
| `fb50694` | R113 lifted with a lambda to `Nothing`; `erased` members; `@unreflected` primary constructor; `RendererSuite` | 2, 5 |
| `e1436c0` | Fixes from verify-static, CI and the Scala.js conformance (section 14); report draft | 8, 14 |
| `2fd457a` | The report and its evidence | — |
| `ce38351` | Merge of `master` `fc08cd7` (architecture revision 11, phase 6a-X) | 16 |
| `077656d` | Called-constructor positions read as a `collection.Seq` (collectionUsageCheck) | 16 |
| this section's commit | Section 16 and its evidence | 16 |

## 16. Merge of master fc08cd7

`master` moved to `fc08cd7` (architecture draft 0.9 revision 11 and phase 6a-X: Scala Native check suites, the
collection-usage check, Scala Next parameters, the `@preview` skip, CI jobs). It was merged into this branch as
`ce38351` without text conflicts; `Phase1Checks.scala`, `build.sbt`, `project/JsCore.scala` and `Extractor.scala` merged
automatically (6a-X's `compare(…, pins, platform)` and this branch's three `ext` pins are independent; 6a-X's
`@preview` restriction and this branch's `isErased` are separate predicates of the extractor).

**Collection usage (R7, 14.4).** `collectionUsageCheck` of 6a-X failed after the merge on one use that this branch adds:
`scala-ee-reflection-api call scala/collection/mutable/ArrayBuffer.apply$mcII$sp (in spi/SpecCodec$)`, the indexed read
of the called-constructor positions of `x K` (section 6), an `ArrayBuffer[Int]`, which the compiler calls through the
specialized `apply`. Decision T14: no new pin; the positions are read as a `collection.Seq[Int]`, as `marked` already reads
the positions of `x d` and `x N`, so the calls are `collection.Seq.apply` and `.length`, both pinned (`077656d`). Rejected:
`collectionUsageUpdate` with the new entry, because 14.4 asks to write such code with the types already listed before
pinning a new method, and the change is three lines in a decoder that runs once per described class. The `find` of
`Descriptors` (section 6) was already pinned by 6a-X (`scala-ee-reflection-runtime call …ArrayBuffer.find`), so the
pinned list is unchanged: 309 entries, result PASS **[V]** ([`collection-usage.txt`](evidence/types/merge-fc08cd7/collection-usage.txt)).

**Golden files.** Not regenerated: the golden test is green on the merge, so no generated code changes through the
combination; the `@preview` skip of 6a-X only acts with Scala 3.10, whose generated code no golden file pins.

**Checks on `077656d`** (Scala 3.9.0, JVM, native image, Node.js, Scala Native) **[V]**:

| Check | Result | Evidence |
|---|---|---|
| `verify-static.ps1 -FreshCache` (27 steps, among them unit tests, golden, scans, `collectionUsageCheck`, phases 1, 2, 4, 5, native images, `phase5Platforms`, `ap0ScalaNative/scalaNativeConformance`) | every step ok, failed steps: none | [`verify-static-3.9.0.txt`](evidence/types/merge-fc08cd7/verify-static-3.9.0.txt) |
| Scala Native suite of 6a-X (10 suites, phase 4 with this branch's fixtures) | PASS; 4 pins listed, 4 occurred, none added | [`scala-native-core.txt`](evidence/types/merge-fc08cd7/scala-native-core.txt) |
| `ap0Corpus/corpusRun` | PASS; warnings 167 / 466 / 255 and type documents 562 / 1,115 / 297 declarations as before the merge | [`corpus.txt`](evidence/types/merge-fc08cd7/corpus.txt) |
| `ap0JsCore/jsConformance` | PASS; phase 4: 133 lines identical, fast and full | [`js-conformance.txt`](evidence/types/merge-fc08cd7/js-conformance.txt) |

Scala 3.10.1 after the merge is checked by the CI run on the head of this branch (its 3.10.1 job, and the Scala Next
parameter of 6a-X); the run number is in the hand-over note to the main session.
