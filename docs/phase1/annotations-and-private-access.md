# Phase 1: one execution backend, effective annotations, private access

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | Three decisions of draft 0.8 on the static backend: ADR-026 (remove the dynamic backend), ADR-025 and 8.7 (effective annotations), ADR-027 (private and protected members through `derives PrivateAccess`) |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0, scala-cli 1.16.0 |
| Branch | `claude/static-annotations-private-43bf09`, cut from `master` at `591cabe`; commits in section 10 |
| Status | Milestones 1 to 3 done and verified on Windows, JVM and native image. CI workflow updated, not run (not pushed). |

Marks: **[V]** verified in this work, with the evidence file named (in [`annotations-evidence/`](annotations-evidence/),
`README.txt` lists every file); **[D]** taken from documentation or an earlier report of this repository (named);
**[A]** assumed or inferred. `docs/ARCHITECTURE.md`, `docs/ap0/**`, `docs/ap0r/**`, `docs/platforms/**`, the earlier
reports and evidence of `docs/phase1/` and `spikes/**` were not changed; nothing was pushed or merged; `publishLocal`
was not run.

## 1. Result

| Milestone | Result | Format version | `abiVersion` |
|---|---|---|---|
| **1. Remove the dynamic backend (ADR-026)** | Module, settings, generator mode, verifier, resources, registrations, `MetadataModuleSource`, `@privateAccess`, scan exception, CI steps and dynamic-only scripts removed; the extension fixture stays as a static corpus. Every static check passes; every result file equals `master`'s apart from what the removal changes by definition (the backend name, the third `ServiceLoader` resource, the wording of checks 07 and 10 of before the prototype); the conformance executable has `master`'s size to the byte **[V]** (`m1-diff-against-master.txt`) | 2 | 2 |
| **2. Effective annotations (ADR-025, 8.7)** | Declared annotations in source order; override references; copies of the annotations of ancestors without descriptor; `declaredAnnotations`, effective `annotations`, `source`, `isInherited`, `@notInherited`, `annotatedWith` on the effective view, `declaredAnnotatedWith`. Twelve conformance checks pass on the JVM and in a native image with identical lines; the registry dumps of the fixture and the synthetic module say the same as before; five cross-module incremental scenarios pass, which answers Q-20 **[V]** (`m2-*`) | 2, extension records | 2 |
| **3. Private access (ADR-027)** | `PrivateAccess` and its macro in `reflection-api`, one shared index function; the generator finds the accessor by type and delegates private and protected members to it; layout compared at run time and at compile time; `Member.visibility`. Scenario (b) of `docs/ap0r/prototype.md` 4.3 runs through the static backend on the JVM and in a native image without registrations, with the prototype's results; a changed private member is regenerated; stale pairs fail with the layout message, at run time and at compile time **[V]** (`m3-*`) | 2, extension records | **3** for a module with an accessor, 2 otherwise |

Budgets of 14.4 on the synthetic module (section 7) **[V]**: the generated code of the synthetic module is byte for byte
that of `master` after each milestone; source per class (49.7 lines), edit cycle (2.4 s), native growth (11.7 KB per class,
the margin to 12 KB about 0.3 KB) and both registry bootstraps are within budget; the class file per class (4.3 KB
against 3 KB) and the clean-build ratio (2.2 to 2.3 against 2) stay missed as on `master`, unchanged by this work.

## 2. Milestone 1: the dynamic backend removed

**Removed** **[V]** (commit `3af55d6`):

| Area | What |
|---|---|
| Module | `reflection-backend-dynamic` (binding codec, `DynamicBackend`, its service file and native-image metadata, `BindingCodecSuite`) |
| Generator | `JvmDerivation`, `JvmModel`, `DynamicGenerator`, the Java class-file verifier `ClassFileCheck`; the options `--backend`, `--extensions`, `--availability`; the extractor's JVM references, top-level wrappers and private opt-in; diagnostics R106 and R107. `Extractor`, `Generator`, `Main`, `Model`, `project/ReflectionPlugin.scala`, `project/ForbiddenApiScan.scala` and `project/ClassFileReferences.java` had not changed since the prototype was merged; they are restored to their state before it (`2c3850b^1`) |
| Build | the settings `reflectionBackend`, `reflectionDynamicExtensions`, `reflectionBackendName`, `reflectionResourceMappings` and the enum `ReflectionBackend`; the skipped second pass and the resource packaging; the backend classpath helpers of `build.sbt` |
| SPI and API | `MetadataModuleSource`, `MetadataModule.backend`, `ModuleInfo.backend`; the runtime's second anchor and its service file; the module-source lookup in `Discovery` (the seam itself stays, now with one lookup per provider type) |
| Prototype opt-in | `anjunar.reflection.annotation.privateAccess` |
| Checks | the scoped exception of the forbidden-API scan; the agent trace expects the two `ServiceLoader` resources of before the prototype; the dynamic and differential CI steps |
| Scripts | `scripts/differential-ap0r.ps1`, `scripts/measure-edit-interleaved.ps1` (both compare the two backends); the `-Backend` option of `scripts/measure-phase1.ps1` |

**Kept**: the extension fixture, renamed `ap0/ext` and `ap0/ext-app` (projects `ap0Ext`, `ap0ExtApp`). Its opaque types, F-bounded and
higher-kinded type parameters and top-level definitions compile and are reported as not invocable (`[refused]` lines);
milestone 3 adds the private members to it. The registry dumps, the calls over every member of the synthetic module,
the memory run, JMH and the timed loops serve the static backend and stay. New: `scripts/verify-static.ps1`, every
static check in one sbt server, with the result files and a comparison against an earlier run.

**Reproducing the AP0-R reports.** `docs/ap0r/prototype.md`, `docs/ap0r/decision-rule.md` and the evidence of
`docs/phase1/spi-finalisation.md` name code this milestone removes. Their reproduction instructions hold at `591cabe`,
the commit before the removal.

**Equality with `master`** **[V]** (`m1-baseline-master-summary.txt`, `m1-verify-summary.txt`, `m1-diff-against-master.txt`):
both runs of `scripts/verify-static.ps1 -FreshCache`, each on a detached snapshot (`591cabe` and `3af55d6`), passed
every step: unit tests, golden test, forbidden-API scans, the class with 1,000 members, agent trace, conformance on the
JVM and in a native image, registry dumps of the fixture (JVM, native) and of the synthetic module (JVM, native), the
17,248 calls (JVM, native), the no-module check, the corpus checks. After removing the backend name from `master`'s
files (` backend=static`, `, backend static`, ` (backend static)`, the calls' first line), the files differ only where
the removal changes them by definition:

| File | Difference |
|---|---|
| conformance (JVM, native) | checks 07 and 10 have their wording of before the prototype again ("through ServiceLoader", "no metadata file") |
| registry dumps, calls, golden test, no-module, large class, synthetic scan | none (golden test: timings only) |
| corpus checks | the header line |
| agent trace | the third resource, `MetadataModuleSource`, is gone |
| forbidden-API scan | the dynamic module and its notes are gone; `reflection-api` has 2 classes, `reflection-runtime` 1 class fewer |

Native executables: the conformance executable 16,089,088 bytes and the calls executable 27,742,208 bytes, both equal to
`master`; the synthetic dump executable 12,288 bytes and the no-module executable 8,192 bytes smaller (the module-source
lookup is gone); the corpus executable 12,288 bytes larger, which the renamed module and the changed strings of its
checks must explain **[A]**. Incremental scenarios of 14.3: as on `master`, every step but the known s4b
(R20) **[V]** (`m1-incremental-summary.txt`).

## 3. Milestone 2: effective annotations

### 3.1 What the generator does

**[V]** (commits `3424cae`, `4015dad`; `ap0/annotations/*-metadata/model.txt`):

* **Declared annotations in source order.** `Symbol.annotations` lists them in reverse; the extractor sorts by the
  start of the annotation tree, with the reverse order as fallback where a tree has no position. `@Marker("C.rep1")
  @Marker("C.rep2") @Named("C.rep3")` is recorded in that order (check 9). Annotations of `scala.annotation.internal`
  (such as `SourceFile`, E-23) and of `scala.annotation.unchecked` were already left out by the AP0 extractor; Java
  annotations stay reported (R103), not modelled.
* **Property sites (8.4).** A property's declared annotations unite those on the field or getter, on its setter (a
  `var`'s, or a user-written setter paired with a `def`) and on the primary-constructor parameter of the same name, in
  source order. A case-class parameter's annotation therefore appears on the property and on the constructor parameter
  (check 10).
* **Override references.** For every property and method, `Symbol.allOverriddenSymbols` in its order. A reference is
  recorded where the overridden member's owner has a descriptor and describes the member; the runtime reads its
  annotations from there. Where it has none, the overridden member's inheritable annotations are copied into the
  overriding member, and those of its parameters into the parameters at the same position (clause, index in the
  clause), each copy with `source` naming the overridden member; the reference is then recorded only if something was
  copied.
* **Ancestors without descriptor.** A base class without descriptor contributes its inheritable class annotations as
  copies (`source` the base class), in linearisation order. "Has a descriptor" means described in this run, or a
  top-level public class whose module put `<binary name>$$Reflection.class` next to it on the dependency classpath
  (`MetadataLookup`, which reads directory entries and JAR directories). The build manifest of 9.1, which would say
  this, does not exist yet (phase 3).
* **`@notInherited`.** Annotation classes that carry `anjunar.reflection.annotation.notInherited` are never copied;
  the module index lists those its declared annotations use, so that the runtime does not pass them on either.
* **Unchanged where nothing is inherited.** The additions are encoded only where a class has them: the golden files of
  `ap0/domain`, `ap0/app` and `synth/edge` and the 1,131,969 encoded bytes of the synthetic module are unchanged, and
  so are the generated class files of the synthetic module, whose classes override nothing.

### 3.2 Format and ABI

Additions within format 2 as extension records (`x`), which a reader of format 2 skips wherever a member or index record
may stand (10.9); the version stays 2 and so does `abiVersion` **[V]** (`InheritanceCodecSuite`):

| Record | Where | Content |
|---|---|---|
| `x c sym:source idx:instance (str:name value)*` | class specification, before the first member | an annotation copied into the class |
| `x o sym*` | after a property's or method's block | the members it overrides |
| `x d sym:source idx:instance (str:name value)*` | after a member's block | an annotation copied into the member |
| `x e sym:source nat:clause nat:index idx:instance (str:name value)*` | after a method's block | an annotation copied into a parameter |
| `x n nat*` | module index, before the first entry | the module's `@notInherited` annotation classes |
| `x c nat*` | module index, after an entry | the annotation classes copied into that class, for `annotatedWith` |

The codec suite checks the round trip, that a reader without the records (the text with every `x` line removed and the
end record recomputed) reads exactly the declared model of before, that unknown sub-tags are skipped, and that misplaced
records fail with line and problem. Copied annotations get typed instances numbered after every declared one, so a
class without copies keeps its numbering. Model: `AnnotationSpec.source`, `ClassSpec.copiedAnnotations`,
`PropertySpec`/`MethodSpec.overrides` and `.copiedAnnotations`, `ParameterSpec.copiedAnnotations`,
`IndexEntry.copiedAnnotations`, `ModuleIndex` (`SpecCodec.decodeModuleIndex`); all with defaults.

### 3.3 Runtime and API

**[V]** (`m2-annotation-checks-*.txt`):

* `AnnotatedElement.declaredAnnotations` (what is written on the element) and `annotations`, now the effective view:
  for a class the declared ones, then for each base class in linearisation order (`baseTypes`, each once) its
  inheritable declared annotations, read from its descriptor if it has one and from the copies otherwise; for a member
  the declared ones, then those of each overridden member in the order of the override chain, the same way; for a
  parameter, the same by position. Constructors and their parameters: the declared ones.
* `Annotation.source` and `isInherited`. A declared occurrence names its element (a parameter's names its executable).
* `annotation[A]` is the nearest occurrence, `annotationsOf[A]` every occurrence nearest first, `findAnnotation` and
  `isAnnotated` work on the effective view. Typed instances of inherited occurrences come from the declaring class's
  metadata, those of copies from the inheriting class's.
* `ClassRegistry.annotatedWith[A]` matches the effective class annotations; it is computed from the module indexes
  alone on the first query (declared, copied and the inheritable declared annotations of described base classes), so no
  specification is decoded. `declaredAnnotatedWith[A]` is the former index.
* Effective views are assembled on first use and published through volatile fields; no `lazy val` (7.7, 13.1). Two
  threads may assemble the same view; the results are equal.
* `anjunar.reflection.annotation.notInherited` is new; `SymbolIds.owner` (runtime) finds the owner of an override
  reference.

**Conformance** (`ap0/annotations/{base,lib,app,checks}`; `ap0AnnChecks/annotationChecks`), twelve checks, identical
lines on the JVM and in the native image **[V]**: (1) a class whose linearisation has a diamond (`Root` once), a trait
without descriptor (copied) and `@notInherited` on an abstract class; (2) a described ancestor in the same module and a
trait's own chain; (3) a method's override chain across the diamond, the renamed parameter `z` getting `r`, `l` and `x`
by position; (4) the same one level down; (5) overloads, each with its own chain; (6) a `val` that overrides a `def`,
and `@notInherited` on a member; (7) two parameter lists, a generic trait with a `using` clause, a generic method;
(8) a member and parameter of an ancestor without descriptor; (9) repeated annotations in source order, nearest and
nearest-first queries, typed instances of inherited and copied occurrences; (10) a case-class constructor parameter as a
property site, the accessor overriding a trait `def`; (11) `annotatedWith` and `declaredAnnotatedWith`, including a
class that inherits only from an ancestor without descriptor; (12) provenance for all 77 annotated elements of the 14
classes. Golden oracles `ap0/annotations/base-metadata` and `app-metadata` pin the generated code and decoded model.

**The rest of the build** **[V]** (`m2-verify-summary.txt`, `m2-diff-against-m1.txt`): every static check passes on a
snapshot of `4015dad`. The registry dump now prints `source` and `inherited` per annotation and one
`declaredAnnotatedWith` query per annotation class; without those two additions the dumps of the fixture and of the
synthetic module (JVM and native) equal milestone 1's, and no annotation there is inherited. Conformance, calls and
corpus lines are identical. 14.3: every scenario as before (`m2-incremental-summary.txt`).

## 4. Q-20: does a dependent module follow an annotation change on an ancestor in another module?

**Yes, in an sbt build with the plugin, for both kinds of ancestor** **[V]** (`m2-annotations-incremental-summary.txt`,
`m2-q20-*.txt`; `scripts/verify-annotations-incremental.ps1`, fresh action cache, each step a state never built
before, each compared with a clean build of the four modules):

| Step | Edit | Generators | Effective view after the incremental build | Incremental = clean |
|---|---|---|---|---|
| a1 | an argument on `Root.m` (described, module `base`) | base wrote 1 file; app ran and wrote nothing | follows (read from `Root`'s descriptor) | yes |
| a2 | a second class annotation on `Root` | base wrote 2; app nothing | follows | yes |
| b1 | arguments on `Audited` and `Audited.audit(who)` (no descriptor, module `lib` without plugin) | app wrote 3 (C, D, PlainAudited) | follows (copies regenerated) | yes |
| b2 | a second annotation on `Audited.audit` | app wrote 3 | follows | yes |
| b3 | the class annotation removed from `Audited` | app wrote 4 (with the module: the index's copied entry) | follows; `annotatedWith` drops `PlainAudited` | yes |

**Why**, from the logs: the generator task's cache key contains the content hashes of the module's dependency
classpath (`reflectionDependencyClasspath`, 12.1), so every change of an upstream JAR runs the dependent module's
generator again, whatever Zinc decides; Zinc additionally recompiled the dependent source file in every step
(`ap0AnnApp/classes: 1`). A described ancestor needs no regeneration at all: the dependent module holds a reference,
the runtime reads the ancestor's descriptor.

**Where a copy can still go stale** (R23) **[A]**: when the class path at run time has another version of the ancestor
than the one the dependent module was generated against, for example a library upgraded by dependency eviction in an
application that consumes an already published module; and in builds that skip the generator (R12). The run time cannot
detect this: the ancestor has no descriptor, and reading its annotations would need the class-file reading ADR-007
forbids. **No mitigation was implemented**, because the scenario Q-20 names does not go stale. *My recommendation*: in
phase 3, record in the build manifest (9.2) a hash of each ancestor's copied annotations, and let a downstream
generator that sees the ancestor on its own classpath compare it and warn; keep copies across modules, since forbidding
them would drop the annotations of every library trait.

## 5. Milestone 3: private access

### 5.1 What the class author writes

```scala
final class OrderRecord private () derives PrivateAccess:     // the lazy given derived$PrivateAccess in the companion
  private var id: Long = 0L
  ...

object Box:                                                    // a generic class, or an author who prefers a val
  val access: PrivateAccess[Box[Any]] = PrivateAccess.derived  // the class applied to the upper bounds
```

`derives` compiles to a lazy given whose initialiser uses `VarHandle` and `MethodHandles.lookup()` (`docs/ap0r/q10-private-
access.md` 3) **[D]**. That is compiler output in the author's companion, which ADR-027 accepts. The forbidden-API scan
covers framework and generated classes, not the author's companion, so it does not flag it; it now also scans the
macro's own expansions (the anonymous classes `Vault$$anon$1`, `OrderRecord$$anon$2`, `Box$$anon$3`) as generated
code: no `invokedynamic`, no forbidden reference **[V]** (`m3-forbidden-api-scan.txt`). The `val` form avoids the lazy
val; the Scaladoc of `PrivateAccess` documents both.

### 5.2 API, macro and the shared index function

**[V]** (`PrivateAccessSuite`, `reflection-api`):

* `anjunar.reflection.PrivateAccess[T]`: `layout`, and `construct`, `get`, `set`, `invoke` on `AnyRef` targets
  returning `Any`, as `ClassMetadata` since `docs/phase1/spi-finalisation.md` milestone 3, so the expansion has no
  bridges; `PrivateAccess.derived[T]` (the macro) and `PrivateAccess.checked[T](accessor, "<layout>")` (the
  compile-time check, expands to `accessor`).
* `anjunar.reflection.internal.quoted.PrivateLayout`: the spike's strict rule unchanged (private or protected, declared
  by the class, not a plain constructor parameter, the flag `Local` ignored otherwise), three index spaces in the order
  of `Symbol.declarations`, `notInvocable`, `render`. The macro runs it at expansion, the generator on TASTy, the
  `checked` macro in the second pass.
* `PrivateAccessMacro` from the spike, adapted: `AnyRef` targets cast once per method (`ValDef.let`), the error texts
  name the `val` form. Refusals tested: outside the companion, for a trait.

### 5.3 Generator, SPI and runtime

**[V]** (commit `bcbd2f3`; `ap0/ext-metadata`):

* The generator looks in the companion for a public `val`, `given` or parameterless `def` whose type has the base type
  `PrivateAccess[C]`, `C` the class applied to the upper bounds of its type parameters; the name is read from TASTy
  (`derived$PrivateAccess`, `access`, ...). A polymorphic given (`derives` on a generic class), an accessor of another
  type argument, or a second accessor is reported as R108 and private members stay undescribed.
* With an accessor, the private and protected members `PrivateLayout` selects are described like public ones, in
  declaration order with ordinary dispatch indices, with their visibility and the accessor's own reasons for members it
  does not invoke (inline, by-name, repeated, F-bounded). The generated class gets
  `private val access = PrivateAccess.checked[C](<companion>.<accessor>, "<layout>")`, `accessorLayout = access.layout`,
  and delegating cases `access.get(j, t)` with `j` from `PrivateLayout`.
* SPI: `ClassMetadata.accessorLayout: String = null` (new member with a default). Format: `x a str:layout` (class) and
  `x v private|protected` (member), within format 2.
* **ABI 3, only where needed.** A runtime of ABI 2 would skip both records, take private members for public ones and
  dispatch them without comparing the layout. A module that contains a class with an accessor therefore declares ABI 3,
  which such a runtime rejects at start-up with the ABI message (5.4); every other module still declares ABI 2, its
  generated code unchanged byte for byte (all golden files but the new `ap0/ext-metadata`). The runtime accepts ABI 2
  to 3. `Abi.Version` is 3, `Abi.WithoutPrivateAccess` 2.
* Runtime: on first decoding of a specification with a layout, `metadata.accessorLayout` must equal it; otherwise a
  `MetadataAbiException` names the class, the module and both layouts, on every operation of that class
  (`PrivateAccessLayoutSuite`). `Member.visibility` (`enum Visibility { Public, Protected, Private }`).

### 5.4 Conformance

`ap0ExtApp/extChecks` (JVM and native image built with `--exact-reachability-metadata` and no metadata file; identical
lines) **[V]** (`m3-ext-checks-*.txt`):

| Check | Result |
|---|---|
| private primary constructor and private `var` (Vault) | `"s3cr3t" -> "changed"`; summary `"alice:7:7"` |
| private secondary constructor | `"nobody:6:7"` |
| private method, protected member | `"open-bobopen-bob"`, `"o"` |
| visibility | constructors, `secret`, `created`, `reveal` `Private`; `hint` `Protected`; `owner`, `summary` `Public` |
| generic class, `val` form (Box[Any]) | private constructor, `swap` returns `"first"`, `value` written, `Private`, writable |
| private `val` read, never written | `7`, not writable, `set` raises `ReadOnlyPropertyException` |
| scenario (a), 1,000 rows | sum of amounts 249750.0, as before |
| **scenario (b)**, 1,000 rows through the private constructor and four private `var`s | **sum of unpaid totals 166333.5**, `version` read-only: the prototype's and the spike's result **[D]** (`docs/ap0r/q10-private-access.md` 1) |

The opaque, F-bounded, higher-kinded and top-level rows stay `[refused]`, as in milestone 1.

### 5.5 A private member changes

`scripts/verify-private-incremental.ps1` (fresh action cache, `ext.OrderRecord`) **[V]**
(`m3-private-incremental-summary.txt`, `m3-pa-*.txt`; rerun with p1 corrected: `m3b-*.txt`):

| Step | What | Result |
|---|---|---|
| p1 | rename `private var customer` to `client` (the spike's edit A) | the generator rewrote `OrderRecord$$Reflection` (1 file) and the second pass recompiled it; the metadata now describes `p1 private client`; the checks, which look `customer` up by name, report it as not described; incremental = clean |
| p2 | insert `private var archived` after `paid` (the spike's edit D, which read a wrong value without a check) | regenerated and recompiled; scenario (b) gives 166333.5 and `version` read-only, as before; incremental = clean |
| s1 | stale pair at run time: the classes of p2, the baseline's `OrderRecord$$Reflection.class` first on the class path | the one OrderRecord check fails with `MetadataAbiException: stale private accessor for ext.OrderRecord (module 'com_anjunar_ap0_ext'): the generated metadata expects the layout [… p4 private version …], the accessor in the companion was expanded for [… p4 private archived … p5 private version …]; compile the module`; no value returned |
| s2 | stale pair at compile time: the baseline's generated source compiled (scala-cli 1.16.0, Scala 3.9.0) against the classes of p2 | compilation fails in `PrivateAccess.checked`: "stale generated metadata for ext.OrderRecord: the generator recorded the private layout [...] but the class as compiled now has [...]" |

**Why the build does not go stale here, unlike the spike**: Zinc does not recompile the generated class for a private
change (the spike's finding **[D]**), but the generator reads TASTy, which changes with every private member, so its
cached task runs again and rewrites the generated source, and the second pass compiles the new text. The two checks
cover what bypasses the generator (an IDE build, R12; a mixed class path).

The first run of p1 (`bcbd2f3`) counted the "not described" line as a failure; the script expected the old name. The
corrected script (`08f2c4e`) checks the regenerated metadata instead; both runs and their files are in the evidence.

## 6. What changed, in summary

| Contract | Change | Compatibility |
|---|---|---|
| Public API | `AnnotatedElement.declaredAnnotations`; `annotations` effective; `Annotation.source`, `isInherited`; `ClassRegistry.declaredAnnotatedWith`; `annotatedWith` effective; `@notInherited`; `PrivateAccess`; `Member.visibility`, `Visibility`; `ModuleInfo` without `backend` | source-compatible for callers except the removed `backend`; `annotations` changes meaning as ADR-025 decides |
| SPI | removed `MetadataModuleSource`, `MetadataModule.backend`; added `ClassMetadata.accessorLayout`; model additions with defaults; `SpecCodec.decodeModuleIndex` | generated code of `master` runs unchanged (it overrides none of the removed or added members) **[A]**, not run in this work |
| Format | extension records `x a c d e o v` (class) and `x c n` (index) | version 2; a reader without them skips them |
| ABI | `abiVersion` 3 for modules with a private accessor, 2 otherwise; runtime range 2 to 3 | ABI 2 runtimes reject ABI 3 modules at start-up |

## 7. Measurements against the budgets of 14.4

**Method** (`docs/phase1/abi2.md` 6) **[V]** (`measure-*-summary.txt`, `measure-*-class-file-sizes.txt`,
`measure-*-load.txt`): `scripts/measure-phase1.ps1 -Parts clean,edit,static,native` on detached snapshots of `master`
(`591cabe`), milestone 2 (`4015dad`) and milestone 3 (`bcbd2f3`), one after the other between 22:25 and 22:51, each
with a freshly started sbt server and a private, empty action cache; one discarded cold clean build, then five clean
builds and five edits of `C0500`, each a state never built before; medians, ranges in the evidence. Then
`scripts/ClassFileSizes.java` over the 1,112 generated metadata classes. Nothing else of this work compiled meanwhile;
the idle sbt servers of another project and earlier sessions (24 JVM and tool processes) stayed up, CPU load 0 to 17 %
at the start and end of each part.

| Measure (synthetic module, 1,112 classes) | Budget | `master` | milestone 2 | milestone 3 |
|---|---|---|---|---|
| Generated source per class | ≤ 60 lines | 49.7 | 49.7 | 49.7 |
| Generated class file per class (module class excluded / included) | ≤ 3 KB | 4,345 / 4,478 B | 4,345 / 4,478 B | 4,345 / 4,478 B |
| Clean build: (generator task + second pass) / plain compilation | ≤ 2 | 2.29 | 2.25 | 2.21 |
| … with the generator's own time instead of its sbt task | — | 1.63 | 1.56 | 1.59 |
| Second pass, clean build | — | 19.2 s | 18.8 s | 19.8 s |
| Edit of one class: generator + second pass | ≤ 4 s | 2.39 s | 2.36 s | 2.39 s |
| Native executable growth per described class | ≤ 12 KB | 11,953 B | 11,761 B | 11,717 B |
| JVM registry bootstrap added by the index | ≤ 30 ms | 11.4 ms | 7.2 ms | 7.2 ms |
| Native registry bootstrap (with metadata) | no regression | 1.89 ms | 1.64 ms | 1.64 ms |

**What the numbers say:**

* **The generated code of the synthetic module did not change.** Its classes override nothing, copy nothing and have no
  private accessor, so the generator emits exactly what it emitted on `master`: the class-file breakdowns of the three
  snapshots are identical byte for byte, and so are the generated sources (55,231 lines). The class-file budget stays
  missed by the 1.3 KB that `docs/phase1/spi-finalisation.md` reports, for the reasons given there **[D]**; this work
  neither causes nor reduces it. The clean-build ratio stays above 2 as on `master` (`abi2.md` 7.2: most of the
  generator task is sbt storing outputs **[D]**); the second pass and the edit cycle are unchanged within the spread of
  the runs (ranges in the evidence).
* **The native budget is met, but read the growth with care.** Executables (bytes):

  | Executable | `master` | milestone 2 | milestone 3 |
  |---|---|---|---|
  | with metadata | 27,566,080 | 27,631,616 | 27,590,656 |
  | without metadata | 14,274,560 | 14,553,088 | 14,561,280 |
  | without metadata, application reachable | 22,921,216 | 23,191,552 | 23,191,552 |

  By the method of 14.4 (with minus without, per class) the growth falls from 11,953 to 11,717 bytes, but not because
  metadata got cheaper: the new runtime code (effective views, the extension records of the codec, the layout check)
  is in every executable that contains the runtime, also the one without metadata, which grew by about 280 KB; the
  executable with metadata grew by 65,536 (M2) and 24,576 bytes (M3), 59 and 22 bytes per described class **[V]** for the
  sizes, **[A]** for the attribution (the image builder's sections are allocated in pages; M3 smaller than M2 is within
  that granularity). The margin to 12 KB is now about 0.3 KB per class, as before.
* **Classes that use the new features cost more**, measured on the fixtures, not on the synthetic module **[V]** (class
  files of the snapshots): `ann.app.C`, with nine overriding members and three copies, has a 4,382-byte metadata class;
  `ext.OrderRecord` with `derives PrivateAccess` 3,468 bytes against 1,702 without the accessor, plus the accessor's
  anonymous class (2,951 bytes), a larger companion (2,353 against 1,293) and a larger class (2,546 against 1,293, the
  members the accessor uses become public under mangled names); `ext.Vault` 3,471 against 1,479, accessor 2,547. So an
  opted-in class adds about 5 to 6 KB of class files. Their native cost was not measured.

**Proposal** *(mine)*: keep the budgets; measure native growth on a variant of the synthetic module in which a share of
the classes override annotated members and derive `PrivateAccess`, before phase 6 decides the default scope (Q-2),
since the native margin is 0.3 KB per class.

## 8. Deviations from the architecture document, with proposed corrections

| # | Section | Document | This work | Proposed correction |
|---|---|---|---|---|
| D1 | 8.7 | annotations of ancestors without descriptor are copied "into the first described subclass" | copied into every described class whose linearisation or override chain contains the ancestor, so each descriptor assembles its view alone; a copy per described subclass | say "into every described class that inherits them"; cost: one copy per class, only for annotated ancestors without descriptor |
| D2 | 8.4, 8.1 | `Annotation.site`; property sites recorded | the sites are united but not recorded; `site`, `data`, `metaAnnotations`, `metaAnnotatedWith` are not part of the API yet; setter override chains are not followed (annotations written on a trait `var` sit on its getter) | keep as phase 2 work; add "setter chains" to 8.7's property row or drop it |
| D3 | 7.3 | `Member.isAccessible`, `ClassDescriptor.visibility` | `Member.visibility` only; every described member is accessible, since non-public ones are described only with an accessor | describe `isAccessible` as `true` for every described member, or drop it |
| D4 | 5.4, 10.1 | changes additive within ABI 2 | ABI 3, only for modules that need the private-access contract; `ClassMetadata.accessorLayout`; the generated class of such a class holds one field | record ABI 3 and the content-dependent version in 5.4 and 10.1; amend "no state" for generated classes |
| D5 | 5.3 | packages list `@notInherited`, not `PrivateAccess` | `anjunar.reflection.PrivateAccess` (public), `internal.quoted.PrivateLayout` and the macro (compile time) | add both |
| D6 | 9.1, 9.2 | the generator recognises described dependencies by their build manifest | by a generated `$$Reflection` class on the dependency classpath; no manifest yet | phase 3 replaces this with the manifest |
| D7 | 10.6, ADR-027 | private members get "ordinary dispatch indices" | in declaration order, interleaved with public members: adding a private member shifts the indices of later public ones of an opted-in class, which the layout check and regeneration cover | state the order |
| D8 | 12.5 | diagnostic codes | R106 and R107 freed with the dynamic backend; R108 "unusable private accessor" new | list R108 |
| D9 | 13.1 rule 6 | singletons not touched at registry initialisation | unchanged; the companion of an opted-in class is initialised when its metadata class is instantiated, on first member access (as ADR-027 expects) | none |

## 9. Open issues

1. **Linux and CI.** Nothing of this work ran on GitHub or Linux. The two new PowerShell steps
   (`verify-annotations-incremental.ps1`, `verify-private-incremental.ps1`, `shell: pwsh`) were written and run on
   Windows only; the version tag `VirtusLab/scala-cli-setup@v1` was not checked. `scripts/verify-incremental.ps1` (14.3)
   is still not in CI.
2. **Q-20, residual** (section 4): a copy in a published module can go stale against a different version of a library
   at run time; the run time cannot see it. Proposal for phase 3: hashes of copied annotations in the build manifest,
   compared by downstream generators.
3. **Effective annotations, not built:** `Annotation.site`, `data`, `metaAnnotations`, `metaAnnotatedWith`; setter
   override chains; annotations of type parameters (`TypeParameter` is no `AnnotatedElement` yet). A member that
   overrides a protected or otherwise undescribed member of a described ancestor gets copies instead of a reference.
4. **Private access, not reached** (16.6, ADR-027): private members of a superclass (a subclass descriptor could delegate
   to the ancestor's accessor; not designed), constructor parameters without `val`/`var`, `private[pkg]` members.
   Private methods with F-bounded or higher-kinded type parameters, by-name or repeated parameters stay not invocable,
   as public ones. A value-class target is boxed again for a delegated case (the generated code passes the cast target).
5. **Compatibility runs not done:** classes generated by `master` (ABI 2) on this runtime, and an ABI 3 module on an
   ABI 2 runtime (rejected by design), were not run **[A]**.
6. **Index order of an opted-in class** (D7): adding a private member renumbers the later public members of that class.
   Regeneration and the layout check cover it (section 5.5); a consumer that kept indices across builds would not be.
7. **Loader race** (commit `4015dad`): the generator's class-loader cache copied the same JARs from parallel tasks; on
   Windows the second move failed with `AccessDeniedException` once two more generating modules existed. Copies are
   now serialised; a pre-existing defect of `project/ReflectionPlugin.scala`, not of this work's code.
8. **Measurements** ran on a machine shared with other projects' sbt servers; the load files record what ran (section 7).

## 10. Commits, evidence, reproduction

| Commit | Content |
|---|---|
| `3af55d6` | Milestone 1: the dynamic backend removed (ADR-026); `scripts/verify-static.ps1` |
| `3424cae` | Milestone 2: effective annotations (ADR-025, 8.7); fixture `ap0/annotations`, codec suite, scenario script |
| `4015dad` | Milestone 2, correction: the generator's loader copies serialised; a variable clash in the scenario script |
| `bcbd2f3` | Milestone 3: private access (ADR-027); corpus checks, oracle `ap0/ext-metadata`, scenario script |
| the commit that adds this report | diagnostic code R108 (was R106), Scaladoc of `ClassMetadata`; this report and its evidence |

**Method.** Each milestone was verified on a detached snapshot worktree of its commit in the session's scratch directory,
with a freshly started sbt server and a private, empty action cache, so that work in the checkout could not touch a
running build; one sbt server and one native build at a time. Native images: `-J-Xmx8g --exact-reachability-metadata
-H:+ReportExceptionStackTraces`, no metadata file.

**Reproduce** (PowerShell, project root; the thin client does not start from Git Bash on this machine):

```powershell
scripts/verify-static.ps1 -Evidence <dir> -FreshCache [-Root <snapshot>] [-Compare <earlier run>]
scripts/verify-incremental.ps1 -FreshCache -Evidence <dir>
scripts/verify-annotations-incremental.ps1 -Evidence <dir>
scripts/verify-private-incremental.ps1 -Evidence <dir>
scripts/measure-phase1.ps1 -Tag <tag> -Root <snapshot> -Parts clean,edit,static,native -Evidence <dir>
java scripts/ClassFileSizes.java target/out/jvm/scala-3.9.0/ap0-synthetic/reflect-classes/synth
sbt --client "ap0AnnChecks/annotationChecks; ap0ExtApp/extChecks; ap0GoldenTest; reflectionApi/test; reflectionRuntime/test"
```
