# Phase 4: type-system depth

| | |
|---|---|
| Date | 2026-12-03 |
| Scope | Phase 4 of `docs/ARCHITECTURE.md` (6.3, 6.5, 6.8, 7.4, 9.4, 16.6, 18, 19 "Phase 4"), in seven milestones: the conformance algebra (1), the compiler as oracle (2), `TypeToken` for every type form (3), matching with bindings, `typeInfo` and `subtypesOf` by conformance (4), skeleton types for large library ancestors (5), the renderer's "at first" limits (6), proposals on Q-7 and Q-8 (7); the budgets of 14.4 |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3 (JDK 25), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the static set), Scala.js with Node.js as in the Scala.js core |
| Branch | `claude/phase4-e7aa20`, cut from `claude/generated-proxies-4e08e0` at `cbea661` (generated proxies with `master` at `04d60c4` merged in, ABI 4); commits in section 12 |
| Status | Milestones 1 to 4 built and committed (`dde1bf5`, `5333e1a`, `62304f0`), `master` merged (`bf900cc`), one fix from the final checks (`519e71d`) and one from the measurement of the budgets (`ff2e371`). **Milestones 5 to 7 not built:** milestone 5 turned out much larger than expected and needs owner decisions first (6); what 5 and 6 would take is reported, Q-7 proposed with evidence (P1), Q-8 preliminary (P2). Every check of this repository green on Windows with Scala 3.9.0, and the static set with 3.10.1 (9). Phase-4 criteria of section 19: four of six met (1). Budgets of 14.4 met before and after phase 4 (10). The first measurement had found the synthetic module's native metadata alone at 450.4 bytes per member, over the budget: phase 4's runtime code made new collection types reachable, which 14.4 rules out; `ff2e371` removes them, and the figure is 404.9 (377.5 before). CI not run and Linux not run: nothing pushed. |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/`](evidence/) as `.txt` files.
`docs/ARCHITECTURE.md`, every earlier report and its evidence under `docs/`, `spikes/**` and the other repositories were
not changed. Nothing was pushed and nothing merged into `master`. `publishLocal` wrote only into a scratch Ivy home of
this work, never into the machine's local Ivy repository. No proxy code of the base branch was changed: the golden
files of the phase-5 fixtures differ only by their type documents (18 added lines), and the phase-5 checks pass.

## 1. Result: the phase-4 criteria of section 19 and the requirements of every phase

| Criterion (section 19, phase 4) | Result | Where; evidence |
|---|---|---|
| Conformance tested against the compiler as oracle: at least 10,000 type pairs from the fixtures, no `Yes` or `No` disagreeing with the compiler's subtype check; `Unknown` permitted and its rate reported | **Met** **[V]**: 52,900 ordered pairs over 230 types, 0 disagreements; `Unknown` 3.6 % with the type information of every corpus class, 35.6 % with only described classes; JVM and Node.js identical | 3; `m3-oracle-jvm.txt`, `m3-oracle-summary.txt` |
| For every type form of 6.3, the `Type` of `TypeToken[T]` equals the generator's for the same source type | **Met** **[V]**: 16 forms, `Lambda` and `Annotated` included; on the JVM, in a native image and on Node.js | 4, 9; `m4-phase4-checks-jvm.txt`, `final-phase4-native.txt`, `final-js.txt` |
| Substitution, `baseType` and member types as seen from an applied receiver, for at least three levels of generic inheritance | **Met** **[V]**: 1,394 base types and 92 member types equal to the compiler's, 4 of them across three levels (`Leaf3` → `Base2` → `Base1` → `Base0`) | 3; `m3-oracle-jvm.txt` |
| `typeInfo` answers for every skeleton, opaque type and alias of 6.5; `subtypesOf[Repository[User]]` filters by conformance, with `Unknown` reported, not guessed (9.4) | **Met** **[V]**: every declaration of the fixture's type document and every described class; `subtypesOf[Repository[User]]` = `UserRepository, ViaHidden`, `subtypeCandidates` reports `RefinedRepository` as `Unknown` | 5; `m4-phase4-checks-jvm.txt` |
| Large library ancestors described once as skeleton types, their members resolved like those of described bases; the corpus run measured before and after (7.4) | **Not met**: not built (milestone 5 stopped; three meanings of "skeleton type", section 6). "Before" measured: scalatest-core's member text is 79 % copies | 6; `m5-flattening-before.txt` |
| Q-7 and Q-8 decided and recorded | **Not met**: the owner's decisions; Q-7 proposed with evidence (P1), Q-8 preliminary (P2) | 8, 11 |

| Requirement of every phase | Result | Evidence |
|---|---|---|
| Conformance suite green on the JVM and in a native image | **Met** **[V]**: the static set's conformance step (fixture and synthetic module, JVM against native image, dumps identical) and every check of the phase on the JVM and in a native image, the phase-4 checks included (identical output); Scala.js conformance too | 9; `final-verify-static.txt`, `final-phase4-native.txt`, `final-js.txt` |
| On Linux and Windows | **Windows only** **[V]**; CI not run, nothing pushed | — |
| For Scala 3.9 LTS and the current Next release | **Met** **[V]** for the static set (25 of 25 steps with Scala 3.9.0 and with 3.10.1); scenarios, corpus run, Scala.js and scripted tests with 3.9.0 only, as in earlier phases | 9; `final-verify-static.txt`, `final-verify-static-3.10.1.txt` |
| No new forbidden-API finding | **Met** **[V]** after `519e71d`: 0 violations, and the exempt (compile-time) findings at the base branch's 14; at `bf900cc` they were 28 (section 9.1) | 9.1; `final-recheck.txt` |
| Every unsupported construct of the phase covered by a negative test | **Met** **[V]** for what phase 4 introduces, the `Unknown` and `Undecided` answers: refinements, signature-only classes (Q-7), type constructors and lambdas compared by equality, intersections against unions, generic tuples, bounds that cannot be checked — each with a check (oracle causes, phase-4 checks) | 3, 5 |
| The budgets of 14.4 | **Met** **[V]** after `ff2e371`: native metadata alone 404.9 bytes per member on the synthetic module (377.5 before), 416.1 in the median on the realistic module (394.1 before), every build under 450; the other budgets as before phase 4. The first measurement, at `519e71d`, found 450.4 on the synthetic module: new collection types on the runtime path, fixed (section 10) | 10; `measure-budgets.txt`, `native-fix-analysis.txt` |

## 2. Milestone 1: the conformance algebra (6.8)

Commit `dde1bf5` (with milestone 2).

**What changed.** `scala-ee-reflection-api` gains `Conformance.scala`, shared code for the JVM, native images and
Scala.js (no JVM-only API, no platform seam needed):

* `Conformance` — `Yes`, `No`, `Unknown(reason)`, with three-valued `&&` and `||`. A reason starts with a fixed cause
  and a colon (`"type constructor: scala/collection/immutable/List#: equality only"`), so that causes can be counted
  (ADR-009: `Yes` and `No` are never wrong; completeness is not a goal).
* `TypeInfo` — what the algebra needs to know about a declaration: `ClassInfo` (kind, level `Skeleton` or `Full`, type
  parameters with variance and bounds, parents, every base type in linearisation order as the compiler computed it,
  modifiers), `OpaqueInfo` (upper bound, underlying), `AliasInfo`, `ValueInfo` (a stable value's widened type).
* `TypeLookup` — `typeInfo(symbol)` and `typeParameter(owner, index)`; `TypeLookup.of(infos)` for tests.
* `TypeAlgebra` — `conforms`, `equivalent`, `baseType`, `asSeenFrom`, `substitute` and `matchType` (milestone 4).
  `Type` gains `=:=`, `conformsTo`, `<:<`, `substitute(bindings)` and `baseType`.
* The rules follow the compiler's `TypeComparer` where the canonical model carries what it needs, in a fixed order
  (documented on `TypeAlgebra`): reflexivity (annotations ignored); `Nothing` and `Any`; unions and intersections on
  either side, with `No` only where the compiler's check is exactly the disjunction and `Unknown` where it would also
  intersect base types; type parameters through their bounds; singleton and constant types through their widened
  types; opaque types nominally, through their upper bound; `Null` against reference classes; class and applied types
  by the left side's base type and the declared variance of the right side's parameters, with wildcards approximated as
  the compiler does; `*:` against `TupleN` `Unknown`; lambdas, path-dependent types and unapplied constructors by
  equality only; `Unsupported` (refinements, match types) `Unknown`. Not part of it: given resolution, match-type
  reduction, inference, sealed-hierarchy decomposition. The built-in classes (`Any`, `Matchable`, `AnyVal`, `Object`,
  `Null`, the primitive value classes) have type information of their own, so a lookup need not carry them.
* The shared type conversion (`internal/quoted/TypeConversion`) produces the type information, and follows the
  compiler's `LazyRef` — the cycle of an F-bound — by dealiasing. A Java bound `<T extends Comparable<T>>` therefore
  converts to `Comparable[T]` instead of `Unsupported`: the golden oracle of `p2j/Bean` changes accordingly, and the
  pinned text of phase-2 check 17 (`JavaClassChecks`) changes from the `LazyRef` rendering to
  ``NotInvocable(type parameter bound Comparable[max()#0] is outside the renderable subset)`` (milestone 4 found the
  second effect, through the Scala.js conformance suite; the method stays not invocable) **[V]** (`m4-jvm.txt`,
  `m4-js.txt`).

**SPI, format, ABI.** None in milestone 1.

**Deviations from the architecture document.**

* *D1.* 6.8 describes conformance over "described" classes; the algebra needs the skeletons of 6.5 to answer for any
  class that is not described, and answers `Unknown` with the cause `no type information` without them. That is what
  6.5 says skeletons are for; 6.8 could say so. Proposed: one sentence in 6.8.
* *D2.* 6.6 rule 1 ("aliases are dealiased") holds, but an F-bound's `LazyRef` was rendered as `Unsupported` before;
  6.10 lists F-bounded parameters as phase 4. Proposed: 6.10's row says the conversion now produces F-bounds, and that
  members with them stay not invocable until the renderer handles them (milestone 6, not built).

## 3. Milestone 2: the compiler as oracle

Commit `dde1bf5`.

**What changed.** `ap0/oracle` builds a corpus of 230 types over a fixture (`oracle/Fixtures.scala`: three levels of
generic inheritance `Base0` → `Base1` → `Base2` → `Leaf3`, variance, bounds, an F-bound, a higher-kinded parameter,
opaque types, unions, intersections, singletons, constants, tuples, functions, lambdas, refinements) and library types.
A macro (`oracle/macro`) asks the compiler, at compile time, for every ordered pair (`<:<`), for base types and for
member types as seen from applied receivers, and encodes the answers; `oracle/Main` checks the algebra against them on
the JVM and, linked with `fastLinkJS`, on Node.js. The task `oracleCheck` compares the two outputs line by line; CI runs
it (`.github/workflows/ci.yml`) and `scripts/verify-static.ps1` too.

**Result** **[V]** (`m3-oracle-jvm.txt`, `m3-oracle-summary.txt`; milestone 2's own run `m2-oracle-jvm.txt`):

| | Pairs | Compiler `Yes` | Algebra `Yes` | Algebra `No` | `Unknown` | Disagreements |
|---|---|---|---|---|---|---|
| Full lookup (type information of every corpus class) | 52,900 | 2,042 | 2,019 | 48,977 | 1,904 (3.6 %) | 0 |
| Described lookup (only classes a module describes) | 52,900 | 2,042 | 1,485 | 32,589 | 18,826 (35.6 %) | 0 |

* No `Yes` or `No` disagrees with the compiler; the compiler's 50,858 `No` include all 48,977 of the algebra's.
* Causes of `Unknown` with the full lookup: type constructors (799, equality only), refinements (458), type lambdas
  (440, equality only), intersections against classes (88) and against unions (59), type parameters through bounds
  (42), opaque types through bounds (12), generic tuples `*:` against `TupleN` (3), a wildcard of an F-bounded
  parameter (3). Of the 1,904, the compiler says `Yes` to 23.
* With the described lookup most `Unknown`s are `no type information` for library classes (`java/lang/String#`), which
  is Q-7 (section 8).
* `baseType`: 1,394 checks, all equal to the compiler's; member types as seen from applied receivers: 92, all equal,
  4 of them over three levels of inheritance (criterion 3 of section 19).
* The JVM's and Node.js's lines are identical.

**Deviation.** *D3.* Member types as seen from a wildcard receiver (`Container[?]`) are excluded from the comparison:
the compiler answers with a selection `Container[?]#A` that the conversion renders as a type parameter, so equality is
not meaningful there. It is a limit of the comparison, not of the algebra **[V]** (`OracleMacro.scala`).

## 4. Milestone 3: `TypeToken` for every type form of 6.3

Commit `5333e1a`.

**What changed.**

* The shared conversion now produces `Type.Lambda` with the new `Type.Bound(level, index)` for its parameters (de Bruijn
  indices, the innermost lambda at level 0), `Type.Annotated` with the structural annotation data of 8.6, and
  `Type.Member` for abstract type members on stable paths (`outer.type#T`) and class projections (`Outer#T`).
* Lambdas compare up to parameter names (alpha equivalence, equal hash codes) and reduce when applied (`Type.mapParams`,
  6.6 rule 4); an eta-expanded constructor (`[A] =>> List[A]`) is reduced to the constructor.
* The spec codec gains the record `D` for a bound parameter. A specification whose type table holds one is written as
  **format 3**; every other stays format 2, and readers accept both. Phase 1's fixtures and the synthetic module stay
  byte-identical (the golden test passes unchanged but for `ext/Ranking`).
* `TypeToken` lifts every form.
* New fixture and checks under `ap0/phase4` (`fixture`, `fixture-metadata`, `checks`): for each of the 16 forms the
  generator's `Type` equals `TypeToken[T]`'s **[V]** (`m3-phase4-checks-jvm.txt`, 33 checks).

**Golden update.** `ext/Ranking`'s higher-kinded bound is now a `Lambda` instead of `Unsupported` (808 → 605 encoded
bytes) **[V]**.

**Findings.**

* *F1.* The compiler's implicit search drops a top-level annotation before a macro runs: `typeOf[String @note]` sees
  `String`. Nested annotations survive (`List[String @mark]`). The check records both **[V]**.
* *F2.* A written lambda carries the variance the compiler infers: `[X] =>> Iterable[?]` has a covariant `X` **[V]**.
* *F3.* Refinements stay `Unsupported` (6.3 has no refinement form) **[V]**.

**Deviations.** *D4.* 6.3 lists `Lambda` without saying how its parameters are referenced; the conversion needed a
`Bound` case that 6.3 does not list. Proposed: add `Bound(level, index)` to 6.3. *D5.* Format 3 is conditional (only a
specification with `D` records is format 3); 10.9 assumes one format per release. Proposed: 10.9 states the rule.
*D6.* The annotation data of a type is converted in the shared conversion by the rules the generator applies to
declarations in its own code: two implementations of 8.6's subset, which agree on the fixtures **[V]** but are not one
code path. Proposed: move the generator's to the shared conversion in a later phase.

## 5. Milestone 4: matching with bindings, `typeInfo`, `subtypesOf` by conformance

Commit `62304f0`.

**What changed.**

* **Type information in the module (6.5).** The generator records, per module, a type-information document
  `anjunar-types 1`: one type table (format-3 type records) and per declaration a record — `c` for a class (kind, type
  parameters `g`, parents `p`, base types `b`, modifiers `m`), `o` for an opaque type, `a` for an alias, `v` for a
  stable value — in ascending `SymbolId` order. It holds:
  * the skeleton (6.5 level "Skeleton") of every base class of a described class that has no descriptor, transitively,
    built-in classes of the algebra excepted;
  * the opaque types the described classes and objects declare and those their signatures use;
  * the public transparent aliases they declare;
  * the stable values (enum cases without parameters, vals) whose singleton types their signatures use;
  * with the generator option `--signature-skeletons true` (default `false`), also the skeleton of every class the
    signatures use (Q-7; section 8).
  Described classes are not repeated: their `Full` information comes from their descriptors.
* **SPI.** `MetadataModule` gains `def types: Array[String] = null`, the document in chunks (an additive member with a
  default, as ADR-028 allows); the generated `Module` overrides it when the document is not empty. ABI 4 is unchanged:
  a module generated before phase 4 has no type information, and the registry answers `Unknown` where it would be
  needed **[V]** (`SpecCodecSuite`, the golden modules).
* **Registry (9.4).** `ClassRegistry` extends `TypeLookup`:
  * `typeInfo(symbol)`: a described class's `Full` information from its descriptor (cached), otherwise the first module
    in id order whose document has the symbol; documents are decoded on first use.
  * `subtypesOf[T]` with type arguments filters by conformance: a described class is returned when its own type
    (`C[A1, …]` applied to its type parameters) conforms to `T` with `Yes`.
  * `subtypeCandidates(tpe)`: every described class whose answer is `Yes` or `Unknown`, with the answer, so that
    `Unknown` is reported, not guessed.
  * `unify(beanType, requiredType)`: CDI's RR-7, matching with bindings. The type parameters of `beanType` are
    variables; the result is `Matched(bindings)`, `Mismatched(reason)` or `Undecided(reason)`. Bindings are checked
    against the parameters' bounds.
  * The registry resolves the type parameters of methods (`typeParameter(owner, index)` for an owner that is a method
    of a described class).
* **Generator.** `Extractor.typeInformation` after the proxies; `Generator` encodes, round-trips and chunks the
  document and reports `type-infos=` and `type-bytes=` in its summary; `Report` (the model, 10.9) gets a section
  `types`; `Main` the option `--signature-skeletons`. Golden oracles of the fixtures change by exactly that: each
  module's `Module.scala` gains `override def types` and its `model.txt` a `types` section **[V]** (reviewed diff).
* **Conversion.** Opaque types are read with the prefix seen from outside (the module's `TermRef`), not the object's
  `this`, where they are transparent; aliases with parameters come as `TypeBounds` of a lambda and are handled.
* **Fixture and checks.** `ap0/phase4/fixture/.../Types.scala` (`User`, `Admin`, `Repository[T]` with eight
  implementations, among them a generic, a bounded, an opaque-typed and a refined one, an ancestor marked
  `@unreflected`, `Source[+T]`, an object extending the library trait `PartialOrdering[User]`, aliases and an opaque
  type in an object, a signature that uses `ArrayBuffer[String]`). `Phase4Checks` grows by 26 checks to 59 **[V]**
  (`m4-phase4-checks-jvm.txt`):
  * every declaration of the module's type document answers through `typeInfo` (16: 2 aliases, 9 classes, 3 opaque
    types, 2 values); the 31 described classes answer `Full` and agree with their descriptors; every base class of a
    described class is covered;
  * the skeletons of `HiddenRepository` (the `@unreflected` ancestor) and of `scala.math.PartialOrdering`;
  * conformance through a skeleton (`ViaHidden <: Repository[User]` `Yes`), `Unknown` and `No`;
  * `subtypesOf[Repository[User]]` = `UserRepository, ViaHidden`; `subtypeCandidates` adds `RefinedRepository`
    with `Unknown(unsupported type)`; `subtypesOf[Repository[?]]` returns all eight; `subtypesOf[Source[User]]`
    returns `AdminSource` (covariance);
  * `unify`: `GenericRepository[T]` against `Repository[User]` gives `Matched(T -> User)`; `BoundedRepository[T <: User]`
    against `Repository[Admin]` `Matched`, against `Repository[Pet]` `Mismatched` (bound); against
    `Repository[String]` `Undecided`, because `String` has no type information (Q-7); a refinement `Undecided`.
* **Tests.** `SpecCodecSuite`: every kind of declaration round-trips; malformed documents fail with a message.

**Measurements** **[V]** (`m4-corpus.txt`, `m4-corpus-signature-skeletons.txt`): the corpus run's encoded
specifications have the same sizes as milestone 3's (2,025,325, 3,596,351 and 1,530,207 bytes), and its generated code
compiles; the type information is new:

| Library | Type declarations | Type document | Against the encoded specifications |
|---|---|---|---|
| scala-library | 293 | 44,914 bytes | 2.2 % |
| scala3-compiler | 775 | 77,530 bytes | 2.2 % |
| scalatest-core | 54 | 9,824 bytes | 0.6 % |

For the fixtures, see the budgets (section 10): the measuring modules' type documents are what phase 4 adds to the
metadata of a program.

**CDI requirements.** RR-6 (conformance, `subtypesOf[T]` by conformance): met **[V]**. RR-7 (`unify`): met **[V]**.
RR-8 as the CDI document words it (skeletons for classes that occur only in signatures, so that a producer of
`ArrayBuffer[String]` satisfies `Seq[String]`, and `typeInfo`): `typeInfo` met **[V]**; the signature skeletons are
built behind `--signature-skeletons true` and measured, but off by default until the owner decides Q-7 (section 8);
with the default, `ArrayBuffer[String] <: Seq[String]` is `Unknown`, never a wrong `No` **[V]** (check "Q-7").

**Findings.**

* *F4.* A generic subclass is not a subtype of `Repository[User]`: `GenericRepository[T]`'s own type is
  `GenericRepository[T]` with a rigid `T`, so `subtypesOf` answers `No` for it. That is correct for "is every instance
  a `Repository[User]`", and generic beans are found with `unify` (RR-7) **[V]**.
* *F5.* The compiler infers variance for an alias's parameters: `type Pair[A] = (A, A)` has a covariant `A` **[V]**.
* *F6.* The algebra is only as good as the type information: with the default, a class that occurs only in a
  signature (`ArrayBuffer`, `String`) gives `Unknown`, and so do bounds that mention one **[V]**.

**Deviations.**

* *D7.* 6.5's level "Reference" (`SymbolId`, arity, variance of every class mentioned in a signature) is not recorded:
  the algebra needs variance only for classes whose skeleton it has. Proposed: 6.5 drops the level or marks it
  implicit in the `SymbolId`s of the types.
* *D8.* 9.4 names `typeInfo` and `subtypesOf`; `subtypeCandidates` and `unify` are new, and `ClassRegistry` is now a
  `TypeLookup`. Proposed: 9.4 lists them.
* *D9.* 6.8 and 9.4 do not say what `subtypesOf` does for a generic subclass (F4). Proposed: one sentence.
* *D10.* 9.2 lists what a module contributes; the type document is new (`MetadataModule.types`). Proposed: 9.2 and
  10.1 list it, with the note that it is additive under ABI 4.

## 6. Milestone 5: skeleton types for large library ancestors — not built

Milestone 5 turned out much larger than the milestones before it, and it rests on a question the architecture
document answers in two incompatible ways. As the brief says for that case, milestones 1 to 4 were finished cleanly,
and this section reports what milestone 5 would take; milestones 6 and 7 were not started either (sections 7 and 8).

**The "before" measurement** **[V]** (`m5-flattening-before.txt`, from the models of the milestone-4 corpus run; a
member block is a member line of the model with its indented lines):

| Library | Member blocks | Of them flattened | Their text | Receiving classes | Distinct (ancestor, member) | Their text, once | Ancestors |
|---|---|---|---|---|---|---|---|
| scala-library | 9,163 | 119 | 29 KB | 10 | 116 | 28 KB | 9 |
| scala3-compiler | 20,134 | 781 | 294 KB | 160 | 499 | 183 KB | 31 |
| scalatest-core | 5,645 | 4,170 | 3,356 KB | 47 | 272 | 122 KB | 25 |

* In scalatest-core, 74 % of the member blocks and 79 % of the member text are copies: 22 or 23 classes (the property
  tables `TableFor1` to `TableFor22`, which extend `IndexedSeq`) each receive about 180 members of
  `IterableOnceOps`, `SeqOps`, `IterableOps`, `IndexedSeqOps` and `PartialFunction`. Described once, the 3.36 MB of
  copies would be 0.12 MB; if the encoded specifications shrink like the model text, scalatest-core's 1,530,207
  encoded bytes would become about 530,000, a third **[A]** (the ratio of the milestone-3 model, 4.95 MB, which has no
  type section). That agrees with E-34's "tripled".
* In scala3-compiler the copies are 4 % of the member text, and half of them come from the compiler's own classes that
  are not described (inner classes such as `Trees.Instance#TreeCopier`, settings traits), not from library ancestors;
  in scala-library they are negligible. The gain of milestone 5 is concentrated where described classes extend the
  standard collections.

**Three meanings of "skeleton type".** This contradicts the brief, which puts "Skeleton types (Q-31, CDI RR-8)"
together, and the document is not consistent with itself:

1. **6.5** defines the level "Skeleton" as kind, type parameters with bounds and parents — no members — "visible through
   `registry.typeInfo`", while "descriptor queries return only full descriptors". Milestone 4 built exactly this.
2. **Q-31, 7.4 and ADR-012** want large library ancestors "described once as skeleton types and their members resolved
   like those of described bases". Resolving members like described bases needs the members, with types in the
   ancestor's own parameters, and a way to invoke them: more than 6.5's skeleton, close to a descriptor.
3. **The CDI document's RR-8** ("skeleton types for classes that occur only in signatures (Refl. Q-7) and `typeInfo`")
   means the signature skeletons of Q-7: type level only. Milestone 4 built them behind an option (section 8).

**Owner decisions it needs first** (proposed in section 11, P3):

* *Visibility.* Is a member-carrying skeleton returned by `describe`, `classes` and `subtypesOf`? 6.5 says descriptor
  queries return only full descriptors; an inherited member's `declaringClass` would nevertheless be the skeleton.
* *Where its members are invoked.* (a) A dispatcher per skeleton, generated in the module's own package (the generated
  package of 9.2), naming the ancestor as any other code does; public members only. Not in the ancestor's package as
  adoption does (`org/scalatest/Foo$$Reflection`): two modules with subclasses of `scala.collection.SeqOps` would both
  write `scala/collection/SeqOps$$Reflection.class`, a class-file clash on the classpath and in assemblies. (b) Dispatch
  stays in each subclass, only the specifications are shared: smaller specifications, but the dispatch code per
  subclass remains, and so do the limits of flattened members.
* *Which ancestors.* Every ancestor without descriptor outside the module, or only those above a size; own
  `@unreflected` ancestors and inaccessible ones keep being flattened.
* *Behaviour changes it brings.* With (a), the limits of flattened members lift for skeleton members (generic members
  invocable at their bounds, defaults filled, the overload rule moot), and an inherited member's `declaringClass` is
  the skeleton instead of the first described subclass; phase-1 checks 33, 34, 45 and 48 pin today's behaviour.

**What it would take** with option (a), every ancestor outside the module **[A]**:

1. *Extractor.* Compute the skeleton set before describing anything, so that `hasDescriptor` holds for it and the
   flattening, the annotation copies of 8.7 and the proxies take the described-ancestor path; describe each from its
   symbol. The extractor describes classes from their `ClassDef`; whether the TASTy inspector keeps the trees of
   class-path symbols (`Symbol.tree`) was not tried. Otherwise their TASTy files are copied in as adoption does, which
   needs the ancestors before the inspector runs: a second inspector run.
2. *Emitter and renderer.* Place the skeleton's metadata class in the module's package, with that package's
   accessibility (`Renderer.Env`).
3. *Index and codec.* Mark skeleton entries with an extension record of the index, as `x a` marks adopted ones, with
   the fingerprint of 9.6 so that two modules' skeletons of one class resolve by 9.6's rules; additive under ABI 4.
4. *Runtime.* Resolution of inherited members from described bases exists; the queries filter skeletons if so decided.
5. *Build manifests and phase 3.* Manifests list the skeletons, so that a downstream module does not describe them
   again; the copied-annotation hashes of Q-24 disappear for them.
6. *Proxies.* A trait whose library ancestor becomes a skeleton takes the path of described trait ancestors; the
   proxy fixtures and the phase-5 checks are to be re-verified (the brief allows proxy changes only where phase 4
   needs them; this would be such a case).
7. *Checks.* Golden oracles of every module with flattened members, phase-1 checks 33, 34, 45, 48, new checks for
   invocation through a skeleton, the corpus run before and after (scalatest-core's encoded size), the native budget
   per member (skeleton members count as described members).

Estimate: three to five working days **[A]**, more than any one of milestones 1 to 4; the risk is in item 1 and
in the generated code over the standard library's collection traits (the corpus run compiles them today only as
adopted classes in their own packages).

## 7. Milestone 6: the renderer's "at first" limits — not built

Not started, because milestone 5 stopped the sequence (section 6). It is independent of milestone 5 and could run on
its own. What each limit of 16.6 and ADR-026 would take, with its size in the corpus run **[V]** (`m4-corpus.txt`,
diagnostics per reason):

| Diagnostic of the corpus run (R101 unless noted) | scala-library | scala3-compiler | scalatest-core |
|---|---|---|---|
| Class type parameter is higher-kinded: methods; properties (R112); classes without a class literal (R113) | 365; 59; 14 | 0 | 0 |
| Type parameter bound outside the renderable subset (F-bounds, higher-kinded bounds): methods; constructors | 39; 16 | 3; 0 | 37; 0 |
| Method type parameter with both a lower and an upper bound | 1 | 24 | 0 |
| Refinement in a parameter type: methods; constructors | 3; 0 | 42; 14 | 0 |
| Parameter type outside the subset, cause not split (opaque types among them, also path-dependent and applied abstract types): methods; constructors | 30; 50 | 235 (+104 "type", +10 "abstract"); 24 | 24 (+4 "abstract"); 0 |
| *For comparison, milestone 5:* generic member of an ancestor without descriptor; flattened overload | 5; 0 | 87; 6 | 135; 26 |

The generator does not report the wrapper objects of top-level definitions (they are not discovered at all), so the
corpus gives no count for them.

What carries over from milestones 1 to 4: the conversion already produces F-bounds (milestone 1), lambdas for
higher-kinded bounds (milestone 3) and opaque types with their upper bounds and underlying types (milestone 4), so the
missing piece in each case is the renderer — the Scala text of the generated call — and the checks; not the model.

* **Opaque types in signatures (RR-20).** Half of it works already: a result or property of an opaque type is read
  (`p4.Types.code: Aliases.Code` is dispatched as `t.code` **[V]**, generated `Types$$Reflection.scala`), and
  `Renderer.source` renders `Type.Opaque` for casts. A *parameter* of an opaque type is not invocable: the phase-5
  negative fixture's `Thermo.temp(c: Units.Celsius)` gives "parameter c: Celsius is outside the renderable subset"
  (R101), and the trait is not proxyable (R131) **[V]** (`phase5-negative` diagnostics). The missing piece is the
  parameter's run-time class: `Generator.signatureProblem` rejects a parameter whose `Renderer.erasure` is empty, and
  `Renderer.erasure` has no case for `Type.Opaque` **[V]** (source), while the extractor's `erasedOf` already computes
  the JVM erasure from the opaque type's right-hand side. Half a day, plus the proxy checks with `Thermo` turned
  positive **[A]**.
* **F-bounded type parameters.** A call instantiates type parameters to their upper bounds; for `T <: Comparable[T]`
  the bound mentions `T`, so the generated call needs an existential instantiation the compiler accepts (a cast of the
  target to a wildcard type and of the arguments to the erased bound) or an explicit type argument built from a
  wildcard. Not every F-bound has one; the cases without stay not invocable with their reason. About a day **[A]**.
* **Higher-kinded type parameters.** A type argument for `F[_]` must be a type constructor; instantiating to the bound
  means passing the bound's lambda or `[X] =>> Any`. The corpus shows how often (above). About a day **[A]**.
* **Refinements.** 6.3 has no refinement form; members whose signatures have one stay `Unsupported` (16.6 says so
  explicitly). A form of its own would be a model change (codec record, algebra rule); proposed to stay unsupported.
* **Top-level definitions.** The wrapper object `<file>$package` is not described (16.6). Describing it needs a name
  for the descriptor (the wrapper's binary name is not writable in source), a rule for several files of one package,
  and the invocation of its members through the package (`p.f(x)`), which the renderer can write. About a day
  **[A]**.

Each case that stays not invocable keeps its reason in the diagnostics and the model (R101), as today.

## 8. Milestone 7: Q-7 and Q-8

Milestone 7 was not run as a milestone of its own (section 6). The evidence on Q-7 is a by-product of milestone 4 and
is given here with a proposal; for Q-8 only a count and a preliminary proposal.

**Q-7 — skeletons for classes that occur only in signatures.** Evidence **[V]** (`m4-corpus.txt`,
`m4-corpus-signature-skeletons.txt`, `m4-phase4-checks-jvm.txt`):

| Library | Default: declarations, bytes | With signature skeletons: declarations, bytes | Added | Added against the encoded specifications |
|---|---|---|---|---|
| scala-library | 293, 44,914 | 556, 117,087 | 72,173 bytes | 3.6 % |
| scala3-compiler | 775, 77,530 | 1,107, 155,289 | 77,759 bytes | 2.2 % |
| scalatest-core | 54, 9,824 | 297, 90,787 | 80,963 bytes | 5.3 % |

The generated code compiles in both runs; the generator's time does not change beyond its spread (15.0 against
16.2 s, 22.9 against 23.2 s, 28.2 against 29.2 s, forked process included) **[V]**. In a native image of the realistic module:
the type document grows from 188 declarations and 12,698 bytes to 236 and 26,345 (+13,647 bytes, 0.8 bytes per member); at `ff2e371` the executables with metadata are 44,134,400, 44,130,304 and 44,130,304 bytes against 44,171,264, 44,134,400 and 44,146,688 by default, and metadata alone per member is 416.6 in the median against 416.1: the difference is below the spread of three builds of one commit (37 KB by default) **[V]** (`realistic-measurements-signature-{1,2,3}.txt`, `measure-budgets.txt`). The first run, at `519e71d`, found the same: 408.9 against 411.0, the same median executable (`measurement-519e71d/`).

* Without them, conformance answers `Unknown` wherever a signature-only class is involved: the producer of
  `ArrayBuffer[String]` against `Seq[String]` (CDI's RR-8 example), `unify` against `Repository[String]`, and 35.6 % of
  the oracle's pairs with the described lookup against 3.6 % with the full one (section 3).
* The cost is metadata only: no generated class, no dispatcher; the document is decoded on the first conformance
  question.

*Proposed decision P1:* record the skeletons of signature classes by default (`--signature-skeletons` defaults to
`true`, and the option stays for modules that want the smaller output), because RR-8 needs them and their cost is
small: 2 to 5 % of the encoded specifications in the corpus, and in the realistic module's native image about 14 KB, below the spread between builds. The alternative is to keep them off and let CDI report `Unknown` as a deployment problem for producers of
library types, which RR-8 rules out.

**Q-8 — an index of extension methods by receiver type.** Extension methods are described on their object, flagged
`isExtension`, the receiver first (7.4). Count **[V]** (the models of the milestone-4 corpus run, members whose modifiers include `extension`): 51 in scala-library (40 of them `inline`, so not invocable), 464 in scala3-compiler (15 `inline`), 2 in scalatest-core (both `inline`). With the conformance algebra,
"extensions applicable to `T`" can be computed at run time from the descriptors: every method with `isExtension` whose
receiver type `T` conforms to (`Yes`), with `Unknown` reported as `subtypeCandidates` does. *Proposed decision P2
(preliminary):* no generated index; a registry query `extensionsFor(tpe)` over the described extension methods, built
lazily, three-valued like `subtypeCandidates`, in a later phase; the evidence still missing is a consumer that needs
it: the architecture documents of Scala EE CDI, Property, Validation and ORM do not ask for one **[V]** (a search for
"extension method", `extensionsFor` and Q-8 in their `docs/`; Property's 4.5 uses extension methods as the consumers'
own vocabulary over its core, not through reflection).

## 9. Verification

After every milestone the existing checks ran locally, each `sbt` run in a fresh `--server -batch` process, one at a
time, nothing else building (milestone 1 and 2 together, then 3, then 4):

| Check | Milestones 1, 2 | Milestone 3 | Milestone 4 |
|---|---|---|---|
| Compile, unit tests of api, runtime and compiler, forbidden-API scans | pass | pass | pass **[V]** (`m4-jvm.txt`) |
| Large class, phase-2 and phase-5 negative checks, phase-5 checks (JVM and native image) | not run | pass | pass **[V]** (`m4-jvm.txt`) |
| Golden test | pass after updating `p2j/Bean` (D2) | pass after updating `ext/Ranking` | pass after updating every module's `Module.scala` and `model.txt` (the type document) |
| Phase-4 checks (JVM) | — | 33 checks pass | 59 checks pass **[V]** (`m4-phase4-checks-jvm.txt`) |
| Oracle, JVM against Node.js | pass **[V]** (`m2-oracle-*.txt`) | pass **[V]** (`m3-oracle-*.txt`) | pass **[V]** (`m4-jvm.txt`) |
| Corpus run (generated code of three libraries compiles) | not run | pass **[V]** (`m3-corpus.txt`) | pass, with and without signature skeletons **[V]** (`m4-corpus*.txt`) |
| Scala.js conformance (`jsConformance`, fastLinkJS and fullLinkJS against the JVM) | not run | failed on phase-2 check 17's pinned text (D2) | pass **[V]** (`m4-js.txt`); with the new phase-4 suite: 60 lines and its dump of 858, identical on fastLinkJS and fullLinkJS **[V]** |
| Scripted tests of the plugin (scratch Ivy home) | not run | 10 of 10 | 10 of 10 **[V]** (`m4-scripted.txt`) |

Milestones 1 and 2 were committed together after the first column; the second column caught the one effect the first
missed (phase-2 check 17 on Scala.js), which milestone 4 fixed.

### 9.1 After the merge of `master`

Every check of this repository ran at `bf900cc` (the merge of `master` at `abd3541`), one after the other, each `sbt`
run in its own `--server -batch` process with nothing else building, from 11:53 to 13:40 **[V]**
(`final-summary.txt`):

| Check | Result | Evidence |
|---|---|---|
| Static set, Scala 3.9.0, fresh action cache: unit tests, golden test, forbidden-API scans, large class, agent trace, conformance JVM against native image, synthetic dump and differential calls, ext, annotations, phase 1, concurrency, allocation, isolation, module lookup, duplicates, phase-5 negative and checks (JVM, native image, Scala.js, Scala Native), link check, oracle, phase-4 checks; with phase 4's checks in a native image and phase 2's checks | 25 of 25 steps pass; phase-4 checks identical on the JVM and in a native image (61 lines, `result: PASS`) | `final-verify-static.txt`, `final-phase4-native.txt` |
| The same with Scala 3.10.1 | 25 of 25 steps pass; the phase-4 checks' JVM output equal to 3.9.0's | `final-verify-static-3.10.1.txt` |
| Scenarios of 14.3 (fresh cache) | 27 of 27 pass | `final-incremental.txt` |
| Incremental checks of effective annotations and of private access | 5 of 5 and 4 of 4 pass, restored state equal to the baseline | `final-annotations-incremental.txt`, `final-private-incremental.txt` |
| ABI compatibility: this ABI-4 runtime with its own modules, with the pre-rename and the ABI-3 builds' modules, and the reverse: each pairing accepted, rejected with `MetadataAbiException` or not found, as expected; never misread | 16 checks pass, 0 failures | `final-abi-compat.txt` |
| Sample builds, JVM and Scala.js (scratch Ivy home) | pass | `final-sample.txt` |
| Size limits (10,001-class module) and the realistic module's dump, JVM against native image | pass; dumps identical (94,171 lines) | `final-size-realistic.txt` |
| Corpus run | pass; every line but times equal to milestone 4's | `final-corpus.txt` |
| Scala.js conformance, with the phase-4 suite | pass; phase 4: 60 lines and a dump of 858, identical on fastLinkJS and fullLinkJS | `final-js.txt` |
| Scripted tests of the plugin (scratch Ivy home) | 10 of 10 pass | `final-scripted.txt` |

Three steps of the run are marked `FAILED` in its summary; all three are faults of the check script, not of the build,
and `final-summary.txt` says so: two passed several `sbt` commands without `;` (the size step was re-run with
separators and passed; `linkCheck` and `phase5Platforms` pass inside both static sets), and the scripted step is
flagged by `SbtClient.ps1`'s rule that any `[error] (` line fails a run, which the negative test `stale-tasty` prints by
design (sbt exit code 0, 10 of 10 tests pass).

**A finding of the final run, fixed.** The forbidden-API scan passed with 0 violations, but its exempt findings rose from
the base branch's 14 to 28: milestone 3's extractor object `ArrayElements`, nested in the compile-time-only
`TypeConversion` class, compiles to a lazy module (`LazyVals`, `VarHandle`), which the scan lists and exempts as
compile-time code. `519e71d` makes it a private method; the static set with phase 2's and phase 4's checks, Scala.js conformance and the corpus run were run again on it and pass, the scan with 0 violations and the base's 14 exempt findings, the corpus run equal to milestone 4's but for times, the phase-4 checks' native executable 28 KB smaller **[V]** (`final-recheck.txt`). The other checks of the table were not repeated: the change turns an extractor object into a method of the same body, and the golden test and the corpus run show the generator's output unchanged.

**A finding of the measurement, fixed.** The first measurement of section 10 found the synthetic module over its
native budget because phase 4's runtime code made new collection types reachable. `ff2e371` replaces those calls with
loops and builders. The static set (Scala 3.9.0, fresh cache) with phase 2's and phase 4's checks, Scala.js conformance
and the corpus run were run again on it, one after the other, and pass: unit tests, oracle, phase-4 checks on the JVM,
in a native image and on Node.js included. Every output is equal to the re-check of `519e71d` once numbers are masked
(times, executable sizes, the scan's reference counts); the scan has 0 violations and 14 exempt findings, and the
phase-4 checks' native executable is 446 KB smaller **[V]** (`fix-recheck.txt`). The scenarios, ABI, sample, size and
scripted checks and the 3.10.1 static set were not repeated: the change is confined to the algebra's code in `Type`
and `Conformance` and to `Registry.typeParameter`, with no change to the generator, the codec or the SPI.

## 10. The budgets of 14.4

`scripts/measure-phase1.ps1 -Parts clean,edit,static,native` on each of two detached snapshot worktrees (five runs per
number, a fresh sbt server with a private, empty action cache), then `ap0Realistic/measureNative` three times on each
(Q-40), one after the other, nothing else building **[V]** (`measure-driver-summary.txt`, `measure-synthetic-before.txt`,
`measure-synthetic-after.txt`, `realistic-measurements-{before,after}-{1,2,3}.txt`, `measure-budgets.txt`). Before is
`cbea661`, the base of this branch (generated proxies with `master` at `04d60c4`); after is `ff2e371`. Synthetic module:
1,112 classes, 12,140 members; realistic module: 1,088 classes, 17,659 members (phase 5, 8.5 **[D]**).

The measurement ran twice. The first run, with `519e71d` as after, found the synthetic module over its native budget;
its evidence is in [`evidence/measurement-519e71d/`](evidence/measurement-519e71d/) and its finding below. After the
fix (`ff2e371`) both sides were measured again; the table is from that second run.

**Process affinity.** A first run without it measured, on the base commit, every single-threaded JVM figure about
2.3 times phase 5's (edit 5.34 s, over the 4 s budget; plain compilation of one class 1.79 s against 0.74 s), while the
native-image builds were as fast as in phase 5 **[V]** (`measure-noaffinity-synthetic-before.txt`). The
generated-proxies session saw the same effect on this machine today and removed it with the affinity `0xFFFF` (the
logical processors 0 to 15, the P-cores of the i7-14700KF) **[D]** (`docs/proxies/generated-proxies.md` 11.6 on branch `claude/generated-proxies-4e08e0` at `1f1cd00`, not in this branch). The run
was stopped and repeated with that affinity, which sbt, its forks and the native-image builder inherit; both runs
below used it, and their numbers are close to phase 5's again. The cause was not established.

| Measure (14.4) | Budget | Before (`cbea661`) | After (`ff2e371`) | Verdict |
|---|---|---|---|---|
| Generated source per class | at most 60 lines | 49.7 lines | 49.7 lines (module file +3 lines) | met |
| Generated class file per class, module class included | at most 4.5 KB | 4,398 bytes | 4,398 bytes (+620 bytes over all 1,114 files: the module's type document) | met |
| Clean build: generator's own time plus second pass, relative to plain compilation | at most 2 times | 1.59 (1.45 to 1.69) | 1.58 (1.39 to 1.65) | met |
| Edit of one class: generator plus second pass | at most 4 s | 2.52 s (2.40 to 2.82) | 2.60 s (2.34 to 2.76) | met |
| Native metadata alone per described member, synthetic module | at most 450 bytes | 377.5 (4,583,424 bytes) | 404.9 (4,915,200 bytes) | met |
| Native metadata alone per described member, realistic module, three builds | at most 450 bytes | 417.3, 372.5, 394.1; median 394.1 | 411.2, 417.0, 416.1; median 416.1 | met in every build |
| JVM registry bootstrap added by the index | at most 30 ms | 14.5 ms (104.9 − 90.4) | 14.3 ms (105.8 − 91.5) | met |
| Native registry bootstrap at 1,112 classes | no regression (1.6 ms) | 1.74 ms (1.72 to 2.10) | 1.73 ms (1.69 to 1.95) | met within noise (phase 5: 2.26 and 1.79) |

The generator's own time is 3.12 against 3.18 s for the clean build and 1.57 against 1.59 s for the edit; the type
document of the synthetic module has 6 declarations and 537 bytes **[V]**. The first run measured the same within its
spread for every row but the native ones of the after side: before 382.9 bytes per member on the synthetic module and a
median of 383.4 on the realistic one, clean 1.47 and 1.56, edit 2.30 and 2.42 s **[V]**
(`measurement-519e71d/measure-budgets.txt`).

**The first run: 450.4 bytes per member, and its cause.** At `519e71d` the synthetic module's executable with metadata
had grown by 901,120 bytes (28,016,640 → 28,917,760), and metadata alone was 450.4 bytes per member, over the budget.
Rebuilds of both sides with `--emit build-report` split the growth **[V]** (`native-growth-analysis.txt`): 559,000
bytes (46.0 per member, two thirds of the increase) were the synthetic module's own application methods `pick`
(`items.lift(index)`) and `merge` (`weights.sum`), 2,000 identical methods compiled larger, while their bytecode and
the generated classes were unchanged. The classes that had code after and none before name the cause: `Range` and
`JFunction1$mcZI$sp` (from `indices` and `indices.forall`), `View.DistinctBy` (from `distinct`), the companion of
`ArraySeq` and `SeqFactory.Delegate` (from `Seq(...)` and varargs), and code in `IndexedSeq`, `Iterator` and
`EvidenceIterableFactoryDefaults`; all of it came with phase 4's algebra and is gone after the fix. Each collection
type the runtime newly instantiates is a possible receiver of the collection calls that the dispatchers inline into application code, so the native compiler compiles those calls differently in every described
class. 14.4 names exactly this effect ("Runtime code is paid per class", phase 1b's `Vector.range`, E-37), and risk R7
of section 16 mitigates it with "no new collection types in runtime code that metadata reaches". The first version of
this report (`3f8e14f`) read the growth as a property of the measurement and proposed to accept it or to measure
differently (P8, D13); that contradicted 14.4 and R7, and both are withdrawn.

**The fix.** `ff2e371` replaces those calls, and the algebra's calls of `lift`, with loops, an index check (`Type.at`)
and builders of types the runtime already instantiates, as phase 1b did for `Vector.range`; the algebra's behaviour is
unchanged (section 9.1). Rebuilt with build reports, no class has code after that had none before except phase 4's own, and the code of the synthetic
packages is byte-identical to the base: 6,707,692 bytes on both sides **[V]** (`native-fix-analysis.txt`). What remains
is phase 4's own code:

| Part of the growth at `ff2e371`, synthetic module | Bytes | Per member |
|---|---|---|
| Executable with metadata (measured: 28,016,640 → 28,278,784) | 262,144 | 21.6 |
| of which code: phase 4's framework code (`TypeAlgebra`, `Type`, `TypeInfo`, `SpecCodec`'s type-document decoder, `Registry`) | 137,551 | 11.3 |
| of which code: Scala collection methods it calls, `java.util` and the rest of the JDK | about 57,500 | 4.7 |
| of which image heap (strings, classes, the type document) and alignment | about 67,000 | 5.5 |
| The synthetic module's application code and the generated `$$Reflection` classes | 0 | 0 |

Metadata alone rose by 27.4 bytes per member (377.5 → 404.9): 21.6 from the executable with metadata, and 5.7 because
the "application reachable" executable, which does not reach the registry and so contains no phase-4 code, came out
69,632 bytes smaller in this build than in the base's (23,433,216 → 23,363,584), within the spread of builds: the
base's own "reachable" executable differs by 65,536 bytes between the two runs **[V]**.

The realistic module's executable with metadata grew by 225,280 bytes in the median (43,921,408 → 44,146,688; the base
measured 43,925,504 in the first run). One build per side with a build report: the module's own code grew by 5,760
bytes of 17.3 MB, phase 4's framework code by 141,628 bytes and `java.util` by 15,402 **[V]**
(`native-fix-analysis.txt`). So phase 4's code is a fixed cost of 225 to 262 KB per program, 13 and 22 bytes per member
at these module sizes and less in larger ones. In the first run the realistic executable had grown by only 127 KB in
the median; the likeliest reading is the same inlining effect in the other direction, with more receiver types fewer
collection calls inlined into the module's own methods. It was not verified with a build report at `519e71d`
**[A]**.

Q-7 on the realistic module (three builds with `AP0_SIGNATURE_SKELETONS=true`, `realistic-measurements-signature-{1,2,3}.txt`)
is in section 8.

## 11. Proposed owner decisions, deviations and open issues

### 11.1 Proposed decisions

* **P1 — Q-7: signature skeletons by default.** Turn `--signature-skeletons` on by default (section 8), because CDI's
  RR-8 needs them and their cost is small (section 8, section 10). *Alternative:* keep them off and let consumers see
  `Unknown`.
* **P2 — Q-8 (preliminary): no generated index of extension methods;** a lazy registry query over the described
  extension methods with the conformance algebra, when a consumer asks for it (section 8).
* **P3 — Milestone 5: what a member-carrying skeleton is, before it is built** (section 6). Proposed: (a) call it a
  *library descriptor*, so that "skeleton" keeps 6.5's meaning (type level only, which milestone 4 built and RR-8
  uses); (b) a library descriptor is a full descriptor of a library ancestor, generated automatically by the first
  module that has a described subclass of it, unless a build manifest on its classpath lists it; (c) its metadata
  class lies in the module's generated package, not the ancestor's, so that two modules never write the same class
  file; (d) it is visible like an adopted class (`describe`, `classes`, `subtypesOf`) and resolved by 9.6's rules for
  adopted classes; (e) every accessible ancestor outside the module whose members are flattened today becomes one; own
  `@unreflected` and inaccessible ancestors keep being flattened. With (a) to (e) decided, milestone 5 is three to five
  days **[A]**.
* **P4 — The type document as built:** `MetadataModule.types` as an additive SPI member under ABI 4, a document
  `anjunar-types 1` with format-3 type records (section 5, D10).
* **P5 — Format 3 only where needed** (D5): a specification with a bound lambda parameter is format 3, every other
  stays format 2.
* **P6 — `subtypesOf` and generic subclasses** (F4, D9): a generic subclass is not returned for an applied type
  argument; `unify` finds it.
* **P7 — The order of the rest of phase 4:** milestone 6 (independent of milestone 5, about four days for the four
  limits with checks **[A]**) before milestone 5, since RR-20 is a CDI requirement and the gain of milestone 5 is
  concentrated in modules whose classes extend the standard collections (section 6).
* **P8 — withdrawn.** The first version of this report (`3f8e14f`) proposed to accept the synthetic module's 450.4
  bytes per member or to change how "metadata alone" is measured. The cause was new collection types on the runtime
  path, which 14.4 and R7 rule out; `ff2e371` removes them and the budget is met (section 10).

### 11.2 Deviations from the architecture document, with proposed corrections

| # | Section | Deviation | Proposed correction |
|---|---|---|---|
| D1 | 6.8 | Conformance needs 6.5's skeletons for any class that is not described; without them `Unknown (no type information)` | One sentence in 6.8 |
| D2 | 6.6, 6.10 | The F-bound's `LazyRef` now converts (to `Comparable[T]`); members with F-bounds stay not invocable | 6.10's row: converted, not invocable until the renderer handles them |
| D3 | 19 | Member types seen from a wildcard receiver cannot be compared with the compiler's (a selection `Container[?]#A`) | A note at the oracle criterion |
| D4 | 6.3 | `Type.Bound(level, index)` exists for lambda parameters | Add it to 6.3 |
| D5 | 10.9 | Format 3 is per specification, not per release | 10.9 states the rule (P5) |
| D6 | 8.6, 6.3 | The annotation data of types and of declarations are converted by two implementations of 8.6's subset | Note it; one code path later |
| D7 | 6.5 | The level "Reference" is not recorded; the `SymbolId`s in types carry it | Drop the level or mark it implicit |
| D8 | 9.4 | `subtypeCandidates`, `unify`, `ClassRegistry` as a `TypeLookup` are new | List them in 9.4 |
| D9 | 6.8, 9.4 | `subtypesOf` for generic subclasses (F4) | One sentence (P6) |
| D10 | 9.2, 10.1 | The module's type document (`MetadataModule.types`) | List it, additive under ABI 4 (P4) |
| D11 | 6.5, 7.4, ADR-012, Q-31; CDI RR-8 | "Skeleton type" has three meanings (section 6) | P3 (a) |
| D12 | 7.4, 16.6 | A result or property of an opaque type is already readable; only parameters are not invocable | 16.6 and 7.4 say "parameters of opaque types" |
| D13 | — | Withdrawn: the first version of this report listed the native growth of section 10 as a deviation of the measurement; it was a defect of phase 4's runtime code, fixed in `ff2e371` | — |

### 11.3 Open issues

1. Milestones 5, 6 and 7 are not built (sections 6 to 8); the criteria "large library ancestors as skeleton types"
   and "Q-7 and Q-8 decided" are open.
2. CI has not run phase 4's steps, and nothing ran on Linux: nothing was pushed. The new CI steps (`oracleCheck`,
   `phase4Native`, and the phase-4 suite inside the existing `jsConformance` step) ran locally on Windows only.
3. `Unknown` causes the algebra could reduce later: type constructors and lambdas compared by equality only (799 and
   440 of the oracle's 1,904), intersections against unions (59), generic tuples (3) (section 3).
4. The type document is decoded as a whole on the first conformance question of a module; for a module with
   signature skeletons on (P1) that is up to 155 KB in the corpus (scala3-compiler). Not measured as bootstrap time.
5. Nothing but a native measurement catches a new collection type on the runtime path (R7): the static set passed at
   `519e71d` with the synthetic module over its budget. A check that lists the collection classes the api's and
   runtime's class files instantiate or call into, against a pinned list, as the forbidden-API scan does for its
   rules, would catch it at compile time **[A]**; not built. The realistic module's smaller growth at `519e71d`
   (section 10) is not explained beyond an assumption.
6. Without process affinity this machine measured every single-threaded JVM figure about 2.3 times higher on
   2026-12-03 (section 10). Measurements of later phases should set the affinity, or first check one figure against
   phase 5's, until the cause is known.

## 12. Commits

| Commit | Content |
|---|---|
| `dde1bf5` | Milestones 1 and 2: the conformance algebra, the oracle with CI step and `verify-static` step; golden `p2j/Bean` |
| `5333e1a` | Milestone 3: `Lambda`, `Bound`, `Annotated`, `Member` in the conversion, format 3 where needed, `TypeToken` for every form; phase-4 fixture and checks with CI step; golden `ext/Ranking` |
| `62304f0` | Milestone 4: the type document, `MetadataModule.types`, `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates`, `unify`, `--signature-skeletons`; the phase-4 suite on Node.js; golden updates; phase-2 check 17's pinned text |
| `bf900cc` | Merge of `master` at `abd3541` (architecture draft 0.9, revision 10; documents only, no conflict) |
| `519e71d` | `ArrayElements` as a method: no lazy module in the compile-time conversion, the scan's exempt findings back at 14 (section 9.1) |
| `3f8e14f` | This report's first version, the final checks' evidence and the first measurement of section 10 |
| `ff2e371` | No new collection types on the runtime path: loops, `Type.at` and builders in `Type`, `Conformance` and `Registry` (section 10) |
| the commit of this revision | The re-check after `ff2e371`, the second measurement (the first one moved to `evidence/measurement-519e71d/`), the build-report comparison, this revision of the report |
