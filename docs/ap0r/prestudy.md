# AP0-R pre-study: Scala semantics from TASTy, execution through Java reflection

Pre-study for the three-way comparison AP0-R. It attacks the two real risks of **variant B**: keep the TASTy analysis
and the canonical model, write the metadata as resource files, generate the GraalVM `reachability-metadata.json`, and
execute through cached `java.lang.reflect` members. Variant A is the current design (`docs/ARCHITECTURE.md`, draft 0.6:
generated Scala dispatchers, second compilation pass); variant C would execute through cached method handles.

Date 2026-12-01. Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), Scala 3.9.0, scala-cli 1.16.0. Nothing ran on
Linux. Spike: `spikes/java-reflection/` (its `README.md` has every command). Evidence: `docs/ap0r/evidence/`.

Markers: **[V]** verified in this pre-study, with the evidence file named; **[Doc]** taken from documentation or an
issue tracker, not reproduced here; **[A]** assumed.

---

## 1. Result and recommendation

**Variant B is technically sound enough for the full comparison.** None of the four stop conditions was met **[V]**:

| Stop condition | Outcome |
|---|---|
| A common member category cannot be mapped and verified at build time | Every category of the brief maps; 1,061 members of the fixture end as "verified executable" (923) or "not executable, with a reason" (138); 0 unverified references **[V]** (`part1-matrix.txt`) |
| A category works in a native image only with blanket registration or the tracing agent | No `allDeclared…`/`allPublic…` flag, no agent, no hand-written file; 724 member entries, one per executable member **[V]** (`sample-reachability-metadata-fx-fixture.json`) |
| Modules cannot be enumerated deterministically from resources in a native image | Both modules found through `ClassLoader.getResources` in the image; order sorted by id, the same with the class path reversed; duplicate id detected **[V]** (`part2-conformance-native.txt`, `part2-point8-classpath-reversed-native.txt`) |
| The proxy handler cannot invoke through the `Method` it receives in a native image | It can, for all forms of point 9; the proxy shape entry alone suffices **[V]** (`part2-point9-ablation-*.txt`) |

The conformance program (128 checks: the ten points of Part 2 and the class-initialisation check of the addendum)
passes on HotSpot and in a native image built with `--exact-reachability-metadata`; the 129 result lines are
identical **[V]** (`part2-conformance-jvm.txt`,
`part2-conformance-native.txt`).

The verdict holds **only under these rules**, which the full comparison should adopt as its definition of variant B:

1. **The class file is part of the build.** TASTy alone is not enough to name JVM members: the first run derived 37
   wrong references out of 1,025, every one in a common category (trait constructors, private `val`s, enum cases,
   `Unit` vals, `Array[ValueClass]`, Java-style enums, `@targetName` vars) (3.2). The generator must check every
   reference against the compiled class file and turn anything unconfirmed into "not executable, reason". With that step
   there was no silent mismatch left. This reverses a consequence of ADR-022 ("the generator reads no class files");
   the reader is Java code, because the Class-File API crashes Scala 3.9.0 (docs/ap0/runtime-half.md 5.6).
2. **Lookup by name and parameter classes only, never by enumeration**: `Class.forName`,
   `getDeclaredMethod`/`getDeclaredConstructor`/`getDeclaredField` on the declaring class, followed by a check of the
   returned method's result type against the metadata. This avoids both GraalVM traps found here and in the tracker:
   bridges that a method entry does not register (oracle/graal#14824) and members that a type entry makes visible but
   not invocable (4.5).
3. **Precise registrations**: one `methods` entry per executable member the access policy allows, `fields` entries only
   for `MODULE$`, enum cases and opted-in private fields, a type entry for every class the runtime names, one proxy entry
   per shape, every resource by its exact name.
4. **Access policy in the runtime**, because nothing else enforces it any more: `protected` and `private[pkg]` are
   public in bytecode, `private` is one `setAccessible` away. Public members by default; private, protected and
   qualified-private ones only with the class author's opt-in (the `@privateAccess` of the spike stands in for Q-10).
5. **Validation before every call** as 10.3 describes (no widening, no `null` for primitives and value classes),
   `InvocationTargetException` unwrapped, `Unit` and value classes adapted.
6. **Modules sorted by id; duplicate ids refused.** `getResources` returns class-path order, which can differ between
   images and class paths (4.6).
7. **Tests use no reflective lookup with constant arguments.** The image builder folds such lookups and registers them by
   itself, so a native test passes that the metadata alone would fail (4.5). The runtime's lookups are non-constant by
   construction.
8. **Final fields are never written** (JEP 500); a private `val` with opt-in is read-only.
9. **Resolution never initialises a class**: `Class.forName(name, false, loader)` only, no static field read before the
   first operation. Initialisation then happens where a direct call would cause it, on both platforms (4.8).
10. **The runtime registers its own index name.** In a native image `getResources` of an unregistered name throws,
    where the JVM returns nothing; without that registration a program without modules fails at start-up (4.8).
11. **For backend-neutral JARs** (addendum 3): entries conditional on a type that only the reflection backend reaches
    cost nothing in an image without it, or the application build aggregates one file from the metadata resources.
    A condition on a type that does not exist drops every entry without a warning; the generator must check it (7.4).

What variant B gives up, and the comparison has to price: the compiler no longer checks that generated access is legal
and correct (rule 1 replaces it with a class-file oracle), the runtime is reflective by definition (G3 and ADR-007 do
not hold), and resources are read at run time (13.1 rule 4). Section 5 lists every difference from the current design.

**Numbers** (indicative, section 7) **[V]**:

* Native executable: **+23.9 MiB for 1,104 described classes, 22.2 KiB per class**, against 45.6 MiB and 41 KB for
  AP0's variant A; 10.5 MiB of it is the spike's verbose metadata text. Conditional registrations that are never
  reached add nothing.
* Per call, warm: `Method.invoke` from a cached `Method` 6 to 11 ns on HotSpot and 13 to 15 ns in the native image;
  through the spike's runtime with validation 18 to 26 ns (Graal JIT), 27 to 44 ns (C2), 45 to 59 ns (native image).
* **Method handles are not an option in a native image** (variant C): the cached generic handle costs 379 to 2,025 ns
  there, 29 to 130 times `Method.invoke`, as oracle/graal#14445 reports.
* First use on HotSpot: 0.6 to 1.2 ms per method for the first `Method.invoke`; registry over 1,104 classes about
  88 ms. In the native image everything stays below 1.5 ms.

**Addenda of the main session** (sections 3.5, 4.8, 5.4, 7.4): no category is "dispatcher only"; five are "reflection
only" (two of them only with the class author's opt-in), plus defaults beyond 64 parameters, and two are "neither";
class initialisation behaves as with direct calls on both platforms; a
reflective implementation of 10.1's `ClassMetadata` could replace a generated class under three conditions; both
ways to make JARs backend-neutral work.

---

## 2. What was built

| Part | Code | Size |
|---|---|---|
| Fixture | `fixture/fx/*.scala`: every category of Part 1 plus the domain of Part 2; `fixture2/` the second module | 148 + 3 classes |
| Generator | `generator/*.scala`: TASTy Inspector 3.9.0, public `Quotes` API only; derives references, runs the verifier, writes metadata, JSON and the matrix | about 1,150 lines |
| Verifier | `verifier/Verify.java`: `java.lang.classfile`; checks references, classifies class-file members without a reference | about 300 lines |
| Runtime | `runtime/rt.scala`: Scala standard library only | about 540 lines |
| Conformance | `conformance/Main.scala` (128 checks), `conformance/ProxyMain.scala` (ablation) | |
| Measurements | `bench/Bench.java`, `sizeapp/`, `synthetic/`; scripts `build.ps1`, `ablate.ps1`, `bench.ps1`, `size.ps1` | |

Everything is standalone (scala-cli and JDK tools), with no dependency on the repository's `reflection-*` modules and
nothing published.

---

## 3. Part 1: mapping Scala members to JVM members, verified at build time

### 3.1 How a reference is derived

For every term member of every non-local class the generator derives:

* **Owner**: the binary name from the owner chain, `$` between levels, module classes ending in `$`
  (`fx.nesting.Outer$Deep$Deepest$`); signature class names are resolved to symbols as AP0-P did (`Outer$.Inner` is not
  split naively).
* **JVM name**: `NameTransformer.encode` of the TASTy name, or the `@targetName` argument.
* **Descriptor**: the parameters from `Symbol.signature`. The result from `Symbol.signature` for methods with a
  parameter list; for parameterless members (`val`, `lazy val`, `var`, `def x: T`) `Symbol.signature` carries **no
  result** (`resultSig == ""`) **[V]**, so the generator erases the declared type itself.
* **Kind** (`virtual`, `interface`, `ctor`, `field`, `staticfield`, `module`), the access and the strategy the class
  file may need (`exact`, `expanded`, `altdesc`, `optional`, `absent`).
* **Adapters**: per parameter value class, by-name, repeated, list kind, default getter; per member `Unit` result and
  value-class result.

`Verify.java` then checks each reference against the class file: name and full descriptor, static or instance,
interface or class, access and bridge flags, and other methods with the same name and parameters. Only references it
confirms become executable. In the other direction it lists every method and field of the described class files that
no reference matched, with the mechanism that explains it **[V]** (`part1-verdicts.tsv.txt`,
`part1-classfile-extras.tsv.txt`).

### 3.2 No silent mismatch

The first run (`part1-first-run-matrix.txt`, `part1-first-run-members.tsv.txt`) derived 1,025 references; **37 did not
exist in the class file** **[V]**:

| First-run mismatch | Count | Cause | Rule now in the generator |
|---|---|---|---|
| Trait constructors | 11 | TASTy has a constructor symbol for every trait; the interface has none, only the static `$init$` | not executable |
| Private `val`/`var` in a class body, `$values` of enums | 3 + 3 | Scala 3 emits no getter for them, unless code outside the class body reads them; then the getter is public and name-expanded (`fx$access$Access$$secretVal`). Private constructor `val`s keep a private getter. | strategy `expanded,optional`; without getter the property is read through its field (opt-in only) |
| Synthetic companion of an inner class | 7 | Constructor-proxy companions are lazy module vals in TASTy and have no class at all | not executable |
| Enum singleton case | 6 | `public static final` field of the module class `Color$`, not of `Color` | convention |
| `@targetName` on a `var` | 1 + 2 | getter and field take the target name, the setter keeps `counter_$eq` | setter name from its own symbol |
| Java-style enum constructor | 1 | the back end appends `(String name, int ordinal)` | convention |
| `Unit`-typed `val`/`var` | 2 | the getter returns `scala.runtime.BoxedUnit`, not `void`; no field | a `val` erases as a value |
| Parameter `Array[V]` for a value class `V` | 1 | `Symbol.signature` says `[D`, the back end emits `[Lfx/values/Meters;` | own erasure for arrays of value classes |

The same oracle caught four errors in the generator's own erasure: 11 positions disagreed with `Symbol.signature` in
the first run. Unions erase to the first common Java interface, not to the last minimum (`String | StringBuilder` is
`CharSequence`, `ArrayList | LinkedList` is `Serializable`); a value class over a type parameter erases boxed
(`GenericVC[Int]` is `java.lang.Integer`); generic arrays crashed. After the fixes the own erasure agrees with
`Symbol.signature` in all 872 positions where both exist **[V]** (`part1-erasure-check.tsv.txt`). Later in the study a
change of the constructor rules let one mismatch back in (a Java-style enum class is also abstract); the verifier
flagged it on the next build **[V]**. Rule order is fragile; the oracle is what makes a regression visible at build
time instead of in a native image.

After the rules: **0 mismatches, 0 references without a verdict** **[V]** (`part1-matrix.txt`).

### 3.3 Matrix

Columns: members in the category; how the reference follows. **TASTy**: owner chain, encoded name and
`Symbol.signature` suffice. **+eras.**: as TASTy, but the result descriptor comes from the generator's own erasure
(parameterless members); the lookup key (owner, name, parameter classes) is still TASTy alone. **conv.**: needs a
naming or layout convention of the compiler back end. **cfile**: only the class file decides. **n/s**: not executable
by design, with the reason. A member counts in every category it belongs to. Full table with explanations:
`part1-matrix.txt`; every member: `part1-members.tsv.txt`. All verdicts **[V]**.

| Brief category | Fixture categories (members) | TASTy | +eras. | conv. | cfile | n/s | Notes |
|---|---|---|---|---|---|---|---|
| Symbolic and encoded names | name.symbolicOrEncoded (11) | 8 | 1 | 2 | 0 | 0 | `++`, `unary_-`, `` `odd name` ``, `::`, `été` |
| `@targetName` | name.targetName (7) | 0 | 0 | 7 | 0 | 0 | setter keeps its name (3.2); Scala 3.9.0 emits an empty setter (8) |
| Overloads | overload (17) | 13 | 0 | 0 | 0 | 4 | n/s: constructor proxies |
| Generic erasure, bounded type parameters | generic.erasure (47), generic.bounded (8) | 33, 8 | 12, 0 | 0 | 0 | 2, 0 | |
| Union, intersection in signatures | sig.union (5), sig.intersection (2) | 5, 2 | 0 | 0 | 0 | 0 | |
| Bridges and covariant returns (#14824 shape) | bridge.overrideWithOtherErasure (25) | 17 | 8 | 0 | 0 | 0 | the bridge itself is never referenced (5.1) |
| Several parameter lists, `using`, context bounds | params.multipleLists (16), params.using (5), params.contextBound (1) | 15, 5, 1 | 0 | 0 | 0 | 1, 0, 0 | flattened |
| Default getters, also dependent ones | default.getter (41), default.dependent (4) | 9, 4 | 32, 0 | 0 | 0 | 0 | ctor defaults are `$lessinit$greater$default$N` in the companion; case-class `apply` reuses them |
| By-name, repeated, `@varargs` | params.byName (3), params.repeated (7), params.varargs (2) | 3, 6, 2 | 0 | 0, 1, 0 | 0 | 0 | the Java varargs forwarder is class-file only |
| Value classes | vc.param (18), vc.result (26), vc.property (4), vc.genericPosition (6), vc.array (2), vc.member (35) | 17, 19, 0, 5, 0, 21 | 0, 2, 4, 1, 1, 13 | 0, 0, 0, 0, 1, 0 | 0, 0, 0, 0, 0, 1 | 1, 5, 0, 0, 0, 0 | private val accessor is name-expanded; private constructor public in bytecode |
| Opaque types | opaque (7) | 7 | 0 | 0 | 0 | 0 | erase to the underlying type, also over a value class |
| Arrays: primitive, reference, nested, generic | array.* (12, 19, 3, 4) | 7, 8, 3, 4 | 3, 6, 0, 0 | 0 | 0, 3, 0, 0 | 2, 2, 0, 0 | `Array[A]`, `A` unbounded, is `Object` |
| Extension methods | extension (6) | 6 | 0 | 0 | 0 | 0 | receiver first |
| Classes nested in objects, inner classes, top-level | owner.nestedInObject (122), owner.innerClass (28), owner.topLevel (11) | 64, 1, 6 | 34, 12, 2 | 20, 14, 3 | 0 | 4, 1, 0 | inner-class constructors take the outer instance: verified, not executable (16.6) |
| Objects, companions, static forwarders | owner.object (349), object.moduleInstance (56) | 187, 0 | 50, 0 | 73, 55 | 3, 0 | 36, 1 | `MODULE$`; forwarders (76) are class-file only and unused |
| Enums | enum.case (8), enum.values (3), enum.valueOf (3), enum.fromOrdinal (4) | 0, 0, 3, 4 | 0, 3, 0, 0 | 8, 0, 0, 0 | 0 | 0 | |
| Case classes | case.apply, case.copy, case.unapply (10 each), case.copyDefault (16) | 10, 10, 10, 2 | 0, 0, 0, 14 | 0 | 0 | 0 | `equals`, `productElement`… are added after TASTy (35, class-file only) |
| Trait members | trait.abstractMethod (18), trait.concreteMethod (11), trait.val (3), trait.var (3), trait.lazyVal (1) | 12, 4, 0, 0, 0 | 6, 7, 3, 3, 1 | 0 | 0 | 0 | added after TASTy: `$init$`, val setters, mixin forwarders, super accessors (3.4) |
| Properties | prop.val (24), prop.var (19), prop.lazyVal (5), prop.parameterlessDef (81), prop.ctorParamAccessor (80), prop.ctorParamNoAccessor (2), prop.unitVal (4), prop.setter (19), field.stored (117) | 0, 0, 0, 1, 0, 0, 0, 19, 0 | 18, 15, 5, 78, 79, 0, 2, 0, 0 | 1, 1, 0, 1, 0, 0, 0, 0, 114 | 5, 3, 0, 0, 1, 2, 2, 0, 3 | 0, 0, 0, 1, 0, 0, 0, 0, 0 | |
| `private`, `protected`, `private[pkg]`, name-expanded | access.private (72), access.privateThis (15), access.protected (5), access.qualifiedPrivate (4) | 60, 4, 4, 2 | 3, 3, 1, 2 | 0 | 4, 8, 0, 0 | 5, 0, 0, 0 | protected and qualified-private are public in bytecode |
| Inline methods | inline (25) | 0 | 0 | 0 | 0 | 25 | absent from the class file: 3 written `inline`, 22 synthetic constructor proxies (`apply` of companions) |
| Constructors | ctor.primary (148), ctor.secondary (4), ctor.private (5), ctor.nested (18), ctor.inner (8) | 129, 4, 5, 18, 1 | 0 | 8, 0, 0, 0, 7 | 0 | 11, 0, 0, 0, 0 | n/s: traits, objects, abstract classes |
| Results `Unit`, `Nothing`, primitives | result.unit (30), result.nothing (2), result.primitive (273) | 27, 2, 118 | 3, 0, 144 | 0, 0, 4 | 0, 0, 4 | 0, 0, 3 | `Nothing` is `scala/runtime/Nothing$` |
| **All members** | **1,061** | **517** | **281** | **191** | **15** | **57** | **0 mismatches** |

The 15 "class file" members: name-expanded private members (4: `secret`, `secretVal`, `Props.secretVar`, the value
class's private `inner`), private body `val`/`var` without getter (3), the enums' private `$values` (3), fields that the
back end does not emit for `Unit`-typed and constant `val`s (3), and the two constructor parameters without accessor
(`id` has a field because a method reads it, `unused` has none). Neither TASTy nor a convention can tell whether the
back end expands a private name, elides a getter or keeps a field: it depends on where the member is used **[V]**.

### 3.4 Class-file members without a TASTy reference

| Mechanism | Count | Needed by variant B? |
|---|---|---|
| Static forwarders to the companion object | 76 | No: object members are called on `MODULE$` |
| Value-class extension methods (`plus$extension`) | 56 | No: the instance method exists too |
| Class initialisers | 60 | No |
| Members added after TASTy: `equals`, `hashCode`, `productElement`, `ordinal`, `productIterator`… | 35 | Only if described as members; their names are fixed by the language |
| Bridges | 25 | No: lookup by exact parameters returns the non-bridge (5.1) |
| Lazy-val internals (`x$lzy1`, `$lzyINIT1`, VarHandle field) | 18 | No: the accessor initialises once **[V]** |
| Mixin forwarders and trait-member implementations in classes | 14 | No: called through the trait's member |
| Backing fields | 13 | Only for opt-in private access |
| Static trait method bodies, `$init$`, trait val setters, super accessors | 17 | No; never called through a proxy either |
| Outer accessors and fields | 14 | No |
| Java-enum constant fields, private var setters, `@varargs` forwarders | 6 | No |
| Unclassified | 1 | `User.notRegistered`, excluded on purpose with `@ignore` (point 7) |

### 3.5 Portability to the generated-dispatcher backend (addendum 1)

**Assessment, not built [A]**, from the architecture's rules for generated dispatchers: Scala source in the package of
the described class, public members only (ADR-008, 10.6), the renderable subset of 10.5, the unsupported list of
16.6 and the "at first" entries of 7.4. "Reflection" is variant B as built here (executed **[V]** where the conformance
program covers it). The column answers: could a build that selects either backend execute the member with both?

| Brief category | Reflection (B) | Dispatcher (A) | Portability |
|---|---|---|---|
| Symbolic and encoded names, `@targetName` | yes | yes (Scala name in source) | both |
| Overloads | yes | yes | both |
| Generic erasure, bounded type parameters | yes | yes | both |
| F-bounded or higher-kinded type parameters (`fbound`, `higher`) | yes (erased call) | not invocable at first (10.5, 16.6) | reflection only |
| Union and intersection types | yes | yes | both |
| Bridges, covariant returns | yes | yes | both |
| Several parameter lists, `using`, context bounds | yes (flattened, explicit values) | yes (7.4) | both |
| Default arguments, also dependent | yes, any number | yes, up to 64 parameters (bit mask, 10.3, 16.6) | both; above 64 reflection only |
| By-name, repeated, `@varargs` | yes | yes (`ByNameCall`, `Seq`) | both |
| Value classes in every position of the fixture | yes | yes | both |
| Opaque types in a signature | yes | not invocable at first (16.6) | reflection only |
| Arrays: primitive, reference, nested, generic | yes | yes (generic arrays through casts or a helper, 10.5) | both |
| Extension methods | yes | yes | both |
| Classes nested in objects | yes | yes (7.4) | both |
| Inner classes of class instances | verified, refused (outer instance) | not described (16.6) | neither |
| Top-level definitions (`<file>$package`) | yes (executed) | not described at first (7.4) | reflection only |
| Objects, companions | yes (`MODULE$`) | yes | both |
| Enums, Java-style enums | yes | yes | both |
| Case classes: `apply`, `copy`, `unapply`, update through `copy` | yes | yes | both |
| Trait members: abstract, concrete, `val`, `var`, `lazy val` | yes | yes | both |
| Properties: `val`, `var`, `lazy val`, parameterless `def`, constructor `val`/`var`, `Unit`-typed | yes | yes | both |
| Constructor parameter without accessor | only its field, with opt-in | no | reflection only (opt-in) |
| `private`, `protected` members, private and protected constructors | with the class author's opt-in (`setAccessible`) | never (ADR-008); Q-10 open | reflection only (opt-in) |
| `private[pkg]` | with opt-in | with opt-in, if visible from the generated package (10.6) | both (opt-in) |
| Inline methods | no (absent from the class file) | not invocable at first (7.4); generated source could call a non-transparent one | neither under today's rules |
| Results `Unit`, `Nothing`, primitives | yes | yes | both |
| Typed annotation instances | yes (registered constructor, default getters) | yes (generated `new`) | both |
| JDK proxies | yes (`Method.invoke`) | yes (key table to dispatcher) | both |

No category is "dispatcher only" under the current rules; inline methods are the one category the dispatcher could take
on and reflection never can.

**Categories that both support but where the two would behave differently [A unless marked]:**

1. **Access with opt-in.** Reflection reaches private and protected members, the dispatcher never. Parity needs one
   rule for both: either the reflection backend refuses what the dispatcher cannot do, or the dispatcher gets the
   companion-derived route of Q-10.
2. **Opaque, F-bounded, higher-kinded, top-level, more than 64 defaults.** Reflection executes, the dispatcher refuses
   "at first". The build must mark such members not invocable for both backends, or parity breaks.
3. **Value classes at the proxy boundary.** With a handler that calls `Method.invoke` the underlying value passes
   through unconverted **[V]**; an interceptor would see `Double`, where the dispatcher path converts to `Meters` first
   (11.2). Outside proxies both present the boxed value class: reflection adapts through the value class's accessor and
   constructor **[V]**, the dispatcher through compiled code; the results are equal objects, not identical ones, on both
   paths.
4. **Exceptions.** Both deliver the callee's exception unchanged **[V]** for reflection. Stack traces differ: the
   reflective path adds `Method.invoke` and `DirectMethodHandleAccessor` frames, and the depth at which a
   `StackOverflowError` occurs shifts accordingly. `IllegalAccessException` or `IllegalArgumentException` from
   `Method.invoke` would indicate a metadata defect and must be mapped to `MetadataAbiException`; the spike leaves them
   raw. A missing registration (`MissingReflectionRegistrationError`) exists only on the reflection path in a native
   image.
5. **Default arguments.** Same getters, same order, same earlier-list values **[V]** for reflection; the call shapes
   differ (bit mask in 10.1, a sentinel in the spike), the semantics do not.
6. **Class initialisation.** Equal if the reflection backend follows the rule of 4.8 **[V]**.
7. **Native image (G6).** The dispatcher needs no metadata for calls; the reflection backend depends on complete
   registrations (5.1).

### 3.6 Scale

The synthetic module of Part 3 (`scripts/GenerateSynthetic.java` with 1,000 classes: 1,104 classes with companions and
supertypes, 1,003 TASTy files) went through the same generator and verifier **[V]**
(`part1-synthetic-matrix.txt`):

* 20,518 members: 8,306 TASTy alone, 6,006 with own erasure of the result, 5,104 convention, 1,000 class file (the
  constructor parameter `id` of every class, which has a field because `label` reads it), 102 not executable;
  **0 mismatches**. Own erasure agrees with `Symbol.signature` in all 21,811 positions.
* Class-file members without a reference: 2,000 mixin forwarders, 102 static forwarders, 101 class initialisers, 2
  static trait bodies; none unexplained.
* Generator time over six runs on the same classes: inspection 3.5 to 17.2 s (the first run reads cold files),
  verification 0.7 to 1.1 s (a second JVM, the Java source launcher included), emit 0.6 to 1.6 s, plus about 6 s of
  scala-cli start. The class-file check costs a fraction of the TASTy inspection. Plain compilation of the module and
  variant A's second pass were not measured here; that comparison belongs to AP0-R.
* Output: 14,210 member entries in `reachability-metadata.json`; 1,105 metadata resources with 13 MB of text
  uncompressed. The format of the spike is verbose (display strings, flags, per-member records); ADR-024's encoding
  would shrink it.

---

## 4. Part 2: execution through Java reflection, on the JVM and in a native image

### 4.1 Artefacts per module

* `META-INF/scala-ee-reflection/module.index`: the same name in every module; one line per described class with the
  name of its resource; the proxy shapes (`sample-module-index.txt`).
* `META-INF/scala-ee-reflection/<module>/<binary name>.meta`: line-oriented text per class: members with status
  (`ok`, `inaccessible`, `metadata`, `no` with reason), JVM reference, parameters with default getter and adapter,
  properties with getter, setter, field and `copy` index, annotations in an encoded form with explicit arguments only
  (`sample-class-metadata-fx.domain.User.txt`).
* `META-INF/native-image/fx/<module>/reachability-metadata.json`: 724 member entries for the fixture, 0 blanket flags,
  every resource by exact name (`sample-reachability-metadata-fx-fixture.json`, `-fy-second.json`, `-dup.json`).

The runtime (`runtime/rt.scala`) enumerates `ClassLoader.getResources(index)`, sorts by module id, rejects duplicate
ids, and reads a class's resource on first access. It resolves a member only through `Class.forName` and one
`getDeclared…` call with names from the metadata, caches it, checks a method's result type against the metadata,
validates arguments, unwraps `InvocationTargetException` and adapts `Unit` and value classes **[V]**.

### 4.2 The ten points

All rows **[V]**; evidence `part2-conformance-jvm.txt` and `part2-conformance-native.txt` unless named.

| # | Point | Checks | JVM | Native image | Notes |
|---|---|---|---|---|---|
| 1 | Construction, calls, properties through accessors, `lazy val` once, objects, arrays of a described class; also overloads, symbolic and renamed names, enums, Java-style enum, companions, trait members, nested classes and objects, top-level and extension methods, covariant and generic bridges also through the supertype's member, refusal of inner-class constructors and inline methods | 37 | pass | pass, identical | `lazy val` through its accessor needs no registration of the `$lzy` fields |
| 2 | Defaults through default getters, also from earlier parameter lists, of constructors and of case-class `apply`; immutable update through `copy` | 11 | pass | pass, identical | |
| 3 | Value classes as parameter, result, property, with private constructor, private `val`, generic, nested, in arrays; opaque; `Unit`; by-name, repeated, `using`; validation; `Method.invoke` widening shown and rejected by the runtime | 24 | pass | pass, identical | `Method.invoke(user, Integer 5)` for a `long` parameter returns 35 on both platforms; the runtime rejects it |
| 4 | Application exceptions unchanged: unchecked, checked, `Nothing`, NPE, inside a default getter | 5 | pass | pass, identical | NPE message is HotSpot-only (5.3) |
| 5 | Typed annotation instances from encoded arguments: defaults, nested annotations, class literals, enum values, arrays, arrays of nested annotations, method annotation | 6 | pass | pass, identical | built through the annotation class's registered constructor; arrays through `java.lang.reflect.Array` |
| 6 | Opt-in private constructor, method and field read/write; final field refused; private and protected without opt-in refused | 8 | pass | pass, identical | 4.4 |
| 7 | Closed world: member outside the metadata, type without metadata | 3 | pass | pass, identical message | the image's own report: 4.5 |
| 8 | Two modules in two JARs, index of one name, lazy per-class resources, all registered through `resources`; duplicate id | 5 | pass | pass, identical | class-path order: 4.6 |
| 9 | JDK proxies whose handler calls `method.invoke(target, args)`: generic bridge, covariant return in a trait, concrete trait method, trait `val` and `var`, value-class parameter, `equals`/`hashCode`/`toString` | 15 | pass | pass, identical | registrations: 4.7 |
| 10 | Method handles from the same members (`unreflect`, `unreflectConstructor`, `unreflectGetter`) | 5 | pass | pass, identical | no extra registration **[V]**; speed: 7.1 |
| 11 | Class initialisation (addendum 2): registry bootstrap, descriptor lookup, `runtimeClass`, member resolution, first call, companion, constructor default, one-argument `Class.forName` | 9 | pass | pass, identical | 4.8 |
| | **Total** | **128** | **128 pass** | **128 pass, 129 identical lines** | |

### 4.3 Validation (point 3)

`Method.invoke` widens: an `Integer` for a `long` parameter is accepted, on HotSpot and in the native image **[V]**.
The runtime rejects it before the call (`ArgumentTypeException: … parameter 'factor' expects long, got
java.lang.Integer`), as it rejects `null` for primitives and value classes, wrong reference types, wrong arity and a
wrong target. A primitive parameter accepts only its exact box. Value-class arguments are passed as boxed instances and
unboxed through the value class's own metadata (its accessor, also when that is name-expanded); results are boxed
through its constructor, also when that is private in Scala (it is public in bytecode) **[V]**.

### 4.4 Private access and JEP 500 (point 6)

With the class author's opt-in, the private constructor, the private method and the private `var`'s field are reached
with `setAccessible(true)`, on both platforms, under exactly the generated entries **[V]**. A private `val` is a
`private final` field; the runtime reads it and refuses to write it (`ReadOnlyPropertyException`). JEP 500 ("Prepare
to make final mean final", targeted at JDK 26) makes reflective writes to final fields warn and later fail unless the
application enables them **[Doc]**; variant B must never depend on it. Reading final fields and calling private
members with `setAccessible` is unaffected **[Doc]**. Classes on the class path are in the unnamed module; for a class in
a named module, `setAccessible` on private members additionally needs the package to be open to the runtime **[A]**
(not tested).

### 4.5 Closed world and what the native image reports (point 7)

The runtime refuses a member outside the metadata with the same message on both platforms
(`MemberNotFoundException: fx.domain.User has no method 'notRegistered' in the reflection metadata`). The native image's
own behaviour, from raw reflective calls with names the image builder cannot fold **[V]**:

| Raw call | HotSpot | Native image |
|---|---|---|
| `getDeclaredMethod("notRegistered")` on a registered type, method not registered | the method | **the method**: a type entry makes every declared member queryable |
| `Method.invoke` of that method | `"hidden"` | `MissingReflectionRegistrationError: Cannot reflectively invoke method 'public java.lang.String fx.domain.User.notRegistered()'`, with the JSON entry to add |
| `getDeclaredField("touched")`, then `Field.get` | `1` | query succeeds; `get` throws `MissingReflectionRegistrationError: Cannot reflectively read or write field …` |
| `Class.forName("java.util.zip.Adler32")` | the class | `MissingReflectionRegistrationError: Cannot reflectively access the class 'java.util.zip.Adler32'` |
| `classOf[Closed].getDeclaredMethod("peek")` with constant arguments, then invoke | `5` | **`5`**: the builder folded the lookup and registered it although no metadata names it |

Two consequences: a member that variant B enumerates through a registered type would be visible but not callable (the
mechanism of quarkusio/quarkus#58196, [Doc]), which rule 2 avoids; and a test that uses constant reflective lookups
proves nothing about the metadata (rule 7).

### 4.6 Discovery (point 8)

`getResources` returns both index resources in a native image, one per JAR, in the order of the class path at image
build time: `fx-fixture,fy-second`, and `fy-second,fx-fixture` with the JARs swapped **[V]**
(`part2-point8-classpath-reversed-native.txt`). The registry sorts by id, so its order is the same in both images and on
the JVM. A second index name present in two JARs with the same module id raises `RegistryConflictException` on both
platforms. The per-class resources are read on first use only; all of them are in the image because the generated
`resources` section names each one.

### 4.7 Which registrations a proxy handler with `Method.invoke` needs (point 9)

`ProxyMain` creates its targets with `new`, so the proxy machinery is the only reflection in it. Three images, each
with generated metadata that leaves one kind of entry out (`ablate.ps1`) **[V]**:

| Variant | Generated entries | Native image |
|---|---|---|
| full | proxy shapes, type entries, all member entries | all 16 lines pass |
| noMembers | proxy shapes and type entries; no `methods` entries for any `fx.px` class or trait (30 fewer methods registered) | all 16 lines pass, `equals`/`hashCode`/`toString` included |
| noShapes | all member entries, no proxy entries | creating either proxy fails: `MissingReflectionRegistrationError: Cannot reflectively access the proxy class inheriting ['fx.px.UserRepo']`; the JVM creates both |

So the proxy shape entry is the one registration the handler needs: the image builder makes every method of a
registered shape invocable through the `Method` objects the proxy passes, `Object`'s three included **[V]**. Without
the entry only the native image fails; the runtime therefore refuses unregistered shapes itself, on both platforms
(`UnregisteredProxyShapeException`), as AP0-P did.

The `Method` objects the handler received were the same on both platforms: `UserRepo.save(String)`,
`Base.save(Object)` for the call through `Base[String]`, `Base.describe()`, `Object.equals/hashCode/toString`, and
`Dog.self()Dog` also for the call through `Animal.self()` **[V]**. No bridge `Method` reached the handler, so the
oracle/graal#14824 situation did not arise. A value-class parameter arrives as its underlying `Double`, and
`Method.invoke` passes it on unconverted: with a direct `Method.invoke` the representation rule of 11.2 is not needed
for execution, only for interceptors that should see the descriptor representation.

### 4.8 Class initialisation (addendum 2)

`fx/init.scala` has objects whose initialisers write to a log; the conformance program prints the log after each
step (point 11). HotSpot and the native image give identical lines **[V]** (`part2-conformance-*.txt`):

| Step | Initialised |
|---|---|
| Registry bootstrap (`getResources`, index read) | nothing |
| Descriptor lookup (class resource read) | nothing |
| `runtimeClass`: `Class.forName(name, false, loader)` | nothing |
| Member resolution: `Class.forName(owner, false, …)`, parameter classes, `getDeclaredMethod` | nothing |
| First call on the object (`MODULE$` read through `Field.get`) | `Lazy$`, as a direct call would |
| Constructing `Holder` through its constructor | not its companion `Holder$`, as with `new Holder(1)` |
| A method of `Holder$` | `Holder$` |
| A constructor default whose getter lives in the companion | `WithDefault$`, as the direct call `new WithDefault()` would |
| For contrast: `Class.forName(name)` with one argument | `Eager$` at once |

The native image initialised nothing at build time: every initialiser ran at run time, at the same step as on
HotSpot **[V]**.

**Rule for the runtime.** Resolving a member never initialises a class: every class is obtained with
`Class.forName(name, false, loader)`, never with the one-argument form; resolution uses only `getDeclared…`, which
does not initialise; no static field is read before the first operation. Initialisation then happens exactly where a
direct call would cause it: reading `MODULE$` (`ObjectDescriptor.instance` or the first call on an object), a static
call, a constructor, a default getter in a companion. `Proxy.newProxyInstance` and `isInstance` do not initialise the
classes involved **[A]** (not separately logged).

A related native-image rule found on the way: `ClassLoader.getResources` of a name that no metadata registers throws
`MissingResourceRegistrationError` under `--exact-reachability-metadata`, where HotSpot returns an empty enumeration
**[V]** (diagnostic line of point 11; first run of `bench first` in the native image). A program without any module
would therefore fail at registry bootstrap. The runtime JAR registers its own index name
(`runtime/resources/META-INF/native-image/fx/scala-ee-reflection-runtime/reachability-metadata.json`, one `glob`); the
size baseline of 7.3 starts with an empty registry on that registration **[V]** (`part3-size-summary.txt`). This is the resource
counterpart of the `ServiceLoader` anchor provider of 13.2.

---

## 5. Behaviour that differs from the current design or the architecture's error model

### 5.1 Unavoidable in variant B

| Topic | Architecture (variant A) | Variant B, observed | Marker |
|---|---|---|---|
| G3, ADR-007 | No reflective invocation; `Method.invoke`, `Class.forName`, `getDeclared…`, `java.lang.reflect.Array`, `MethodHandles.lookup` forbidden | These are the execution path. The forbidden-API scan of 13.5 would have to be replaced by "only the runtime's execution package may use them" | [V] |
| 13.1 rule 4, 13.1 rule 5 | No resources at run time; no class loading by name | Index and class metadata are resources; every owner and parameter class is loaded by name | [V] |
| ADR-005 | `ServiceLoader` providers | `getResources` of a well-known name. The runtime JAR registers that name itself; with it a native image without any module starts with an empty registry, without it the image throws `MissingResourceRegistrationError` at bootstrap (4.8) | [V] |
| ADR-024, alternatives | "resource files (need resource registration in native images and I/O at run time)" rejected | Resource registration is generated and works; the I/O is one read per index and per described class | [V] |
| ADR-008, 10.6 | Accessibility enforced by the compiler | Enforced by the runtime's policy only; `protected` and `private[pkg]` are public in bytecode | [V] |
| 3.2 "Correctness of generated code: type-checked" | The compiler is the oracle | The class file is the oracle (rule 1). It confirms that the named JVM member exists with that descriptor, kind and access; it cannot confirm that it is the member the Scala view describes (two overloads with identical erasure cannot exist, but a generator bug that swaps two members with different descriptors would pass the check) | [V] for the oracle, [A] for the limit |
| G6 | Identical behaviour by construction: dispatch needs no metadata | Identical only if the generated registrations are complete. The runtime refuses everything outside the metadata first, on both platforms, so the one native-only failure mode left is a missing registration of a described member. With generated entries it did not occur; entries left out on purpose fail only in the native image (4.5, 4.7) | [V] |
| 10.3 by-name | Needs `ByNameCall` in generated code | A `Function0` is passed straight to the by-name parameter | [V] |
| 11.2, 11.3 | Value-class conversion at the proxy boundary; key table to the dispatcher index | Not needed to execute; still needed to give interceptors a `Member` and the descriptor representation | [V] |
| 13.1 rule 3 | No `Array.newInstance` | `newArray` and annotation arrays use `java.lang.reflect.Array.newInstance`; works with the array type registered | [V] |
| Bridges (oracle/graal#14824) | n/a | Lookup by exact parameters returns the non-bridge on both platforms; the runtime refuses a resolved method whose result type differs from the metadata. The bridge is reached by virtual dispatch through the supertype's member (`Animal.name` on a `Dog`) | [V] |

### 5.2 Error model (7.5)

Kept: no `InvocationTargetException` is visible; `ArgumentCountException`, `ArgumentTypeException`,
`InaccessibleMemberException`, `NotInvocableException` with the build-time reason, `MemberNotFoundException`,
`UnknownTypeException`, `ReadOnlyPropertyException`, `RegistryConflictException` and `UnregisteredProxyShapeException`
all arise with identical messages on both platforms **[V]**. The bridge guard (`MetadataAbiException` when a resolved
method's result type differs from the metadata) never fired: lookup by exact parameters returned the non-bridge
everywhere **[V]**. Checked exceptions of application
code pass unchanged because the runtime rethrows the cause **[V]**. A missing registration in a native image surfaces as
`MissingReflectionRegistrationError` (an `Error`, not a `ReflectionException`); with rule 1 and generated entries it did
not occur outside deliberate tests **[V]**.

### 5.3 Platform differences seen

* The helpful `NullPointerException` message (JEP 358) exists on HotSpot only: `Cannot invoke "String.length()" because
  "s" is null` versus `null` **[V]**. It concerns the application's exception text, not reflection; the conformance
  line compares the class and prints the message as a diagnostic.
* `getResources` order follows the class path, which differs between images built from differently ordered class
  paths (4.6) **[V]**.

### 5.4 The SPI of 10.1 as a reflective implementation (addendum)

The spike's runtime has another shape: descriptor objects (`Member`, `Property`) that each resolve and cache one JVM
member, not a `ClassMetadata` with index-based operations. It was not rewritten. Assessment **[A]**, from the spike:

| `ClassMetadata` operation (10.1) | Reflective implementation, from the class's metadata resource | Spike code that does it today |
|---|---|---|
| `construct(index, args)` | constructor `index` → `Constructor.newInstance` | `Member.newInstance` without its validation |
| `get`, `set(index, …)` | property `index` → getter or setter `Method.invoke`; with opt-in a field | `Property.get`, `Property.set` |
| `update(index, target, value)` | `copy` with `copy$default$N` for the other arguments | `Property.updated` |
| `invoke(index, target, args)` | method `index` → `Method.invoke` | `Member.invoke` without its validation |
| `constructWithDefaults`, `invokeWithDefaults(…, defaults: Long)` | default getters for the bits set, earlier lists' values as arguments | `invokeWithDefaults` with a sentinel instead of a bit mask |
| `instance` | `MODULE$` through `Field.get` | `ClassDescriptor.instance` |
| `annotationInstance(index)` | annotation `index` built from its encoded arguments | `Annotation.instance` |
| `newArray(length)` | `Array.newInstance` | `ClassDescriptor.newArray` |
| `encoded`, `classes` | the resource text; `Class.forName(name, false, loader)` per token, lazily | `Rec.read`, `Jvm.classFor` |

So one generic class, instantiated per described class from its resource, could implement `ClassMetadata`, and the
descriptors above the SPI would not change, under three conditions: both backends take member indices from the same
encoded specification (ADR-024 already puts them there); the reflective implementation performs the representation
work that compiled dispatch code gets from the compiler (value-class boxing and unboxing, `()` for `Unit`, by-name
`Function0` passed through, no `Array[Any]` casts) and unwraps `InvocationTargetException`; and it refuses, with the
recorded reason, every member the dispatcher backend would not have an index for, so that the two backends agree on
what is invocable (3.5). Argument validation stays above the SPI, where 10.1 puts it. What does change is below the
SPI: `MetadataModule` and its `ServiceLoader` registration give way to `getResources`, and `newProxyInstance(shape, h)`
needs a proxy registration instead of a constant interface array.

---

## 6. GraalVM behaviour met, with the registration that worked

| Behaviour | Seen here | Registration that worked |
|---|---|---|
| A `type` entry makes all declared members queryable, only listed members invocable (the mechanism behind quarkusio/quarkus#58196) | yes, 4.5 **[V]** | one `methods`/`fields` entry per member actually invoked; never enumerate |
| A method entry cannot name a result type; a bridge with the same name and parameters is not registered (oracle/graal#14824) | not hit: variant B never asks for the bridge **[V]**; the issue itself [Doc] | the non-bridge entry from TASTy; the bridge is reached by virtual dispatch |
| Reflective lookups with constant arguments are folded and registered by the builder | yes, 4.5 **[V]** | none needed; a trap for tests (rule 7) |
| Proxy shape entry registers the shape's methods for invocation | yes, 4.7 **[V]** | `{"type": {"proxy": ["fx.px.UserRepo"]}}` |
| `Class.forName` of an array type, `Array.newInstance` | works **[V]** | `{"type": "fx.domain.User[]"}`, `{"type": "java.lang.String[]"}`, `{"type": "int[]"}` |
| Several resources of one name in several JARs | all returned, class-path order **[V]** | `{"glob": "META-INF/scala-ee-reflection/module.index"}` in each JAR's metadata |
| Method handles about 40 times slower than core reflection in a native image (oracle/graal#14445) | yes: 29 to 130 times `Method.invoke` for the generic shape, 2 to 3 times for an exact constant handle (7.1) **[V]** | no registration helps; the handles worked under the same entries (point 10) |
| `getResources` of a name no metadata registers | throws `MissingResourceRegistrationError`; the JVM returns an empty enumeration **[V]** (4.8) | the runtime JAR registers its index name (one `glob`) |
| `"condition": {"typeReached": …}` on precise entries | accepted; unreached costs nothing; a condition type that is on no class path drops the entries without a warning **[V]** (7.4) | conditions on a marker that the reflection backend reaches first |
| "The build process encountered 2 warnings" without printing them | yes, as in AP0 **[V]** | not identified |

---

## 7. Part 3: first numbers

Indicative, not the comparison: one Windows machine that other sessions used for builds at the same time, simple
timed loops, no JMH.

### 7.1 Cost per call, warm

**Method** (`bench/Bench.java`, **[V]**): each variant runs in rounds of at least 100 ms; 5 warm-up rounds, then 9
measured rounds; the median ns per call is reported. Results feed a sink; constructor results are stored in a static
field, so allocation cannot be removed and no identity hash is computed. Reflective arguments are pre-boxed arrays
reused across calls. "constant": the `Method` or `MethodHandle` sits in a `static final` field the JIT can fold;
"holder": loaded from an ordinary object field, as a framework that caches members in descriptors does; "generic MH":
`unreflect` → `asSpreader` → `asType((Object, Object[])Object)`, called with `invokeExact`, the shape a framework
caches; "runtime": the spike's `Member.invoke`/`newInstance`/`Property.get` with validation and adapters, arguments as
varargs. Target `fx.domain.User` (`zero()`, `one(Int)`, `four(Int, Int, Int, Int)`, getter `name`), constructors of
`fx.ctors.Empty` and `fx.ctors.Primary(Int, String)`. HotSpot is Oracle GraalVM 25.3.4.1 with its default Graal JIT
and with C2 (`-XX:-UseJVMCICompiler`); the native image is built from the same class path with the generated metadata.

| ns per call | HotSpot, Graal JIT | HotSpot, C2 | Native image |
|---|---|---|---|
| 0 args: direct / `Method.invoke` constant / holder | 0.00 / 0.39 / 6.0 | 0.00 / 0.42 / 6.4 | 0.34 / 13.0 / 13.0 |
| 0 args: exact MH constant / generic MH holder | 0.00 / 4.0 | 0.00 / 4.2 | 28.4 / **378.9** |
| 0 args: runtime `Member.invoke` | 17.5 | 27.1 | 45.4 |
| 1 arg: direct / `Method.invoke` constant / holder | 0.14 / 1.7 / 7.4 | 0.25 / 1.6 / 7.7 | 0.93 / 13.6 / 13.3 |
| 1 arg: exact MH constant / generic MH holder | 0.14 / 5.0 | 0.25 / 5.1 | 36.9 / **917.1** |
| 1 arg: runtime `Member.invoke` | 18.0 | 33.9 | 46.9 |
| 4 args: direct / `Method.invoke` constant / holder | 0.14 / 2.7 / 10.6 | 0.25 / 3.0 / 10.0 | 0.86 / 15.5 / 15.4 |
| 4 args: exact MH constant / generic MH holder | 0.14 / 6.7 | 0.25 / 6.9 | 51.7 / **2,025.4** |
| 4 args: runtime `Member.invoke` | 25.5 | 43.9 | 59.0 |
| `new Empty()`: direct / `Constructor.newInstance` / generic MH / runtime | 6.1 / 12.4 / 9.7 / 19.9 | 6.7 / 11.5 / 10.4 / 30.7 | 2.2 / 7.4 / 131.9 / 34.1 |
| `new Primary(i, "x")`: direct / `Constructor.newInstance` / generic MH / runtime | 6.7 / 13.2 / 10.5 / 22.2 | 7.1 / 15.9 / 11.8 / 46.4 | 2.5 / 9.1 / 774.2 / 42.7 |
| Getter: direct / `Method.invoke` / generic MH / runtime `Property.get` | 0.00 / 7.1 / 4.0 / 19.1 | 0.01 / 7.5 / 4.5 / 29.0 | 1.4 / 7.9 / 282.4 / 48.3 |

Evidence: `part3-hotspot-graal.txt`, `part3-hotspot-c2.txt`, `part3-native.txt` **[V]**. Observations:

* **Core reflection** from a cached, non-constant `Method` costs 6 to 11 ns on HotSpot and 13 to 16 ns in the native
  image; `Constructor.newInstance` 7 to 16 ns. A constant `Method` folds on HotSpot (0.4 to 3 ns) but not in the image.
* **The spike's runtime** adds 11 to 15 ns on the Graal JIT, 20 to 34 ns on C2 and 30 to 45 ns in the native image on
  top of `Method.invoke`: status check, receiver check, validation per argument, varargs `Seq`, result adaptation. Its
  first version parsed the descriptor and loaded the parameter classes on every call: 19, 46 and 126 ns on the Graal
  JIT, 348 ns for the two-argument constructor (`part3-round1-*.txt`). A per-member plan computed once fixed that; the
  runtime's design matters more than the reflective call.
* **Method handles in a native image** confirm oracle/graal#14445 on this machine: the generic handle, the shape a
  framework caches, costs 379 to 2,025 ns, 29 to 130 times `Method.invoke`; even an exact handle in a `static final`
  field costs 28 to 52 ns. On HotSpot method handles are the fastest reflective path (4 to 7 ns generic). **Variant C
  is therefore not viable for native images on GraalVM 25.3 as measured**, unless the issue is fixed.
* For orientation only, not the same operation: AP0-P measured variant A's framework proxy at 7.2 ns (Graal JIT),
  11.0 ns (C2) and 10.0 ns (native) per proxied call (11.8). Variant B's runtime call through reflection lands at
  18 to 26 ns on the Graal JIT and 45 to 59 ns in the native image.

### 7.2 First call

Seven fresh processes each; medians, `Bench first` **[V]** (`part3-first-hotspot.txt`, `part3-first-native.txt`):

| | HotSpot | Native image |
|---|---|---|
| `Class.forName` + `getDeclaredMethod` | 17 µs | 0.1 µs |
| First `Method.invoke` of that method | 1,200 µs | 8.2 µs |
| Second `Method.invoke` | 6.6 µs | 1.0 µs |
| Lookup and first invoke of another method | 622 µs | 1.2 µs |
| Empty registry (runtime and Scala collections loaded, no index found) | 102,459 µs | not run: an unregistered name throws in the image (4.8) |
| Registry over the two fixture modules (index read and parsed) | 33,297 µs | 643 µs |
| First descriptor (class resource read and parsed) and method lookup | 11,663 µs | 430 µs |
| First runtime call (resolution, plan, first invoke) | 5,908 µs | 126 µs |
| Second runtime call | 29 µs | 0.3 µs |

On HotSpot the first `Method.invoke` of each method costs 0.6 to 1.2 ms: since JEP 416 it spins a method-handle based
accessor. A cold registry costs about 136 ms before the first descriptor, three quarters of it class loading of the
runtime and the Scala collections it uses. AP0's variant A measured 78.8 ms for an empty registry and 210 ms for 1,112
classes on HotSpot (14.4); the programs differ, but both variants pay HotSpot start-up costs of the same order.
In the native image everything stays below 1 ms.

### 7.3 Native executable size, synthetic module

`size.ps1` **[V]** (`part3-size-summary.txt`, `part3-size-builds.txt`). The synthetic module of
`scripts/GenerateSynthetic.java` with 1,000 classes (1,104 described classes, 20,518 members); the sources were merged
into one file per package, because 1,000 files exceed the Windows command-line limit of scala-cli's compiler launch.
The program (`sizeapp/SizeMain`) references no application class: it activates the reflection backend, loads the
registry and, if possible, describes `synth.p5.C0501`, constructs it and calls `greet("hi", 2)`.

| Variant | Executable | vs baseline | Code area | Image heap | Reachable methods | Run |
|---|---|---|---|---|---|---|
| baseline: no module metadata, no registrations | 14,331,904 B (13.67 MiB) | | 6.52 MiB | 6.75 MiB | 19,414 | empty registry, no error |
| resources only (index and 1,104 class resources registered) | 25,346,048 B (24.17 MiB) | +10.50 MiB | 6.52 MiB | 17.25 MiB | 19,414 | registry of 1,104 classes; the call fails: `MissingReflectionRegistrationError` |
| registrations only (14,450 member entries) | 28,917,760 B (27.58 MiB) | +13.91 MiB | 14.20 MiB | 12.63 MiB | 37,826 | the class resource fails: `MissingResourceRegistrationError` |
| **full: variant B** | **39,407,616 B (37.58 MiB)** | **+23.91 MiB** | 14.20 MiB | 22.63 MiB | 37,826 | `hixx` |

* **Growth: 23.9 MiB for 1,104 described classes, 22.2 KiB per class.** AP0 measured 45.56 MiB and about 41 KB per
  class for variant A with specifications as code (14.4, `docs/ap0/report.md` 6.4); ADR-024's budget for variant A is
  12 KB per class. As in AP0, the growth includes the application code that the registrations make reachable (19,414
  to 37,826 methods); without them the synthetic classes are dead code.
* **Where it goes:** the metadata resources add 10.5 MiB of image heap, which is the spike's verbose text format
  (10.13 MiB of resources, display strings and flags in every record); the registrations add 7.7 MiB of code and
  5.9 MiB of heap (reflection metadata and reachable application code). A compact encoding, as ADR-024 plans for
  variant A's string constants, would cut the first part; the second is what precise registration of 14,450 members
  costs.
* **Build:** 22 to 41 s per image, peak RSS 1.9 to 2.7 GiB (AP0's variant A: 38.0 s and 5.61 GiB at 1,112 classes), on
  a machine shared with other builds.
* **Start-up of the full variant**, five fresh processes each (`part3-size-startup.txt`): registry over 1,104 classes
  80.5 to 91.6 ms on HotSpot (median 88.4 ms) and 1.26 to 1.33 ms in the native image (median 1.31 ms); first
  descriptor, construction and call 33.2 to 35.8 ms on HotSpot, 0.69 to 0.92 ms in the image. AP0's variant A: 210.4 ms
  and 1.64 ms for registry bootstrap at 1,112 classes (14.4); the programs differ.

### 7.4 Backend-neutral JARs (addendum 3)

If one JAR serves a reflection backend and a generated-dispatcher backend, its registrations must cost nothing in an
image that never uses reflection. Same synthetic module and program shape; `SizeMainNoBackend` is the program without
the activation of the reflection backend **[V]** (`part3-size-summary.txt`):

| Variant | Program | Executable | Run |
|---|---|---|---|
| (a) every entry `"condition": {"typeReached": "rt.ReflectionBackend$"}`, marker reached | `SizeMain` | 39,415,808 B (full + 8 KiB) | works, identical to full |
| (a) same JAR, marker never reached | `SizeMainNoBackend` | 14,331,904 B | registry finds the index (the runtime's own registration is unconditional); the class resource fails: `MissingResourceRegistrationError` |
| reference for the line above: no module metadata | `SizeMainNoBackend` | 14,340,096 B | empty registry |
| (a) condition on `rt.AbsentMarker`, a type on no class path | `SizeMain` | 14,327,808 B | builds **without any warning**; every entry is dropped; the call fails at run time |
| (b) JAR without registrations; one JSON aggregated by the application build | `SizeMain` | 39,399,424 B (full − 8 KiB) | works, identical to full |

* **(a) Conditions are accepted on precise entries**: type-only entries, `methods`, `fields`, proxy entries and
  resource globs, 3,216 entries, no build error or warning with GraalVM 25.3.4.1 **[V]**
  (`sample-reachability-metadata-conditional-excerpt.json.txt`). graalvm-reachability-metadata#10117 concerns
  conditions combined with bulk flags **[Doc]**, which variant B never emits; not tested here.
* **(a) Unreached costs nothing**: the image without the marker is the size of its reference within one 8 KiB page,
  with the same 19,411 reachable methods **[V]**. Reached, it is the full image within 8 KiB.
* **(a) Two traps.** A marker that does not exist removes every registration silently, and the failure shows only at
  run time in the native image **[V]**; the generator must check that the marker type exists on the class path it
  builds for. A reflective access before the marker is reached throws like a missing registration **[Doc]**; the
  marker must therefore be a type that the reflection backend's own entry point reaches before its first access (in
  the spike, `ReflectionBackend.activate()` runs first), not an application class.
* **(b) Aggregation works from the resources alone.** `aggregator/aggregate.scala` reads every module JAR's index and
  class resources and writes one `reachability-metadata.json`: 2,111 types, 14,109 method entries, 101 field entries,
  1,105 resources, the same 3,216 entries as the generator's per-JAR file after normalisation **[V]**
  (`sample-reachability-metadata-aggregated-excerpt.json.txt`). It needs neither TASTy nor class files. An application
  that does not use reflection simply does not run it, and its image is the baseline.
* **Choice:** (a) keeps each JAR self-describing and needs no application build step, at the price of a marker name
  that must be right; (b) needs a build step but leaves nothing in the JARs to go wrong. Both meet the requirement.

---

## 8. Findings that concern variant A as well

1. **`Symbol.signature` disagrees with the back end for `Array[V]`** of a value class `V`: `[D` versus
   `[Lfx/values/Meters;` **[V]**. The key derivation of 11.3 ("keys from `Symbol.signature`") would give a wrong JVM key
   for a proxied trait method with such a parameter **[A]**; the AP0-P fixture had no such member.
2. **`@targetName` on a `var`**: Scala 3.9.0 emits an empty setter. `counter_$eq(int)` is a bare `return`, the getter
   reads the renamed field, and a plain Scala assignment `n.counter = 9` leaves 0 **[V]** (`javap`, conformance line
   "@targetName var"). A compiler bug, independent of reflection; worth a Scala issue.
3. **`Symbol.annotations` lists annotations in reverse source order** **[V]**; 8.5 promises source order. The spike
   sorts by source position.
4. **Out-of-order named arguments of a nested annotation** arrive as a block that binds each argument to a local `val`,
   omitted ones as default-getter references in those vals **[V]** (`@Note("n", new Entity(level = Level.High, weight = 3))`).
   The extractor of 8.6 has to resolve the block.
5. **Parameterless members have no erased result in `Symbol.signature`** **[V]**. Variant A does not need it (the
   compiler types the call); variant B needs it only for the bridge check, and the generator's own erasure agreed with
   the class files after the fixes of 3.2.
6. **Default getters of constructors** are named `$lessinit$greater$default$N` already in TASTy; the synthetic `apply`
   of a case class has no default getters of its own and reuses the constructor's **[V]**.

---

## 9. Open issues

1. **Linux.** Everything ran on Windows 11 only.
2. **Other Scala versions.** The back-end rules of 3.2 (name expansion, getter elision, enum layout, the empty
   `@targetName` setter) are facts about Scala 3.9.0. The verifier turns a changed rule into "not executable" at build
   time, not into a run-time failure, but every Scala release needs the fixture run again. 3.10.1 was not tried.
3. **Named modules.** All classes were on the class path (unnamed module). For classes in a named module,
   `setAccessible` on private members needs the package opened to the runtime **[A]**. Not tested.
4. **JEP 500 on JDK 26.** Only JDK 25 was used; the runtime never writes final fields, so no change is expected **[A]**.
5. **Interception.** Point 9 used a handler that calls `method.invoke` directly. The interceptor chain of 11.2, the
   table from `Method` to member that gives interceptors a `Member`, and the value-class conversion for interceptors
   were not built. Their key derivation has the `Array[ValueClass]` problem of section 8.
6. **Build time and incremental builds.** Section 7.3 gives the generator's time on the synthetic module; the
   comparison with variant A's second pass, incremental edits and the sbt integration belong to AP0-R.
7. **Typed annotation instances and proxies under conditional registrations** (7.4) were not run: the size program
   uses neither. The conditions apply to their entries in the same way **[A]**.
8. **Duplicate detection** ran with a second index name present in two JARs, through the same code path as the real
   name **[V]**; two copies of the real index name with one id in one image were not built.
9. **Benchmark method.** Timed loops on one shared machine, no JMH, monomorphic call sites only; the numbers are
   indicative.
10. **HotSpot first-call cost with an AOT cache** (JEP 483, 514, 515) was not measured.
11. **Annotations** were extracted from classes and members; annotations on constructor parameters, fields and types
    (8.4) were not.
12. **The runtime's call path** is a spike: one plan per member, validation and boxing through `Seq` (7.1). How far a
    production runtime can close the gap to plain `Method.invoke` was not explored.

---

## 10. Evidence

| File | Content |
|---|---|
| `part1-first-run-matrix.txt`, `part1-first-run-members.tsv.txt` | First generator run, with the 37 mismatches |
| `part1-matrix.txt` | Final matrix per category, verdict counts, erasure cross-check, class-file members without reference |
| `part1-members.tsv.txt` | Every member: categories, derivation, derived reference, class-file member, reason |
| `part1-verdicts.tsv.txt`, `part1-classfile-extras.tsv.txt`, `part1-erasure-check.tsv.txt` | Verifier output and the erasure cross-check |
| `part2-conformance-jvm.txt`, `part2-conformance-native.txt`, `part2-native-build.txt` | Conformance on both platforms and the image build |
| `part2-point8-classpath-reversed-native.txt` | Point 8 with the JARs swapped |
| `part2-point9-ablation-full.txt`, `-noMembers.txt`, `-noShapes.txt` | Point 9 registration ablation |
| `sample-*.json`, `sample-*.txt` | Generated metadata: fixture JSON, module index, class metadata of `fx.domain.User`, excerpts of the conditional and the aggregated JSON |
| `part1-synthetic-matrix.txt` | Part 1 on the synthetic module (1,104 classes) |
| `part3-hotspot-graal.txt`, `part3-hotspot-c2.txt`, `part3-native.txt` | Cost per call, round 2 (runtime with call plan) |
| `part3-first-hotspot.txt`, `part3-first-native.txt` | First-call cost, seven processes each |
| `part3-round1-*.txt` | Round 1, before the runtime's call plan |
| `part3-size-summary.txt`, `part3-size-builds.txt`, `part3-size-startup.txt` | Size, image statistics and run output of the nine images; start-up of the full variant |
