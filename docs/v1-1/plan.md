# Scala EE Reflection 1.1.0: plan

| | |
|---|---|
| Date | 2026-12-05 |
| Scope | The minor release 1.1.0: three additive features that Scala EE Validation asked for (its `docs/ARCHITECTURE.md` 9.2, rows RR-V1, RR-V2 and RR-V8; `docs/v2/rr-v1.md`; `docs/v1/report.md`, E-V34 and E-V35) and a design spike for RR-V7 |
| Branch | `claude/loving-faraday-6fc495`, cut from `master` at `5d983a9` (1.0.1-SNAPSHOT, after the release of 1.0.0 as `v1.0.0` on `12364f9`) |
| Not in this branch | RR-V4 and RR-V6 (1.0.1, another session); `version.sbt` and tags (the main session releases); `docs/ARCHITECTURE.md` (the doc session: proposed changes go into the report) |
| Report | `docs/v1-1/report.md`, evidence in `docs/v1-1/evidence/` |

## 1. Constraints

Every milestone keeps 1.0 compatibility (`docs/guide/compatibility.md`, section 2):

* **API and SPI:** no change. MiMa and TASTy-MiMa against 1.0.0 must pass (`scripts/verify-compatibility.ps1`, CI job
  `compatibility`). Runtime and generator classes are not public; changes there are internal.
* **ABI 4:** unchanged. No new record, no new SPI member, no `x r`. A 1.0 runtime reads what the 1.1 generator writes
  (the same records; RR-V2 only turns members that were not invocable into invocable ones, which a 1.0 reader handles as
  any invocable member), and the 1.1 runtime reads what the 1.0 generator wrote (`scripts/verify-abi-compat.ps1`
  against the archived 1.0.0 build).
* **Budgets of ARCHITECTURE 14.4:** every one stays met. The synthetic and realistic modules have no annotated types
  and no member annotation that reaches `@reflect`, so RR-V1 and RR-V2 must leave their generated code byte-identical
  (golden test); RR-V8 changes runtime code on the path every native image reaches, so it is measured against a
  snapshot of `master` (native metadata per member, bootstrap) and checked by `collectionUsageCheck`.
* **Diagnostic codes:** no new code, none changes its meaning. RR-V2 makes R101 and R110 rarer; it does not redefine
  them ("outside the renderable subset" stays their reason).

## 2. Milestones

Each milestone is one or more commits on this branch, with its tests, before the next begins.

### M1. RR-V2: annotated types render as their underlying type

* `Renderer.sourceIn`: `Type.Annotated(u, _)` renders as `u` (casts, type arguments, generic helpers, proxy
  signatures all go through it). `Renderer.erasureAt`: as the erasure of `u`. `Renderer.isContextFunction`: looks
  through the annotation.
* The emitter's matches on a parameter's top-level form (by-name, generic array) look through annotations, so that
  `Array[T] @A` takes the same path as `Array[T]`.
* The model is unchanged: descriptors keep `Type.Annotated` (`Property.tpe`, `Parameter.tpe`, the type documents).
* Tests: a unit test of the renderer; a fixture in the phase-4 module (`ap0/phase4`) with `List[String @A]` as a
  constructor parameter, a case-class property, a method parameter and result, and an `Array[T] @A`, invoked on the
  JVM, in a native image and on Scala.js; the golden files of the phase-4 module change only there.
* Corpus: `ap0Corpus/corpusRun` before and after with 3.9.0 (and 3.10.1); the R101 count of scala-library is
  reported, and every newly invocable member compiles in the second pass.

### M2. RR-V1: member annotations make a class a root of the `Annotated` scope

Rule 5 of `ExtractionRun.select` (next to rules 1 to 4 of 9.1): an admitted class is a root when a member carries an
annotation whose class reaches `@reflect` (the chain of `reachesReflect`, at most 16 links), in one of these places:

1. a parameter of one of its constructors;
2. one of its `val`, `var` or `def` members, or a parameter of such a method;
3. a type within the declared type of 1 or 2: a parameter type, a result type, a type argument at any depth
   (`List[String @NotBlank]`, `Map[String, List[Int @Min(0)]]`).

Members are the class's own declarations and, as for class annotations (rule 1, 8.7), those of its base classes and
traits, where an annotation class that carries `@notInherited` counts only on the class's own declarations. A member
marked `@unreflected` does not count (it is not described). Java classes carry no Scala annotations and are never roots
by this rule.

* Implementation in `Extractor.isRoot`, with `reachesReflect`'s per-class cache; no change to scope `All`.
* Tests: unit tests of the compiler where the existing selection tests live; the scripted test `scope-annotated` with
  `Person(@NotBlank name: String)` (constructor parameter), a class with only an annotated `def`, one with only an
  annotated `var`, one with only `List[String @NotBlank]`, one that inherits an annotated member from a trait, and the
  negative cases (an annotation that does not reach `@reflect`, a `@notInherited` one inherited, an `@unreflected`
  member).
* Size effect on the realistic module: `ap0RealisticAnnotated` as it is (its member annotations `Column`, `Id`,
  `NotNull`, `Indexed` do not reach `@reflect`: the same 542 classes expected), and a variant in which `Column` and
  `NotNull` carry `@reflect`, as a validation framework marks its constraint classes: described classes, members,
  generated class files, and the native executable with metadata, against 6b's figures.

### M3. RR-V8: the cold first access to a class on the JVM

* **Fixture** `ap0/cold-access` (project `ap0ColdAccess`, not aggregated, not published): a model like Validation's
  `Booking` without Validation itself: `@reflect` constraint-like annotation classes with defaults, arrays, nested
  annotation arguments and meta-annotations (a composed one), group traits, a case class of twelve annotated
  parameters extending a trait with an annotated abstract member, nested and cascaded case classes, `Option`, `List`
  and `Map` properties; and a second model of the same shape for the warm-up ("first class", Validation's `BBooking`).
* **Probe** `cold.Main`: in a fresh JVM, the registry, then the first class's walk, a pause, then the next class's walk
  as Validation's metadata build reads it (`ofInstance`, `runtimeClass`, `properties` with `isReadable`, `tpe` and
  effective `annotations`, typed instances, `metaAnnotations`, the constructor parameters' annotations, the classes it
  cascades to), timed by `System.nanoTime`.
* **Measurement** `ap0ColdAccess/coldAccessMeasure`: fresh JVMs (C2 with `-XX:-EnableJVMCI` as 6b's startup
  measurement, and with JDK 25's AOT cache after a training run), medians and ranges; **profile** with JFR execution
  samples every 1 ms over many fresh JVMs, attributed by a small analysis program (`scripts/ColdProfile.java`) to
  decode, member assembly, effective annotations, class loading and call-site linking.
* **Optimise internally**: laziness, caching, and no closures on the first-read path (loops instead of `map`,
  `foreach`, `exists` with lambdas there), in the runtime and in the decoder (`internal.SpecCodec`). No API change, no
  generated-code change. Collection types only from those already pinned in `project/collection-usage.txt`; a changed
  list is updated with `collectionUsageUpdate` after `ap0Synthetic/measureNative`.
* **Result**: before and after (ABAB, fresh JVMs), without and with the AOT cache; the native metadata per member and
  the bootstraps of 14.4 against the base.

### M4. RR-V7: design spike, per-class reach on Scala.js

A design note `docs/v1-1/rr-v7-reach.md`: why the module index reaches every class (`MetadataModule.load(slot)`), what
an opt-in path would need (for example `Reflection.of[T]` referencing T's metadata statically, the index kept for
discovery), whether it fits ABI 4 (records, SPI, the `x r` rule) and the one-release rule; the potential measured with
Validation's numbers (+97,721 B against +71,874 B gzipped, E-V34) and a measurement of per-class metadata on Scala.js
in this repository. Built only if clearly within ABI 4 and small; otherwise the note recommends.

### M5. Checks, documents, push

* `CHANGELOG.md`: a section "## 1.1.0 (not yet published)".
* Local: `scripts/verify-static.ps1 -FreshCache` with 3.9.0 and 3.10.1; `ap0Corpus/corpusRun`; `ap0JsCore/jsConformance`;
  the scripted tests; the samples; `scripts/verify-abi-compat.ps1`; `scripts/verify-compatibility.ps1`.
* Push the branch; CI green in every job (HTTP 429 of Maven Central is a flake: `gh run rerun <id> --failed`).
* `docs/v1-1/report.md`: results with evidence, every decision taken (by recommendation, with the rejected
  alternative), the proposed changes to `docs/ARCHITECTURE.md` (9.1, 4.x/10.x, 14.4) for the doc session, open points.

## 3. Decisions taken in the plan

| # | Question | Decision | Rejected |
|---|---|---|---|
| P1 | Which member annotations make a root (RR-V1) | Constructor parameters, `val`/`var`/`def`, method parameters, and annotations in their declared types at any depth | Only constructor parameters and properties: method validation (parameter constraints) is Bean Validation too, and the index's `x M` already counts method parameters |
| P2 | Inherited members (RR-V1) | Count, with `@notInherited` honoured, as class annotations do (rule 1) | Own declarations only: a case class that implements an annotated trait member would not be validated |
| P3 | A new diagnostic for member roots | None; the report lists described classes as before | A new info code: the compatibility guide allows one, but nothing needs it |
| P4 | RR-V2 rendering | Underlying type everywhere a type is rendered (dispatch, helpers, proxies) | Only in the dispatch casts: proxies of such traits would stay unbuildable for no reason |
| P5 | RR-V8 fixture | Our own model of Validation's shape in `ap0/cold-access` | Depending on Validation's artifacts: read-only sibling, and a cycle of builds |
| P6 | RR-V7 | Design note first; built only if within ABI 4 and small | Building it in 1.1.0 regardless |
| P7 | Order | M1 (small, corpus impact) before M2, M3 (largest uncertainty), M4 | — |
