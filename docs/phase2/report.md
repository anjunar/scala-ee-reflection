# Phase 2: the annotation model and Java classes as described types

| | |
|---|---|
| Date | 2026-12-02 |
| Scope | Phase 2 of `docs/ARCHITECTURE.md` (18, 19): annotation sites and structural data (8.1, 8.4), arguments, defaults, nested, repeated and meta-annotations (8.5, 8.6), `@reflect` annotation classes (8.2), Java annotations in the report (ADR-022), Java classes, interfaces, enums and records as described types (7.4) |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the Next axis), scala-cli for the TASTy experiments |
| Branch | `claude/phase2-2d6400`, cut from `master` at `00a4d67`; commits in section 15 |
| Status | Milestones 1 to 5 done and verified on Windows, on the JVM and in a native image, with Scala 3.9.0 and 3.10.1; every existing check and scenario passes as on `master`; the budgets of 14.4 are met on sizes and bootstrap, the edit-cycle time could not be judged on the loaded machine (9.2). CI steps written, not run (not pushed). `master` has not moved since `00a4d67`, so no merge was needed. **Addendum (section 17):** after the merge, CI's corpus run found annotations the generated code could not construct (`@specialized` on type parameters); fixed in `1e49e68` |

Marks: **[V]** verified in this work, with the evidence file named (in [`evidence/`](evidence/), `README.txt` lists
every file); **[D]** taken from documentation or an earlier report of this repository (named); **[A]** assumed or
inferred. `docs/ARCHITECTURE.md`, the earlier reports and evidence under `docs/` and `spikes/**` were not changed;
nothing was pushed or merged into `master`; `publishLocal` was not run.

## 1. Result: the phase-2 criteria of section 19 and the requirements of every phase

| Criterion (19, phase 2) | Result | Evidence |
|---|---|---|
| Scala annotations: all sites of 8.1; all argument forms of 8.6; defaults; nested, repeated and meta-annotations; typed instances | **Met** **[V]** on the JVM and in a native image, identical lines, with two qualifications: the site `Type` is defined and not produced (type annotations are phase 4, D2), and defaults are known for annotation classes compiled with the plugin (D4). Every argument form of 8.6 has a structural value and a typed instance; a tenth site `Constructor` was added (D1) | checks 1 to 14; `static-3.9.0-phase2-checks-*.txt`; `static-3.9.0-phase2-registry-dump-*.txt`; oracle `ap0/phase2/annotations-metadata` |
| Effective annotations as 8.7 defines them | **Met** (E-31, phase 1), unchanged **[V]**: the twelve checks of 8.7 pass with lines identical to `master`'s | `static-3.9.0-annotation-checks-*.txt` (compare in `static-3.9.0-summary.txt`) |
| An annotation class marked `@reflect` that does not extend `StaticAnnotation`, has a non-`val` parameter, or is used with an argument outside the subset of 8.6, fails the build with a diagnostic | **Met** **[V]**: R115 and R102 as errors with positions; the generator fails and writes nothing but the diagnostics | `phase2-negative.txt` |
| Java annotations on described elements are absent from the model and listed in `reflectionReport` | **Met for the generator** **[V]**: absent from the model (checks 15, 24), listed in the generator's `--report` output (and as R103); the `reflectionReport` task itself is phase 3's | checks 15 and 24; `ap0/phase2/*-metadata/model.txt` |
| An annotation argument outside the subset yields `Unevaluated`, a build warning with position, and `AnnotationInstanceUnavailable` at run time | **Met** **[V]** | check 10; R102 lines with `Subjects.scala:47:3` in the golden test |
| Java classes, interfaces, enums and records are described and invocable: constructors, methods, static members, bean properties, generic signatures | **Met** **[V]** for classes, interfaces, enums and records with record components and public fields as well; limits: F-bounded generic methods not invocable (as for Scala), parameter names of generic Java methods lost by the class-file reader (D10), a module without Scala source not described but reported (D11) | checks 16 to 24; oracle `ap0/phase2/java-metadata`; `phase2-negative.txt` |
| `annotatedWith`, `declaredAnnotatedWith` and `metaAnnotatedWith` return the expected classes | **Met** **[V]**: `metaAnnotatedWith` direct, transitive, through a cycle and through an annotation class without descriptor; the other two unchanged | check 14; `metaAnnotatedWith` queries in every registry dump |

| Requirement of every phase (19) | Result | Evidence |
|---|---|---|
| Conformance suite green on the JVM and in a native image | **Met on Windows** **[V]**: every static step of `verify-static.ps1` with Scala 3.9.0, plus the phase-2 checks and dumps | `static-3.9.0-summary.txt` |
| … on Linux and Windows | **Open**: the CI steps are written (section 14) and not run; nothing was pushed | — |
| … for Scala 3.9 LTS and the current Next release | **Met on Windows for the static checks** **[V]**: `verify-static.ps1 -ScalaVersion 3.10.1` passes every step, with the phase-2 checks (24 of 24, JVM and native) and dumps; the phase-2 golden test against the 3.9.0 oracles is byte-identical, the negative check and the scan pass; the JVM result lines and the registry dumps of the fixtures and the phase-2 modules equal those of 3.9.0. The incremental scenarios with 3.10.1 remain open, as for phase 1 | `static-3.10.1-*.txt` |
| No new forbidden-API finding | **Met** **[V]**: the scans of framework, fixtures and the phase-2 generated classes report 0 violations; no `invokedynamic` in generated code | `static-3.9.0-forbidden-api-scan*.txt`, `phase2-forbidden-api-scan.txt` |
| Every unsupported construct introduced by the phase covered by a negative test | **Met** **[V]**: arguments outside the subset (check 10, negative check), malformed `@reflect` classes (negative check), a default outside the subset (check 7), Java: an F-bounded method (check 17), package-private classes, annotation interfaces, inner classes (check 16), a module without Scala source (negative check) | as named |
| Every existing check keeps passing (brief), with `-Batch` where scripts offer it | **Met** **[V]**: every static step (above); incremental scenarios 23 of 24 with the known `s4b` (R20), as on `master`; effective annotations across modules 5 of 5; private access and stale pairs 4 of 4; ABI compatibility every check | `scenarios-*.txt` |
| Budgets of 14.4 (brief) | **Met** for every size budget and both bootstraps **[V]**: 49.7 lines and 4,398 bytes per class, 387 (synthetic) and 409 (realistic) bytes of native metadata per member, 10.6 ms JVM and 1.74 ms native bootstrap; the clean-build ratio met in the median (1.72; master 1.58 under the same load); the edit cycle not judgeable on the loaded machine (6.1 s for master and branch alike, phase 1b 2.45 s) | section 9 |

## 2. What the compiler front-end provides (experiments)

Before building, the TASTy facts the milestones depend on were established with scala-cli and the TASTy inspector of
Scala 3.9.0 on a scratch fixture (`evidence/tasty-experiments.txt`) **[V]**:

| Question | Finding |
|---|---|
| Where does an annotation on a constructor `val` sit, with and without Scala's target meta-annotations? | Without a target, and with `@param` or `@beanGetter`, on the constructor parameter's symbol (E-2 holds); with `@field`, `@getter` or `@field @getter` on the field/getter symbol of the `val` (one symbol in Scala 3); with `@setter` on a constructor `var`, on the setter `f_=`. A plain parameter's annotation stays on the parameter |
| … on a body `val`, `var`, `lazy val` | On the `val`'s symbol, also with `@field` and `@getter`; with `@setter` on a `var` on its setter |
| Are the targets recoverable from TASTy (A-8)? | Yes: the annotation tree is `new (C @field @getter)(...)`; the type tree of `New` is `Annotated(Annotated(C, field), getter)`, while `Annotation.tpe` is `C` alone. **A-8 holds** |
| Annotations of type parameters | On the type parameter's symbol, for classes and methods |
| Out-of-order named arguments of a nested annotation | `Block(ValDef(level$1, Level.High), ValDef(name$1, Entity.$lessinit$greater$default$3)) Apply(New(Entity), NamedArg(weight, 3), NamedArg(level, level$1), name$1)` (docs/ap0r/prestudy.md 8, item 4, confirmed). Out-of-order named arguments of a top-level annotation arrive reordered, without a block |
| Arrays and varargs | Varargs `Typed(Repeated(...))`; `Array(1, 2, 3)` is `Array.apply(1, Typed(Repeated(2, 3)))` for primitives, `Array.apply[T](Typed(Repeated(...)))(ClassTag)` otherwise; `Array.empty[T]` |
| Enum cases and objects | `Select(Ident(Level), High)`: a term flagged `Case`, `Enum` and `JavaStatic`, owner the companion module class; Java enum constants `JavaDefined`, `Enum` and `JavaStatic`; an object is a term flagged `Module` |
| A reference to `final val Max = 10` | Arrives as `Select(Limits, Max)`, not folded, but its type is the constant type: read as a literal (8.6 holds) |
| Default getters of annotation classes | Their bodies are available for classes of the same inspector run; for classes from the class path, `DefDef.rhs` is empty (`scala.deprecated`): defaults of annotation classes from other modules are known only from those modules |
| Meta-annotations of library annotation classes | Readable with their arguments from the class path (`scala.deprecated` carries `@getter @setter @beanGetter @beanSetter @field @deprecatedInheritance(...)`); without positions, so in reverse order, which the extractor's fallback turns back into source order |
| Java classes | With the class directory on the inspector's class path, `Symbol.requiredClass("p.C")` gives the class-file reader's symbol: flags `JavaDefined`, `Trait` for interfaces, `Enum`, members with `memberType`, parameter names from `MethodParameters` (javac `-parameters`) except for generic methods, where the reader gives `x$0`; static members and static nested classes are members of the companion's module class, flagged `JavaStatic`; a record extends `java.lang.Record` and has its accessors and canonical constructor; Java annotations appear as annotations, and the reader adds Scala ones for some class-file attributes (`scala.deprecated` next to `java.lang.Deprecated`, `scala.transient` for the varargs flag of a method) |

## 3. Milestone 1: annotation sites and structural data (8.1, 8.4)

**Built** **[V]** (`24ad2cb`; checks 1 to 5, `phase2-checks-*.txt`):

* **API** (`scala-ee-reflection-api`): `Annotation.data: AnnotationData` (the structural part: type, explicit names in
  constructor order, values), `Annotation.site: AnnotationSite`, `Annotation.targets: Seq[SymbolId]` (the declared target
  meta-annotations, A-8), `enum AnnotationSite { Class, Constructor, ConstructorParameter, Field, Getter, Setter, Method,
  Parameter, Type, TypeParameter }`; `TypeParameter` is an `AnnotatedElement` (declared = effective: no override relation).
* **Sites**, decided by the symbol an occurrence sits on and its targets: a class annotation is `Class`, a constructor's
  `Constructor`, a constructor parameter's `ConstructorParameter`, a method's `Method`, a method parameter's `Parameter`, a
  type parameter's `TypeParameter`. A property unites its sites (8.4): an occurrence on the `val`'s own symbol is `Field`
  for a `val`, `var` or `lazy val` with storage and `Getter` otherwise, unless a target says `@field`, `@getter`,
  `@setter` or `@param`; one taken from the constructor parameter is `ConstructorParameter`; one from a setter `Setter`.
  `Field.declaredAnnotations` are now exactly the occurrences whose site is `Field`: a `@(Tag @getter) val` no longer
  counts for its field, as it did in phase 1b, where every occurrence on the `val`'s symbol did.
* **Format** (format 2, extension records): sites are derived where the place says them; for a property the decoder
  applies a rule (`Field` if the field carries the position, else `ConstructorParameter` if the property is a constructor
  parameter's `val`/`var`, else `Getter`) and `x s` states the sites of a property where they differ. Targets are `x t`
  (class or member) and `x q` (a parameter); type-parameter annotations `x g`. Copied annotations (8.7) have the site of
  the kind of element they were copied into and no targets.
* **Report** (`--report`): every annotation line gains ` site <S>` and, where present, ` targets [...]`; type-parameter
  annotations, defaults and carried meta-annotations are printed.

## 4. Milestone 2: arguments, defaults, nested, repeated and meta-annotations (8.5, 8.6)

**Built** **[V]** (`24ad2cb`; checks 5 to 15):

* **Every argument form of 8.6**: literals of every width and constants (also an unfolded reference to a `final val`);
  `classOf`; Scala enum cases and Java enum constants as `EnumCase(enum class, case)`; stable objects as
  `EnumCase(object, its name)`, the object's `SymbolId` ending in `.` (section 8, D3); arrays (`Array(...)`, typed,
  primitive, empty) and varargs as `Arr`; nested annotations as `Nested(AnnotationData)` with their explicit arguments,
  positional, named, through `apply`, inside arrays, and in the block form of out-of-order named arguments, which the
  extractor resolves through the block's `val`s (default-getter references in those `val`s are omitted arguments).
* **Defaults**: `Annotation.values` holds the explicit arguments and the defaults the build could read; `isExplicit`
  tells them apart. The defaults are read from the default getters' bodies (`$lessinit$greater$default$N`) of annotation
  classes the module compiles, recorded once on the annotation class's own primary constructor
  (`ParameterSpec.defaultValue`, `x w`), and merged by the runtime from the annotation class's descriptor on first use
  of `values`. A default outside the subset (`= Limits.NotConstant`) is not known: the name is absent from `values`,
  and the typed instance gets the compiler's default (check 7).
* **Unevaluated**: an argument outside the subset is `Unevaluated(source)`, reported as R102 with the position of the
  annotation tree (`Subjects.scala:47:3`), and the occurrence has no typed instance: `annotation[A]` throws
  `AnnotationInstanceUnavailable`, `findAnnotation` and `isAnnotated` work (check 10).
* **Typed instances for every supported form**: the generated `annotationInstance` writes `new A(name = value, ...)` with
  the explicit arguments, enum cases and objects by path, arrays as `Array(...)` (compiled to `anewarray`/`newarray`,
  no `ClassTag`, checked with `javap`), varargs as `name = Seq(...)*`, nested annotations as nested `new` (check 11).
* **Meta-annotations (8.5)**: `Annotation.metaAnnotations` are the annotations on the annotation class, with site
  `Class`, `source` the annotation class and typed instances. For an annotation class with a descriptor they are its
  declared class annotations (stored once, in its own specification). For one without (a library compiled without the
  plugin, the Scala standard library), the generator stores them once per module that uses it: in the specification of
  the first class by slot that uses it, directly or through the closure (`ClassSpec.carriedMetaAnnotations`, `x k`, with
  typed instances numbered after every other annotation), and the module index names the carrier and the meta-annotation
  classes (`x m`). The closure is transitive and visits every annotation class once, so cycles end (`CycleA`/`CycleB`).
  Java annotation classes are not modelled (ADR-022).
* **`registry.metaAnnotatedWith[A]`** (9.4): the classes whose effective class annotations contain `A` or an annotation
  class that is annotated with `A`, transitively; from the module indexes alone (index entries of described annotation
  classes, `x m` entries), no specification decoded; deterministic slot order (check 14).
* **Repeated annotations**: unchanged from 8.7: every occurrence in source order (check 5).

## 5. Milestone 3: `@reflect` annotation classes (8.2)

**Built** **[V]** (`24ad2cb`; `phase2-negative.txt`): `com.anjunar.scalaee.reflection.annotation.reflect` (in the API).
For an annotation class marked `@reflect` that the module compiles, the generator reports R115 (error) when it does not
extend `StaticAnnotation` or when a parameter of its primary constructor is not a public `val` (a plain parameter, a
`var`), each with its position; at every use, in any module, an argument outside the subset of 8.6 is R102 as an error
instead of a warning. An error fails the generator after the diagnostics are written; nothing else is written, and the
build fails with the error lines (`Generator.failOnErrors`). The negative check runs the generator on a fixture with
four violations and one lenient use and expects exactly these: three R115 errors, one R102 error, one R102 warning, no
error for the valid use, no generated source.

## 6. Milestone 4: Java annotations in the report (ADR-022)

**Built** **[V]** (`24ad2cb`, `61a2272`; `ap0/phase2/*-metadata/model.txt`): Java annotations on described elements stay
out of the model (check 15: `@java.lang.Deprecated` on a Scala member is absent, a Scala annotation next to it present;
check 24: nothing on Java classes). The generator lists every one it sees, as before as R103 (info) and now also at the end
of its `--report` output (`java annotations (not modelled, ADR-022): n`, then element, annotation class and position),
which phase 3's `reflectionReport` can show. On Java classes the class-file reader's own Scala annotations
(`scala.deprecated`, `scala.transient` for the varargs flag) are not listed and not modelled. Java parameter annotations
cannot be listed: the compiler does not read them (E-4, E-8).

## 7. Milestone 5: Java classes as described types (7.4)

**How the generator finds them** (9.1, decided here) **[V]**: the generator walks the class directory, as it already
does for `.tasty` files, and takes every top-level class file `p/Name.class` (no `$` in `Name`, not `module-info` or
`package-info`) that has no `p/Name.tasty`: javac's output. It reads no class file itself: the TASTy inspector's
class-file reader gives each class's symbol through `Symbol.requiredClass`, and public static nested classes are found
among the members of the companion that holds the class's statics. Package-private classes are not described; a Java
annotation interface is reported (R116) and not described; an inner (non-static) class is reported as R104, as for Scala.

**What is described** **[V]** (`61a2272`; checks 16 to 24, `ap0/phase2/java-metadata/model.txt`):

| Java form | Descriptor |
|---|---|
| class, interface, enum, record | kind `JavaClass`, `JavaInterface`, `JavaEnum`, `JavaRecord`; modifiers abstract (also every interface) and final; type parameters with bounds (Java's `Object` bound as `java.lang.Object`); parents and base types as for Scala |
| public constructors | Invocable; those of an abstract class described and not invocable; none for an interface. For a record the canonical constructor (the one whose parameters are its accessors' names and types) is `primary` |
| public instance methods | Invocable through the generated dispatcher, overloads (declaration order), varargs (one `Seq`), generic methods at their upper bounds, wildcards in signatures; F-bounded ones described and not invocable (R101), as for Scala |
| Java bean properties | `getX()` and `isX()` (boolean) as properties of kind `JavaBean` named as `java.beans.Introspector` does (`getURL` → `URL`), writable with a matching `setX(v)`; the accessors are not listed as methods, as for Scala properties |
| record components | Properties of kind `JavaRecordComponent`, read-only, with `constructorParameter` the canonical constructor's parameter; javac's `equals`, `hashCode` and `toString` of a record are left out, as a case class's |
| public fields | Properties of kind `JavaField` (writable unless `final`; a constant's type widened) with a `Field` (`isMutable`, `isStatic`) |
| static members | On a synthetic companion of kind `Object` (`p/C.`, binary name `p.C$`, run-time class the Java class, `x j`): static fields as `JavaField` properties (constants read-only), static methods; reached in generated code through the class's path (`_root_.p.C.util(...)`); its `instance` is a runtime marker and its members accept any non-null target |
| enum constants | The enum descriptor's `cases` and `valueOf`; `ofInstance` of a constant gives the enum |
| Java annotations | Not modelled; listed (section 6) |

A Java class extending a described Java class, and a Scala class extending one, inherit its members through the runtime
as for Scala bases (check 23).

**Format and runtime**: the derived storage rule of phase 1b now also gives a `JavaField` property a field; `x j` marks
the statics companion; the runtime creates enum descriptors for `JavaEnum`, hands out the marker as the statics
companion's instance and accepts any target for its members.

## 8. SPI, format and ABI

**Additive only; the dispatch contract is untouched** **[V]**:

| Layer | Change | Compatibility |
|---|---|---|
| Generated-code SPI (`MetadataModule`, `ClassMetadata`, `ModuleList`, `ByNameCall`, `DefaultArguments`, `Abi`) | None. Annotation instances of every new form, type-parameter annotations and carried meta-annotations use the existing `annotationInstance` index space, numbered after every existing occurrence; Java members use `construct`, `get`, `set`, `invoke`, `enumCase`. A statics companion does not override `instance` | ABI stays 3 (ADR-028) |
| Specification model (`spi.Specs`) | New fields with defaults: `AnnotationSpec.site`, `.targets`; `TypeParameterSpec.annotations`; `ParameterSpec.defaultValue`; `ClassSpec.carriedMetaAnnotations`, `.javaStatics`; `ModuleIndex.metaAnnotations`; new `MetaAnnotationEntry`; `SpecCodec.encodeIndex` gains a parameter with a default | Source-compatible; generated code does not name the model |
| Format 2 | Extension records `x s`, `x t`, `x q`, `x g`, `x w`, `x k`, `x j` (class specification) and `x m` (index); the derived storage rule of phase 1b extended to `JavaField` (no text of an earlier generator has a `JavaField` property) | A reader without them skips them and reads the model of before, sites aside: the decoder derives sites from the places (codec suite `AnnotationModelCodecSuite`: round trip, a reader without the records, every misplaced record, a class without additions encodes as before) |
| Public API (`scala-ee-reflection-api`) | New abstract members implemented only by the runtime: `Annotation.data`, `.site`, `.targets`, `.metaAnnotations`; `TypeParameter` extends `AnnotatedElement`; `ClassRegistry.metaAnnotatedWith`; new `AnnotationSite`, `annotation.reflect`. Changed meaning: `Annotation.values` now includes the known defaults (8.1 says so; before phase 2 it held the explicit arguments only) | Source-compatible for callers |

**Effect on the generated code of existing modules** **[V]** (`golden-oracle-changes.txt`): the sources of every fixture
are byte-identical to `master`'s except where the new records say something: annotation classes with defaults gain
`x w` (ap0-domain `Entity`, ap0-ann-base `Marker` and `Local`, ap0-phase1 `Column`, the synthetic module's `Tag`),
`p1/Stored` gains `x t` for its `@(Column @field)`, `p1/Counters` carries the meta-annotations of
`scala.annotation.static` (six target meta-annotations, six typed instances) and the phase-1 index the `x m` record. The
decoded models (`model.txt`) gain the site on every annotation line. The synthetic module's generated sources differ in
`synth/base/Tag$$Reflection.scala` only: the `x w` records of `Tag`'s two defaults, 22 bytes of source and 20 bytes of the 4,890,443 bytes of class files (`measure-*-summary.txt`).

## 9. Budgets of 14.4

Measured from detached snapshots (`phase2-snap-branch` at `bba3af1`, `phase2-snap-master` at `00a4d67`) with
`scripts/measure-phase1.ps1` and `ap0Realistic/measureNative`, a freshly started sbt server with a private, empty
action cache for each, one native image at a time. **Nothing of mine compiled meanwhile, but the machine was not quiet**:
another session's sbt server and a build with its own action cache were busy from 16:56 on (process list in
`measure-branch-load-start.txt` and section 9.2), and the first round of build times of the branch came out about three
times slower than phase 1b's, plain compilation included, which this work does not touch. Sizes are unaffected by load;
times are compared only between master and branch measured alternately (9.2).

### 9.1 Sizes **[V]**

| Measure | Budget | Master (00a4d67) | Branch (bba3af1) | Verdict |
|---|---|---|---|---|
| Generated source per class, synthetic | at most 60 lines | 49.7 lines | 49.7 lines | met |
| Generated class file per class, module class included, synthetic | at most 4.5 KB | 4,398 bytes (4,890,423 bytes, 1,114 files) | 4,398 bytes (4,890,443 bytes: `x w` in `Tag$$Reflection`) | met, margin 102 bytes |
| Native metadata alone per described member, synthetic (12,140 members) | at most 450 bytes | 384 (4,661,248 bytes) | 387 (4,698,112 bytes) | met; +3 bytes per member |
| Native metadata alone per described member, realistic (17,659 members) | at most 450 bytes | 419 (7,393,280 bytes) | 409 (7,221,248 bytes) | met; −10, within the realistic module's known variance (phase 1b: 172 KB between builds of near-identical code) |

Reported without a budget (decision on Q-34) **[V]**:

| Native growth | Synthetic, master | Synthetic, branch | Realistic, master | Realistic, branch |
|---|---|---|---|---|
| Executable with metadata | 27,865,088 | 27,996,160 | 43,737,088 | 43,900,928 |
| Without metadata | 14,565,376 | 14,671,872 | 15,151,104 | 15,822,848 |
| Without metadata, application reachable | 23,203,840 | 23,298,048 | 36,343,808 | 36,679,680 |
| Growth per class (per member) | 11,960 (1,096) | 11,982 (1,098) | 26,274 (1,619) | 25,807 (1,590) |
| Application code made reachable per class (per member) | 7,768 (712) | 7,757 (711) | 19,479 (1,200) | 19,170 (1,181) |
| Metadata alone per class (per member) | 4,192 (384) | 4,225 (387) | 6,795 (419) | 6,637 (409) |

Readings:

* **The phase-2 runtime is a fixed cost, about 110 KB per executable.** The no-module executable (runtime, no metadata)
  grew from 14,565,376 to 14,675,968 bytes (+110,592), the synthetic program without metadata by +106,496, the
  conformance executable by +176,128 (`static-3.9.0-summary.txt` against `docs/rename-q1-evidence`): the decoder of the
  new records, the annotation views, the meta-annotation and default lookups, the Java statics marker, and the registry
  dump's new lines. It is in every executable with and without metadata, so it cancels out of the growth figures.
* **The realistic program without metadata grew by 672 KB**, of which 84 KB code (20,543 → 20,614 reachable methods)
  and 0.56 MiB image heap for 113 more objects; the program with metadata grew by 164 KB only. I have not identified
  the objects **[A]**: likely a few large constants that the realistic `Main` reaches through the dump code in the
  program without metadata and that the program with metadata already held. It affects only the unbudgeted total
  growth (−467 bytes per class against master) and the application share, not the metadata alone.
* **The synthetic module's generated code** is master's byte for byte except `synth/base/Tag$$Reflection.scala`
  (`x w` for `Tag`'s two defaults), so its +3 bytes per member are runtime code that metadata reaches.

### 9.2 Times

Master and branch alternately (master, branch, master, branch; three clean builds and three edits each round, a fresh
server and private cache for each round, `measure-times-*.txt`), synthetic module **[V]**:

| Measure | Budget | Master, round 1 / 2 | Branch, round 1 / 2 | Pooled, six runs each: master; branch | Verdict |
|---|---|---|---|---|---|
| Clean build: generator's own time plus second pass, relative to plain compilation | at most 2 times | 1.62 / 1.52 (medians) | 1.63 / 1.97 | 1.58 (1.36 to 1.80); 1.72 (1.46 to 2.35) | met in the median, one branch run at 2.35; within the spread of master's runs |
| … generator's own time | — | 5,165 / 5,054 ms | 5,075 / 5,315 ms | 5,110; 5,283 ms | +3 % |
| … with the generator's sbt task (reported) | — | 2.16 / 1.85 | 2.02 / 2.19 | — | — |
| Edit of one class: generator plus second pass | at most 4 s | 6.14 / 5.90 s | 6.07 / 6.16 s | — | **not met by either on this machine today**: master needs as long; phase 1b measured 2.45 s on a quiet machine. Branch and master are equal within noise |
| JVM registry bootstrap added by the index (with − without metadata, `measure-*-synthetic-native-rerun.txt`) | at most 30 ms | 11.7 ms | 10.6 ms | — | met |
| Native registry bootstrap at 1,112 classes, ten cold runs alternately (`measure-native-bootstrap-alternating.txt`) | no regression (1.6 ms) | median 1.726 ms | median 1.736 ms | — | met within noise (+0.6 %); phase 1b: 1.70 to 1.78 ms |

Readings:

* **The machine was about 2.5 times slower than in phase 1b** for every build step of master and branch alike (an edit's
  plain compilation 1.9 s against 0.73 s), most likely the other sessions' builds (two busy JVMs in the process lists)
  **[A]**. The ratios are less affected than the absolute times, so the clean-build budget is judged on them; the
  edit-cycle budget, an absolute time, cannot be judged today: it should be measured again on a quiet machine, where
  the same comparison would place it near phase 1b's 2.45 s **[A]**.
* **The generator's own time grew about 3 %** (+170 ms on a clean build, +40 to 200 ms on an edit): the annotation
  extraction does more per occurrence (sites, targets, varargs of the annotation class, the closure of
  meta-annotations) and the generator walks the class directory once more for Java class files. The second pass
  compiles the same code as on master (the synthetic module's generated sources differ in one file), so its differences
  are noise.
* The first measurement round of the branch alone (`measure-branch-summary.txt`, under the heavier load at 16:50) gave a
  clean ratio of 2.02 and an edit of 7.3 s; it is superseded by the alternating rounds and kept as evidence.

## 10. Verification: what ran when

| Run | State | Result | Evidence |
|---|---|---|---|
| Unit tests (codec, registry assembly, descriptor layer) | every commit | 7 + 4 suites pass; new `AnnotationModelCodecSuite` (round trip of every new record, a reader without them, misplaced records, the index entry) | `static-3.9.0-summary.txt` |
| Golden tests, root and phase 2 | every commit | pass; the root's oracles regenerated once for the new records and site lines (`golden-oracle-changes.txt`), the phase-2 oracles new | `static-3.9.0-golden-test.txt`, `phase2-golden-test.txt` |
| `verify-static.ps1 -FreshCache`, Scala 3.9.0, with the phase-2 checks, the phase-2 dump and the realistic dump as extras | `61a2272` | every step ok; every result file equal to master's (`docs/rename-q1-evidence`) except the expected additions: the registry dumps print `site`, `targets`, `meta` and the `metaAnnotatedWith` queries, the scans count the grown framework, the golden test's timings and the encoded bytes of the new records | `static-3.9.0-*.txt` |
| Phase-2 checks, JVM and native image | `61a2272` and later | 24 of 24, identical lines; registry dumps of the phase-2 fixtures identical between JVM and native image | `static-3.9.0-phase2-*.txt` |
| Negative check | `bba3af1` | pass | `phase2-negative.txt` |
| Phase-2 forbidden-API scan | `bba3af1` | 0 violations, no `invokedynamic` in the generated classes of both phase-2 fixtures | `phase2-forbidden-api-scan.txt` |
| `verify-static.ps1 -FreshCache -ScalaVersion 3.10.1`, with the phase-2 checks and dump; then the phase-2 golden test, negative check and scan with 3.10.1 | `bba3af1` (snapshot) | every step ok; phase-2 lines and dumps equal to 3.9.0's; golden output byte-identical to the 3.9.0 oracles | `static-3.10.1-*.txt` |
| `verify-incremental.ps1 -FreshCache -Batch`, `verify-annotations-incremental.ps1 -Batch`, `verify-private-incremental.ps1 -Batch`, `verify-abi-compat.ps1 -Batch` | `bba3af1` | 23 of 24 (known `s4b`, R20); 5 of 5; 4 of 4; every check | `scenarios-*.txt` |
| Measurements | `bba3af1` and `00a4d67` | section 9 | `measure-*.txt` |

## 11. Deviations from the architecture document, with proposed corrections

Proposals are mine; the owner decides.

| | Source | What was built | Proposed correction |
|---|---|---|---|
| D1 | 8.1 site list | A tenth site `Constructor`: 8.1 lists no site for an annotation written on a constructor (`@Inject def this(...)`), and `Method` would mislead | Add `Constructor` to the list in 8.1 |
| D2 | 8.1 `Type` site | Defined, never produced: annotations on types would be `Type.Annotated`, which the shared conversion does not produce before phase 4 (6.3) | State in 8.1 that `Type` comes with phase 4's `Type.Annotated` |
| D3 | 8.1 `AnnotationValue`, 8.6 "references to stable objects" | `AnnotationValue` has no case for an object; a stable object is `EnumCase(enumType = the object's SymbolId, name = its simple name)`, recognisable by the `SymbolId` ending in `.`. A new case would be a new value tag, which a reader of format 2 cannot skip, so it would need format 3 | Either state the convention in 8.1, or add `ObjectRef(symbol)` with the next format version (decision P1) |
| D4 | 8.1 `values`: "explicit arguments and known defaults"; 8.3 "the value is read from the getter's body" | Known: the defaults of annotation classes that a module with the plugin compiles, read there and recorded on the annotation class's descriptor. The inspector has no default-getter bodies for classes from the class path, so the defaults of an annotation class from a library without the plugin are not known; `values` then holds the explicit arguments | State the limit in 8.1 and 8.3 |
| D5 | 8.5 "stores its meta-annotations once" | Once per annotation class where it has a descriptor (its own class annotations); once per *module that uses it* where it has none (a carrier class's specification and an index entry), so two modules that use the same library annotation class both store its meta-annotations | Accept and say so in 8.5 |
| D6 | 8.4 "target meta-annotations recorded as declared targets [A]" | As `Annotation.targets` (the meta-annotation classes' `SymbolId`s) and through the site; A-8 holds **[V]**. `@beanGetter`/`@beanSetter` on a constructor `val` stay on the parameter (the compiler's choice); their site is `ConstructorParameter` | Move A-8 to 16.2; describe `targets` in 8.1 |
| D7 | 8.7 copies | A copied annotation has the site of the kind of element it was copied into (`Class`; `Getter` for a property, also when the ancestor declared it on a stored `val`; `Method`; `Parameter`) and no targets | Accept and say so in 8.7 |
| D8 | 7.4 "Static members appear on a synthetic companion descriptor" | As stated, kind `Object`; its `instance` is a runtime marker (no Java object exists), its members accept any non-null target, its run-time class is the Java class, its binary name `p.C$` names no JVM class | State it in 7.4 |
| D9 | 7.4 "Java bean accessors" | Bean accessors and record accessors are properties, not also methods (the rule for Scala properties); a field and a bean property of the same name: the bean property, the field reported (R116) | State it in 7.4 |
| D10 | 7.4 "Parameter names are available only if the class file has them" | With `-parameters` the class-file reader of Scala 3.9.0 still gives `x$0` for the parameters of generic methods | Add the case to 7.4 |
| D11 | 9.1 "Java classes of the module by their `.class` files" | A module without any Scala source gets no description of its Java classes: the TASTy inspector needs at least one TASTy file. Reported (R116) | State the limit in 9.1; a fix could hand the inspector a carrier TASTy file (open issue 3) |
| D12 | 7.4, 8.7 | Java members record no override references, so `Method.overridden` is empty for them and a Scala member that overrides a Java one inherits nothing from it (Java annotations are not modelled anyway) | Accept |
| D13 | 7.2 `ClassKind.JavaAnnotation` | Never produced: Java annotation interfaces are not described (ADR-022) | Remove `JavaAnnotation` or state that it is unused |
| D14 | Brief: "one commit or more each" | Milestones 1 to 4 are one commit (`24ad2cb`): they share the extraction of every annotation and could not be built apart without throw-away intermediate states; milestone 5 is its own (`61a2272`) | — |
| D15 | 14.1 golden test | The phase-2 fixtures have their own golden test, scan and negative check (`ap0Phase2Checks/phase2GoldenTest`, `phase2ForbiddenApiCheck`, `ap0Phase2Negative/phase2NegativeCheck`) in the separate block at the end of `build.sbt`, so that the root's lists stay untouched for phase 3; CI runs both | Merge them into the root's lists when phase 3's build structure settles |

## 12. Decisions proposed to the owner

| | Question | Proposal (mine) |
|---|---|---|
| P1 | A stable object as an annotation argument (D3) | Keep `EnumCase(object, name)` within format 2 now; add `AnnotationValue.ObjectRef` only together with another reason to raise the format version, since a new value tag cannot be skipped by a reader of format 2 |
| P2 | `Constructor` as a site (D1) | Adopt it in 8.1 |
| P3 | Defaults of annotation classes without descriptor (D4) | Accept "unknown": framework annotations, the case that needs them, are compiled with the plugin |
| P4 | Meta-annotations of annotation classes without descriptor: once per module (D5) | Accept: they are few (the Scala standard library's carry target meta-annotations), and the alternative, a type table in the module index, would grow the index format for little |
| P5 | Static members of Java classes on a companion whose `instance` is a marker (D8) | Accept; frameworks see static members as members of an `ObjectDescriptor`, as they see a Scala object's |
| P6 | Java-only modules (D11) | Hand the inspector one small TASTy file of `scala-ee-reflection-api` as a carrier when a module has Java classes and no TASTy; the extractor already ignores what is not under the class directory. Phase 3, which owns the generator's entry point |
| P7 | Merge the phase-2 golden test and scans into the root's lists (D15) | In phase 3, with its build structure |

## 13. Open issues

1. **CI not run.** The workflow gained two phase-2 steps and an upload in the `checks` job and one step and an upload in
   `scala-next`; nothing was pushed, so neither ran on GitHub, and Linux was not run.
2. **Merge with phase 3.** `master` had not moved when this report was written, so the branch needed no merge. The
   phase-3 branch (`claude/phase3-8eaccc`, unmerged, read only) changes the same parts of the extractor; whoever merges
   second must keep both: `hasDescriptor` asks the build manifest instead of looking for `$$Reflection` classes (Java
   classes described here should be listed there as well); `copiesOf` records the ancestors it copies from (phase 3)
   and takes a site (phase 2); phase 3 hashes an ancestor's annotations by calling `annotation()` under a `silent`
   flag, and the phase-2 `annotation()` reports R102 through `out.diagnostics` directly and records the annotation
   classes it meets, so it must check `silent` too and record nothing while hashing; `Generator.generate` gained the
   Java discovery, `failOnErrors` and the meta-annotation entries of the index, phase 3 the manifest and the archive.
3. **Java-only modules** (D11, P6).
4. **Deprecation warnings in generated code.** Generated code that names a deprecated class or member (here the fixture's
   `@Deprecated` Java class) compiles with deprecation warnings; harmless, but noise in a user's build. A
   `@nowarn("cat=deprecation")` on generated classes would end it, at the cost of an annotation in each generated TASTy
   file (not in the class file).
5. **Java parameter annotations** are not readable from the compiler (E-4, E-8), so they cannot be listed.
6. **Type annotations** (`Type.Annotated`, the site `Type`) remain phase 4 (6.3).
7. **Scenario 4 across modules**, R20 and Q-17 stay as phase 1 left them; phase 2 adds no incremental scenario of its
   own (an annotation change on an annotation class used in another module is scenario 9's case, R20).
## 14. Continuous integration

`.github/workflows/ci.yml` gained separate steps only (the rest of the workflow is phase 3's):

* `checks` (Linux and Windows): "Phase 2 - golden test, forbidden-API scan and the @reflect negative check of the
  phase-2 fixtures"; "Phase 2 - annotation model and Java classes, checks and registry dump (JVM and native image)"; an
  upload of the phase-2 reports.
* `scala-next` (Linux, Scala 3.10.1): "Phase 2 checks with Scala 3.10.1 (JVM and native image)", the same tasks, the
  golden test against the oracles of 3.9.0; an upload.

Not run: nothing was pushed (open issue 1).

## 15. Commits

| Commit | What |
|---|---|
| `24ad2cb` | Milestones 1 to 4: annotation sites, structural data, targets, arguments, defaults, meta-annotations, `metaAnnotatedWith`, `@reflect`, Java annotations in the report; the codec records; fixture `ap0/phase2/{lib,annotations,negative,checks}`; regenerated oracles |
| `f5d7827` | The phase-2 oracles kept LF (`.gitattributes`) |
| `61a2272` | Milestone 5: Java classes, interfaces, enums and records; fixture `ap0/phase2/java`; checks 16 to 24; the phase-2 registry dump |
| `bba3af1` | Java classes of a module without Scala source reported (D11); CI steps; evidence of the static run |
| `4c1d335` | This report, the evidence of the measurements, the Scala 3.10.1 run and the scenarios |
| `1e49e68` | After the merge (`7a682cf`): the fix of section 17, its fixture, check 25 and the overload part of the negative check |
| (this commit) | The addendum (section 17) and the evidence of its static run |

## 16. How to reproduce

From PowerShell (the sbt thin client does not work from Git Bash on this machine), in a checkout of the branch:

```powershell
sbt --client "ap0Phase2Checks/phase2Checks; ap0Phase2Checks/phase2RegistryDump; ap0Phase2Checks/phase2GoldenTest; ap0Phase2Checks/phase2ForbiddenApiCheck; ap0Phase2Negative/phase2NegativeCheck"
```

```powershell
scripts/verify-static.ps1 -Evidence <dir> -FreshCache -Extra ap0Phase2Checks/phase2Checks=ap0-phase2-checks/ap0/phase2/phase2-checks,ap0Phase2Checks/phase2RegistryDump=ap0-phase2-checks/ap0/phase2-dump/phase2-registry-dump
```

```powershell
scripts/verify-static.ps1 -Evidence <dir> -FreshCache -ScalaVersion 3.10.1 -Root <snapshot>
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

```powershell
scripts/measure-phase1.ps1 -Tag phase2 -Root <snapshot> -Parts clean,edit,static,native,bench -Evidence <dir>
```

```powershell
sbt --client "ap0Realistic/largeCheck; ap0Realistic/measureNative"
```

The oracles of the phase-2 fixtures are rewritten with `ap0Phase2Checks/phase2GoldenUpdate`, those of the other
fixtures with `ap0GoldenUpdate`; review the diff. The TASTy experiments of section 2 are scala-cli programs; their
sources and output are in `evidence/tasty-experiments.txt`.

## 17. Addendum: annotations that generated code cannot construct (2026-12-02, after the merge)

After the merge into `master` (`7a682cf`), CI's corpus run failed (run 46933626640, job "size limits and corpus"). The
generator ran over the Scala 3 standard library without error, but its generated code did not compile: 12 × E134 in the
metadata classes of `Product1`, `Product2`, `Tuple1`, `Tuple2`, `Stepper`, `Range`, `Accumulator` and
`NonLocalReturnControl`. The corpus run was not among the runs of section 10. It would have found the error.

**Cause** **[V]**. All twelve errors come from `@specialized(...)` on type parameters, whose annotations phase 2 extracts for the first time
(site `TypeParameter`). `@specialized(Int, Long)` calls the secondary constructor `this(types: Specializable*)` of
`class specialized(group: SpecializedGroup)`. The extractor named the arguments after the parameters of the primary
constructor and wrote `new scala.specialized(group = Array(Int, Long))`, which matches no constructor. The rule of 8.6
(an occurrence that generated code cannot construct keeps its data, gets no typed instance and a warning) had no case
for the constructor: the extractor assumed that every occurrence calls the primary constructor, with one parameter list.
The new fixture shows two more forms of the same flaw (`addendum-before-fix.txt`):

* a constructor with two parameter lists was written as one list (E007);
* `@Wide("w": Any)`, where another constructor has a parameter of the same name, compiled but built a different instance:
  `x = "s:w"` instead of `"w"`, checked with scala-cli.

So the row "every unsupported construct introduced by the phase covered by a negative test" of section 1 was not met
for this construct.

**Fix** (`1e49e68`, `Extractor`) **[V]**:

* The argument names of an occurrence are the parameters of the constructor that its `new` calls (the symbol of
  `<init>`). `@specialized(Int, Long)` is now `specialized(types = Arr(Int, Long))`, also in the structural data.
* A typed instance is generated only where `new A(name = value, …)` selects that same constructor. That is the case in two situations:
  * a call of the primary constructor with one parameter list that no other constructor accepts. "Accepts" is judged
    by parameter names and, for literal values, by the types a literal can take (String, Boolean, the numeric types,
    `Class`, `scala.Symbol`); any other parameter type counts as a candidate;
  * a call without arguments of any public constructor: `new A()` is what the use site wrote, so the compiler selects the
    same constructor (`@specialized`, `@unused`).
* Otherwise the occurrence keeps its structural data and gets no typed instance (`AnnotationInstanceUnavailable`), plus
  an R102 warning that names the reason and the constructor. An occurrence that nests such an annotation loses its
  instance too ("nested @…").
* R102 names a method's type parameter as `p.C.m.T` (before: `p.C._$T`).
* Format 2, ABI 3 and the SPI are unchanged. The generated code of every existing fixture is byte-identical (golden tests).

**Negative test** **[V]**. The fixture class `p2.Overloads` in `ap0/phase2/annotations` uses these annotation classes:

* `Over`: secondary constructors, one with varargs and one without parameters;
* `Twin`: an overload with the same parameter name and another type;
* `Wide`: an overload with the same parameter name and a wider type;
* `Curried`: two parameter lists;
* `Holds`: a nested `Over`;
* `@specialized` with and without arguments, on class and method type parameters.

With the generator of `7a682cf` the fixture's generated code fails to compile with the CI's error, so the phase-2 golden
test, the checks and their CI steps would have failed. Two checks now cover it:

* Check 25 (JVM and native image) requires the structural data under the called constructor's parameter names. It
  requires instances for `@Over("g")`, `@Over()`, `@Twin(3)`, `@Holds(new Over("h"))` and the parameterless
  `@specialized`, and no instance for the others.
* `phase2NegativeCheck` also runs the generator over the fixture. It requires the eight R102 warnings and none for the
  occurrences with an instance. The generated source must contain those instances and no `new` of the others
  (`addendum-phase2-negative.txt`).

**Corpus run** **[V]** (`addendum-corpus-run.txt`): PASS.

* scala-library compiles (719 generated sources, 0 errors) with 137 R102 instead of 125. The twelve new ones are
  exactly the occurrences of the CI log.
* scala3-compiler and scalatest-core are unchanged (33 and 24 R102, 0 errors).
* A first version of the fix generated instances for the primary constructor only. It also removed the instances of
  3 × `@specialized` and 1 × `@unused` in scala-library, which compiled before. Calls without arguments now keep their
  instance, so every user build that writes `@unused` gets no new warning.

**Runs after the fix**, Windows, `1e49e68`, Scala 3.9.0 unless a row says otherwise:

| Run | Result | Evidence |
|---|---|---|
| `ap0Corpus/corpusRun` (`sbt --server -batch`, `-Xmx6g -Xss4M` as in CI) | PASS, see above | `addendum-corpus-run.txt` |
| Phase-2 golden test, negative check, forbidden-API scan (`sbt --server -batch`) | PASS; byte-identical to the rewritten oracles; 0 violations | `addendum-phase2-*.txt` |
| `verify-static.ps1 -FreshCache` with the phase-2 checks and dump, compared with the result files of section 10 (thin client, which the script uses) | Every step ok, phase-2 checks 25 of 25 on the JVM and in a native image with identical lines. Every result file equals that of section 10 except for three expected changes: wall and generator times (golden test, isolation, conformance compare); check 25; and the phase-2 dumps, which grew by the new fixture classes, with JVM and native image identical. The realistic dump, an extra of section 10, was not run again | `addendum-static-*.txt` |
| Scala 3.10.1 (`sbt --server -batch`): phase-2 golden test against the 3.9.0 oracles, checks (JVM), negative check, scan | PASS: byte-identical, 25 of 25, PASS, 0 violations | `addendum-3.10.1-phase2.txt` |

The incremental scenarios were not run again. The fix changes what one occurrence generates, not what the build
recompiles.

**Remaining**, proposals for the owner:

* The runtime fills `values` with the defaults of the primary constructor (8.1) also for an occurrence written through
  a secondary constructor, whose parameters are different ones. Example: an annotation class with a descriptor, whose
  primary constructor has defaults, used through a secondary constructor. Its `values` then show those defaults (`~name`)
  beside the secondary constructor's arguments. There are two ways to fix this:
  * The occurrence says which constructor it calls. This is a record a reader of format 2 skips, so it needs no format
    change.
  * The runtime merges defaults only when every explicit name is a parameter of the primary constructor. This is cheap,
    but wrong for overloads that share names.

  Proposal P8: the record, with the next change of the annotation records. It is not changed here; the fixtures do not
  have this case, and the corpus was not searched for it.
* The rule is conservative. Where the compiler would resolve an overload by types beyond the literal ones (a parameter
  of a user type with a conversion), the generator gives up and reports R102. The corpus has no such case.
