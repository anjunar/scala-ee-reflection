# Phase 6a-P: proxies, the index and the CDI requirements before the freeze

| | |
|---|---|
| Date | 2026-12-03 |
| Scope | Phase 6a, part P (session 6a-P of `docs/ARCHITECTURE.md` 18, phase 6): `Reflection.ofInstance` with generated proxies (1), proxy reasons once in the index (2), the form selection of class proxies (3), the CDI requirements RR-3, RR-12, RR-15 (Q-43), RR-19, RR-21 (Q-45), RR-24, RR-28 and RR-29 (4), the open points of 11.7 of `docs/proxies/generated-proxies.md` (5), the leftovers of phase 5 (6); the budgets of 14.4 |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3 (JDK 25), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the static set), Scala.js with Node.js as in the Scala.js core, Scala Native linked |
| Branch | `claude/phase6a-proxies-468b73`, cut from `master` at `5345ed4` (ABI 4, generated proxies and phase 4 merged); commits in section 12 |
| Status | Items 1 to 6 built; every check of section 9 green at `4edd4b5` on Windows, with Scala 3.9.0 and 3.10.1; the budgets of 14.4 met (10). `master` `a5ecf08` (revision 11, parts X and T) merged into this branch, every check green again at `6624c38` (13). Not merged into `master` |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/proxies-index/`](evidence/proxies-index/) as
`.txt` files. `docs/ARCHITECTURE.md`, `docs/architecture-0.9-decisions.md`, every earlier report and its evidence,
`spikes/**` and the other repositories were not changed; the CDI draft (`scala-ee-cdi/docs/ARCHITECTURE.md`, its
requirements table, rows RR-1 to RR-30) was read only. Nothing was merged into `master`. `publishLocal` wrote only into
a scratch Ivy home of this work. Every decision of this report was taken by this session as recommended, on the owner's
instruction of 2026-12-03 ("decided as recommended, owner's instruction of 2026-12-03"); they are listed with the
rejected alternative in 11.1.

Index and codec changes are additive under ABI 4 (format 2): a reader of before skips every record this work adds, and
no ABI or format version was raised. The records are listed in section 8 for the merge with part T, which reserved a
*class-specification* record `x K`; since the merge (13) the index record of this work that names a chosen constructor is `x I`, so that each sub-tag has one meaning.

## 1. Result

| Item | Result | Where; evidence |
|---|---|---|
| 1. `Reflection.ofInstance` with generated proxies | **Built** **[V]**: an intercepted instance (S4) and a delegating class proxy (S5) give the bean class's descriptor, also while an S4 constructor runs; a trait proxy gives `None`; `ProxyFactory.proxyShapeOf(value)` names the shape of a delegating proxy. Check 21 on the JVM, in a native image, on Node.js and in the Scala Native link | 2; `final-phase5-checks-jvm.txt`, `final-phase5-checks-native.txt`, `final-phase5-checks-js.txt`, `final-phase5-checks-scala-native.txt` |
| 2. Reasons once in the index | **Built** **[V]**: each reason text is a symbol of the index's symbol table, referenced by `x Q`, `x U`, `x V`; the reader still accepts `x q`, `x u`, `x v`. Index size before and after in 3 | 3; `index-size.txt`; codec tests in `final-verify-static.txt` |
| 3. Form selection of class proxies (CDI RR-30) | **Built** **[V]**: `@proxied(optional, delegating = true, intercepted = true)`; a class gets the union of the forms its requests need. Native size per class before and after in 4 | 4; `size-classes-*.txt`, `final-phase5-negative.txt`, `final-phase5-checks-jvm.txt` |
| 4. RR-3 | **Built** **[V]**: a class result type without proxyable trait gets its delegating class proxy (S5), also when the class is of another module (check 22, 23) | 5.1 |
| 4. RR-12 | **Built** **[V]**: `<module>.positions` beside the build manifest, `SourcePositions` in the API (scripted test `reflection/proxy-shapes`, unit tests) | 5.2 |
| 4. RR-15, Q-43 | **Built, Q-43 answered yes** **[V]**: a JDK interface named in `reflectionAdopt` is described from its class file; `java.io.Closeable` is proxied and intercepted (check 29), `java.sql.Connection`'s proxy is generated and compiled (negative module) | 5.3 |
| 4. RR-19 | **Built** **[V]**: R150, an info, names the self-invocations a delegating proxy does not intercept | 5.4 |
| 4. RR-21, Q-45 | **Built, Q-45 answered yes** **[V]**: `optional` on `@proxiedResult` and `@proxiedParameter`; R136 and R137 become infos | 5.5 |
| 4. RR-24 | **Built** **[V]**: `ClassRegistry.memberAnnotatedWith[A]` and `memberMetaAnnotatedWith[A]` from the index (`x w`, `x M`), check 28 | 5.6 |
| 4. RR-28 | **Built for a public constructor** **[V]**: `@proxiedConstructor`, on a constructor or on an annotation class such as `@Inject`, chooses the constructor of both class proxies (check 27). A protected primary constructor is not supported (11.1, P-16) | 5.7 |
| 4. RR-29 | **Built** **[V]**: the build manifest records the members of described classes that another module's generated class can extend (`c` records); a class with a described base class of another module gets both class proxies (check 23) | 5.8 |
| 5. Open points of 11.7 | **Built or decided** **[V]**: S5 refused over another instance's private state; the inertness rules closed, one negative fixture per expression form; placeholders for value-class, by-name, repeated, `using` and own-module opaque parameters (check 24); extension methods and abstract givens proxied, given aliases diagnosed (check 25); `js.Any` types diagnosed; proxies not serializable (check 26, R151) | 6 |
| 6. Leftovers of phase 5 | **Built** **[V]**: one shape registered by two modules is one shape, the first module's (check 30); `reflectionProxyShapes` in the scripted test `reflection/proxy-shapes` | 7; `scripted-proxy-shapes.txt` |

The criteria of section 19 for phase 6 as a whole are not this part's: the benchmarks and budgets of 14.4 are measured
here for this part's changes (10), the experimental features of 16.5, the freeze, Q-2, the native-image notes of 13.2,
the guides and the release belong to 6b and 6c.

| Requirement of every phase (19) | Result | Evidence |
|---|---|---|
| The conformance suite green on the JVM and in a native image | **Met** **[V]**: the conformance suite and the suites of phases 1, 4 and 5 on the JVM and in a native image, result lines identical; the phase-5 suite also on Node.js and in the Scala Native link | 9; `final-verify-static.txt`, `final-phase5-checks-{jvm,native}.txt`, `final-phase5-platforms.txt` |
| On Linux and Windows | **Met** **[V]**: every check of 9 on Windows; the CI jobs on `ubuntu-latest` and `windows-latest` | 9 (CI row) |
| For Scala 3.9 LTS and the current Next release | **Met** **[V]**: `verify-static` with 3.9.0 and with 3.10.1 (golden test against the oracles of 3.9.0), no failed step | `final-verify-static.txt`, `final-verify-static-3.10.1.txt` |
| No new forbidden-API finding | **Met** **[V]**: 0 violations, 14 exempt findings as on `master`; 0 `invokedynamic` constants in the generated code of every module, after the fix of 9 (1) | `final-forbidden-api-scan.txt` |
| Every unsupported construct of the part covered by a negative test | **Met** **[V]**: R130 to R139 and R150 to R153 in the negative module, one fixture per non-inert expression form | `final-phase5-negative.txt` |
| The budgets of 14.4 | **Met** before and after **[V]**: every budget, metadata alone 399.1 bytes per member on the synthetic module and a median of 424.5 on the realistic one | 10; `measure-*.txt`, `realistic-measurements-*.txt` |

## 2. Item 1: `Reflection.ofInstance` with generated proxies

Before this work `Reflection.ofInstance` looked a value's class up in the registry and fell back to the superclass only
for enum cases, so every generated proxy gave `None`: an S4 instance is a generated subclass of the bean class, an S5
proxy a generated subclass that delegates, a trait proxy a generated class implementing the shape's traits **[D]**
(`scala-ee-reflection-api`, `Reflection.scala` at `5345ed4`).

**Semantics (P-1).** An intercepted instance (S4) and a delegating class proxy (S5) give the descriptor of the class the
generated class extends, the bean class. The runtime reads it from `getSuperclass` of the generated class, so it makes
no call on the proxy: it answers while an S4 constructor runs (the handle is not set yet) and for a target-less S5
proxy, and it never calls the `TargetSource`. A trait proxy gives `None`: its class extends `Object`, its shape may name
several traits, and `ofInstance` names the class a value is an instance of, as `isInstance` does. The way from a proxy to
its shape is the proxy API: **`ProxyFactory.proxyShapeOf(value)`** (P-2) gives the shape of a delegating proxy, trait or
S5, contextual or target-less, and `None` for an S4 instance, a plain value and an S4 instance under construction. With
`isProxy` a framework now tells a client proxy (`proxyShapeOf` defined), an intercepted instance (`ofInstance` defined
and `isProxy` true, no shape) and a bean apart.

Check 21 of the phase-5 suite asserts each case: S4 after and during construction, S5 with a fixed and with a
contextual target and target-less, a trait proxy of one and of two traits, a plain instance **[V]** (`final-phase5-checks-jvm.txt`, `final-phase5-checks-native.txt`, `final-phase5-checks-js.txt`).

## 3. Item 2: reasons once in the index

The index of a module carried every proxy reason as text in its records `x q` (not proxyable), `x u` (no intercepted
subclass) and `x v` (no delegating class proxy); the realistic module's module class carried 7.3 KB of such text for its
45 sealed traits, mostly the same sentence **[D]** (`ARCHITECTURE.md` 10.9, Q-44). Decided before this work: each text
once in the string table, under ABI 4 (11.7 (2) of `docs/proxies/generated-proxies.md`, the main session's decision of
2026-12-03).

As built (P-3): each distinct reason text is a symbol of the index's symbol table, interned after every symbol of
before, so no existing symbol number moves; the records `x Q nat`, `x U nat`, `x V nat` reference it. The writer
writes only the new form; the reader accepts both, so an index of an older generator still decodes. A reader of before
skips the new records and reports "no reason recorded", which costs only the message. Codec round trips for both forms
are in `ProxyCodecSuite` **[V]** (`final-verify-static.txt`, unit tests).

Measured on the generated `Module.scala` and `Module.class` of both snapshots (the realistic and synthetic modules have
the same sources before and after) **[V]** (`index-size.txt`), in bytes:

| Module | Index before (`5345ed4`) | After (`52150e6`) | Reasons before (`x q/u/v` text) | Reasons after (`x Q/U/V` and their symbols) | Member-annotation records added (`x w`, `x M`, 5.6) | `Module.class` before → after |
|---|---|---|---|---|---|---|
| Realistic (1,088 classes, 45 sealed traits) | 102,742 | 100,355 | 5,175 | 518 (405 + 113, one distinct text) | 2,270 | 183,883 → 181,496 |
| Synthetic (1,112 classes, no proxy reasons) | 82,153 | 82,163 | 0 | 0 | 10 | 147,971 → 147,981 |
| Size harness, 100 open classes | 49,301 | 49,305 | 0 | 0 | 4 | 62,051 → 62,055 |

On the realistic module the reasons shrink by 4,657 bytes, 90 %: its 45 sealed traits share one reason text. With
the member-annotation records the index is 2,387 bytes smaller, and so is the module class. Q-44 (a reason code
instead of the text) is answered by this: the text stays readable, and each distinct text costs its bytes once per
module.

## 4. Item 3: the form selection of class proxies (CDI RR-30)

Decided before this work: the request can name the forms, both by default (11.7 (1b)). CDI needs the delegating form
for normal scopes (`@NormalScope`: a client proxy) and the intercepted subclass for interceptor bindings
(`@InterceptorBinding`), and phase 5's generator gave every requesting class both class forms.

As built (P-4, P-5): `@proxied(optional: Boolean = false, delegating: Boolean = true, intercepted: Boolean = true)`.
`delegating` covers the trait shape and, for a class, S5; `intercepted` covers S4. A class gets the union over its
requests, and a request through meta-annotations the union over its routes to `@proxied`, as `optional` is combined. A
trait request without the delegating form registers nothing. A form no request needs is not generated, R138 and R139
are reported only for a needed form, and the index's reason for the missing form says why ("it requests no intercepted
subclass: its requests (...) ask for a delegating proxy only"), so `classShape` and `interceptable` keep explaining.
Check 22 runs a class per combination on every platform; the negative module has the R138/R139 cases with one form
**[V]** (`final-phase5-checks-jvm.txt`, `final-phase5-negative.txt`).

**Native size per class.** The size harness of phase 5 (`project/Phase5Size.scala`) gained two variants: open classes
whose requests say `@proxied(intercepted = false)` (trait proxy and S5) and `@proxied(delegating = false)` (S4 only),
each with its descriptor-only main making as many calls through descriptors as the proxy main makes through proxies.
Per variant, executables with 1 and 100 classes; the marginal cost per class is the difference over 99 classes, and
the part attributable to proxies the difference between the proxy and the descriptor-only executables **[V]**
(`size-classes-both-before.txt`, `size-classes-both-after.txt`, `size-classes-delegating-after.txt`,
`size-classes-intercepted-after.txt`).

| Request | Forms generated | Marginal per class, proxy executable | Descriptor-only | Attributable to the proxies | Fixed part (difference at 1 class) |
|---|---|---|---|---|---|
| `@proxied`, before (`5345ed4`), two builds | trait shape, S5, S4 | 54,448; 54,448 | 3,889; 4,220 | **50,559; 50,228** | 131,072; 151,552 |
| `@proxied`, after (`52150e6`), two builds | trait shape, S5, S4 | 21,680; 21,597 | 4,055; 4,137 | **17,625; 17,460** | 135,168; 135,168 |
| `@proxied(intercepted = false)`, after | trait shape, S5 | 35,292 | 4,055 | **31,237** | 131,072 |
| `@proxied(delegating = false)`, after | S4 | 11,502 | 4,013 | **7,489** | 53,248 |

Bytes per class from 1 to 100 classes (1, 10 and 100 for `@proxied`); every proxy executable printed the checksum of
its descriptor-only twin **[V]** (`size-classes-both-{before,after}.txt`, `size-classes-both-{before,after}-2.txt`,
`size-classes-delegating-after.txt`, `size-classes-intercepted-after.txt`). Milestone 6 had measured 41,663 bytes per
class for `@proxied` **[D]** (`docs/proxies/evidence/m6-size-classes.txt`).

How to read it:

* **An interception-only request costs 7.5 KB per class** against 17.5 KB for all forms on the same runtime: S4 alone,
  no trait shape, no S5, and a fixed part of 53 KB instead of 135 KB (no delegating-proxy runtime). This is the case
  the form selection was asked for (CDI's `@InterceptorBinding` on a dependent bean).
* **A delegating-only request costs more per class than all forms, 31.2 KB against 17.5 KB**, although its image reaches
  fewer methods (25,625 against 26,565) and compilation units (13,825 against 14,637): its code area is 9.40 MiB against
  8.28 MiB **[V]** (`size-classes-build-logs.txt`). The same methods compile to different sizes depending on what else is
  reachable. The likely cause is inlining at the generated overrides: with S4 present, the call from an override into the
  proxy handle has more than one handle class as receiver and is not inlined, without it is **[A]** (not verified with
  a build report).
* **`@proxied` itself dropped from 50.6 KB to 17.5 KB per class between `master` and this branch, with identical
  generated proxy code** (the generated sources of both snapshots differ only in `Module.scala`, by the `x w` record)
  and reproducibly (two builds each, to within 330 bytes per class). Both 100-class images reach the same methods
  (26,542 and 26,565) and compilation units (14,641 and 14,637); the branch's code area is 2.6 MiB smaller (10.89 →
  8.28 MiB) and its image heap 0.5 MiB **[V]** (`size-classes-build-logs.txt`). So the native compiler compiles the
  same reachable code much smaller against this branch's runtime; which change of it tips the inlining was not
  analysed **[A]**. The descriptor-only images are unchanged (4.1 KB per class).
* **Consequence.** The per-class native cost of proxies is dominated by the native compiler's inlining of runtime code
  into the generated classes, not by the number of generated classes, and moves by a factor of three with runtime
  changes that do not touch the proxy path. The form selection reliably saves what is not generated for the
  interception-only case; for the delegating-only case the effect depends on the compiler. A build-report analysis of
  the inlining at the generated overrides belongs to 6b (native optimisation), open issue 8 in 11.3.

## 5. Item 4: the CDI requirements

### 5.1 RR-3: S5 for class result types of producers

CDI's E-C25 F4: a normal-scoped producer whose result type is a class without proxyable trait had no client proxy,
because S5 existed only for classes that requested a proxy themselves. As built (P-6): `@proxiedResult` on such a
result type registers the class's delegating class proxy (S5), not S4: a producer constructs its product itself, so
`newIntercepted` never creates it, and its interception is a fixed-target delegating proxy (CDI's ADR-C17). When the
class is of another module, the requesting module generates the S5 class, with placeholders read from the
constructor's signature and the members from the other module's manifest (5.8). Check 22 (same module) and check 23
(another module's class) **[V]** (`final-phase5-checks-jvm.txt`).

### 5.2 RR-12: source positions for build-time tools

As built (P-18): the generator writes `META-INF/com/anjunar/scalaee/reflection/<module>.positions` beside the build
manifest, format `anjunar-positions 1`:

```
anjunar-positions 1
f lib/src/main/scala/lib/Traits.scala
p lib/Clock# 0 3 7
p lib/Clock#now() 0 4 7
z <crc>
```

`f` records are a file table, numbered in order of first use; one `p SymbolId file# line column` per described class,
constructor, property and method, sorted by `SymbolId`; the end record `z` as in the index. Paths are as the generator's
diagnostics name them: a source file relative to the build's base directory (`ap0/phase5/app/src/main/scala/p5/app/Resources.scala`),
a class adopted from its class file by its path in the class path (`java/io/Closeable.class`), never an absolute path, so
the golden files are the same on every machine **[V]** (the `.positions` files of the golden modules). A member
flattened from an ancestor outside the module (ADR-012; the Scala library's `Mirror.Singleton#fromProduct` in a case
object, `Ordered`'s comparisons) has no position: its source is another build's, and its lines change with that
library's version, which the golden test on Scala 3.10.1 found (9). The API has `SourcePositions.resource(moduleId)` and
`SourcePositions.parse(text, source): Map[SymbolId, SourcePosition]`, for a validation run such as CDI's
`cdiValidate` that reads the registry at build time. The runtime never reads the file and it is not in native images
(the index and the specifications are, so positions there would cost every executable). Unit tests in
`BuildPiecesSuite`; the scripted test `reflection/proxy-shapes` reads `lib/Clock#` at line 3 of `Traits.scala` from
the packaged JAR **[V]** (`scripted-proxy-shapes.txt`).

### 5.3 RR-15 and Q-43: JDK interfaces in shapes

Q-43 asked whether the generator may describe JDK interfaces from their class files, so that `java.sql.Connection`
can be a member of a shape (CDI's standard producer pattern `@Produces @RequestScoped def connection:
java.sql.Connection`, RR-15, P1). Answered yes, on request (P-19):

* A literal name in `reflectionAdopt` (no `*`) that matches no TASTy file, and whose class file is in the JDK (the
  platform class loader) or on the class path, is adopted as in 9.6: described from its class file, with the index's
  adopted flag and fingerprint. Java interfaces it extends that declare public members and that no module describes are
  adopted with it, each with R152, an info (`java.sql.Wrapper`, `java.lang.AutoCloseable`); `java.lang.Object` and
  `java.io.Serializable` are not. A name without class file is R153, a warning (before, `Symbol.requiredClass` of a
  missing name failed the inspector run).
* The metadata class lives in the module's generated package, `java_sql_Connection$$Reflection`, because neither
  `java.*` nor the packages of named JDK modules can hold a class of the class path (the first attempt failed with
  `NoClassDefFoundError: java/io/Closeable$$Reflection`).
* A Java bean setter is matched by name and parameter type: `Connection.setClientInfo` is overloaded, and the earlier
  match by name gave "setClientInfo is not a member of its descriptor".

`java.io.Closeable` is adopted by the phase-5 application, produced through `@Produces`-like `@p5.lib.Produced`, proxied
and its `close()` intercepted on every platform (check 29). `java.sql.Connection` is adopted by the negative module,
whose generated proxy is compiled in every run of the negative check (R152 for `Wrapper` and `AutoCloseable`, R153 for
`neg.NoSuchClass`) **[V]** (`final-phase5-checks-jvm.txt`, `final-phase5-negative.txt`). The scripted test adopts `java.io.Closeable` in a plain sbt build and checks that the
JAR holds `com/anjunar/scalaee/reflection/generated/com_example_app/java_io_Closeable$$Reflection.class` and no `java/`
entry **[V]** (`scripted-proxy-shapes.txt`).

### 5.4 RR-19: self-invocations

As built (P-8): R150, an info per class whose requested interception only a delegating proxy can serve (no intercepted
subclass, a trait shape or S5 present), naming each call through `this` in the class's own method bodies to a member
the proxy delegates, with caller and line. Calls through an explicit `this`, an implicit one and a self alias count;
`super` calls and constructors do not. Inherited bodies are reported on their own class. It is an info, because only
the framework knows which members are bound. Negative fixtures **[V]** (`final-phase5-negative.txt`).

### 5.5 RR-21 and Q-45: `optional` on `@proxiedResult` and `@proxiedParameter`

As built (P-7): both take `optional: Boolean = false`, combined over meta-annotation routes as for `@proxied`; R136 and
R137 are infos when every route is optional. A parameter type that is a class gets no S5: a decorator's delegate is
typed by the decorated types, which its delegate proxy implements as traits (CDI 9.4). Negative fixtures **[V]** (`final-phase5-negative.txt`).

### 5.6 RR-24: member annotations from the index

CDI's bootstrap needs, per annotation class, the classes that have a member (constructor, property, method or
parameter) carrying it, directly or through a meta-annotation, without decoding a class specification, as
`annotatedWith` and `metaAnnotatedWith` are for class annotations.

As built (P-17): `ClassRegistry.memberAnnotatedWith[A]: Seq[ClassDescriptor[?]]` and `memberMetaAnnotatedWith[A]`. The
index records per entry `x M nat*`, the annotation classes on its members and their parameters (effective annotations,
copied ones included), after `x c`; the module flag `x w` before the first entry says that the module writes them, and
their symbols are interned after every symbol of before. A module without `x w`, generated before this work, has its
classes' specifications decoded on the first query (`Registry.membersUnindexed`). Which member carries the annotation
is left to the descriptor, which the framework reads anyway. Codec and registry tests (an indexed module whose
specifications never decode, and a module without the flag); check 28 lists exact sets over the phase-5 application,
stereotypes included **[V]** (`final-phase5-checks-jvm.txt`; registry and codec tests in `final-verify-static.txt`).

### 5.7 RR-28: the constructor of the class proxies

As built (P-16): a build-time marker `@proxiedConstructor`, on a constructor or on an annotation class (CDI's `@Inject`
is annotated with it), chooses the public constructor that both class proxies call. The index records it as
`x I str` (named `x K` before the merge, 13) after the class's `x i`/`x t` when it is not the primary one; `newIntercepted` validates its arguments against
it. A chosen secondary constructor must be inert for S5 (its body only `this(...)` with its own parameters, literals or
allowlisted values); two chosen constructors give no class proxies, with R138/R139 naming both. A protected primary
constructor is not supported: the descriptor lists public constructors only, so a framework could not learn its
parameters, and generated metadata cannot call it; R130, R138 and R139 suggest `@proxiedConstructor`. Check 27 and
negative fixtures **[V]** (`final-phase5-checks-jvm.txt`, `final-phase5-negative.txt`).

### 5.8 RR-29: class proxies over a described ancestor of another module

Generated proxies, milestone 3, left "a described ancestor class of another module blocks both forms": the generator
of the subclass's module does not see the ancestor's members as the class proxies need them **[D]**
(`docs/proxies/generated-proxies.md`). As built (P-20): the build manifest records, per described class that a
generated class of another module can extend, its members in specification order (`c` records: owner, kind, member,
symbol, and why generated code cannot call it, `-` if it can); a downstream generator reads them from the dependency's
manifest as it reads the trait records `p` and `q`. A class whose described base class is of another module now gets
both class proxies; check 23 intercepts and delegates such a class **[V]** (`final-phase5-checks-jvm.txt`). A reader of before skips `c`.

## 6. Item 5: the open points of 11.7

| Point | Decision | Built; evidence |
|---|---|---|
| S5 and the private state of another instance | P-9: no S5 when the code of the class, of an ancestor class or of their companion objects reaches a member that is not public on an instance other than `this` (R138 names member and line); S4 is unaffected | Negative fixtures **[V]** (`final-phase5-negative.txt`) |
| Inertness as a closed rule set | P-10: the rules as built (literals, constructor parameters, `None`, `Nil`, empty allowlisted collections by `empty`, empty factory call or allocation with literal arguments, atomics and locks, `uninitialized`; lazy vals, objects and definitions not run); one negative fixture per expression form that is not inert, one positive class with every inert form; `uninitialized` recognised by its owner | **[V]** (`final-phase5-negative.txt`) |
| Placeholders for value-class, opaque and `using` parameters | P-11: `null.asInstanceOf[T]` for value classes (over `Long` and `Double`), repeated and `using` constructor parameters; a by-name parameter is forwarded by a by-name parameter of the proxy class, filled through SPI `ByNameCall` with a thunk object of value `null.asInstanceOf[T]` (no closure, ADR-006; 9); an opaque type of the class's own module works, and since the merge (13) one of another module (`Scale`, `p5.lib.Mass.Grams`) | Check 24 on every platform **[V]** (`final-phase5-checks-jvm.txt`, `final-phase5-checks-native.txt`, `final-phase5-checks-js.txt`, `final-phase5-checks-scala-native.txt`) |
| Extension methods | P-12: overridden in extension form; a receiver that is not one parameter in the first clause is not proxyable (R131, R138) | Check 25 **[V]** |
| `given` members | P-13: an abstract given is overridden; a given alias is final, so a trait with one is not proxyable and a class with one has no S5, with "a given alias, which Scala makes final" | Check 25, negative fixtures **[V]** |
| `js.Object` subclasses | P-14: a type extending `scala.scalajs.js.Any` is not proxyable and has no class proxies (R131, R130), recognised by name | Negative module with a stand-in **[V]** |
| Serialisation | P-15: generated proxies are not serializable; `ObjectOutputStream` throws `NotSerializableException` naming the handle class; R151, an info, where a proxied type declares `java.io.Serializable` in its source | Check 26 on the JVM and in a native image (skipped on Scala.js and Scala Native, and under the agent trace of 13.5, which would record its serialisation) **[V]**; in the native image, which registers no class for serialisation, the class itself and every proxy fail earlier with `MissingSerializationRegistrationError` (9) |

## 7. Item 6: the leftovers of phase 5

**One shape registered by two modules.** 11.6 recorded that two modules registering one combination give one shape,
the first module's in id order, "by the code, not yet tested" **[D]**. Check 30: the phase-5 library (`com_anjunar_ap0_phase5`)
and the application (`com_anjunar_ap0_phase5_app`, through a second `reflectionProxyShapes` entry
`[com.acme.proxy.Greeter]`) both register `[com.acme.proxy.Greeter]`; the factory lists it once, its proxy class is the
library's, and a call through it works, on the JVM, in a native image and on Node.js **[V]** (`final-phase5-checks-jvm.txt`, `final-phase5-checks-native.txt`, `final-phase5-checks-js.txt`).

**`reflectionProxyShapes` in a scripted test.** `reflection/proxy-shapes`: a plain two-project sbt build with
`reflectionProxyShapes := Seq(Seq("lib.Greeter", "lib.Clock"), Seq("java.io.Closeable"))` and
`reflectionAdopt := Seq("java.io.Closeable")`; the packaged JAR holds the module class, both proxy classes, the adopted
metadata class in the module's package, the manifest and the positions file; the application creates both proxies,
intercepts `Closeable.close()` and reads a position **[V]** (`scripted-proxy-shapes.txt`).

## 8. Records added (all additive under ABI 4, format 2)

| Document | Record | Content | A reader of before |
|---|---|---|---|
| Module index | `x Q nat`, `x U nat`, `x V nat` | proxy reasons as symbols (2) | skips them: "no reason recorded" |
| Module index | `x I str` (`x K` before the merge, 13) | the constructor both class proxies call, when not the primary one (RR-28) | skips it: the primary constructor |
| Module index | `x w` | before the first entry: the module writes member-annotation records (RR-24) | skips it |
| Module index | `x M nat*` | after `x c`: annotation classes on the entry's members and parameters (RR-24) | skips it |
| Build manifest | `c ...` | members of a class another module's generated class can extend (RR-29) | skips it |
| Side file | `<module>.positions`, `anjunar-positions 1` | source positions (RR-12) | not read |

Diagnostics added: R150 (self-invocation, info), R151 (proxied type declares `Serializable`, info), R152 (adopted base
interface, info), R153 (adopt name without TASTy or class file, warning). Part T's class-specification sub-tags (`x N`,
and `x K`, P8) are in another document; the index record of RR-28 took `x I` at the merge (13).

## 9. Verification

Every check ran one after the other in this worktree at `4edd4b5`, the code of this report (the report's own commit
changes only `docs/`), each build in a fresh sbt server, `verify-static` with a private, empty action cache
(`-FreshCache`), `publishLocal` only into a scratch Ivy home **[V]**:

| Check | Result | Evidence |
|---|---|---|
| `scripts/verify-static.ps1 -FreshCache`, Scala 3.9.0: unit tests, golden test, forbidden-API scans, size limits, agent trace, conformance on the JVM and in a native image, registry dumps, synthetic calls, no-module checks, extension corpus, effective annotations, the checks of phases 1, 4 and 5, concurrency, allocation, isolation, duplicates, link check, `oracleCheck`, the phase-5 suite on Node.js and in the Scala Native link (`phase5Platforms`) | 23 steps, failed none | `final-verify-static.txt` |
| The same with Scala 3.10.1 (the current Next release), golden test against the oracles of 3.9.0 | 23 steps, failed none | `final-verify-static-3.10.1.txt` |
| Forbidden-API scan of both | 0 violations, 14 exempt findings as on `master` **[D]** (phase 5); generated code of every module 0 `invokedynamic` constants, `ap0-phase5` 82 class files | `final-forbidden-api-scan.txt` |
| Phase-5 suite: JVM, native image (result lines identical), Node.js, Scala Native link; negative module; agent trace | 30 passed on the JVM and in the image; 28 passed, 2 skipped (12, 26) on Node.js and Scala Native; negative PASS; agent trace PASS (the two `ServiceLoader` resources only) | `final-phase5-checks-{jvm,native,js,scala-native}.txt`, `final-phase5-platforms.txt`, `final-phase5-negative.txt`, `final-phase5-agent.txt` |
| `ap0Corpus/corpusRun` (Scala 3.9.0) | PASS: scala-library (941 TASTy files, 719 generated sources), scala3-compiler (1,148, 1,091), scalatest-core (500, 288) generated and compiled without error | `final-corpus.txt` |
| `ap0JsCore/jsConformance` | PASS: every suite and registry dump in `fastLinkJS` and `fullLinkJS` identical to the JVM's but for the declared pins; the phase-5 suite 30 lines, 27 identical, 2 skipped (12, 26), 3 pinned, its dump 2,295 lines identical | `final-js.txt` |
| `sbtScalaEeReflection/scripted` (scratch Ivy home) | 11 passed, 0 failed: `adopt`, `annotation-hash`, `basic`, `cache`, `export-jars-false`, `proxy-shapes` (new, 7), `publish`, `scalajs`, `scope-annotated`, `stale-tasty`, `three-levels` (the `[error]` lines in the log are the failures `adopt` and `stale-tasty` expect) | `final-scripted.txt` |
| `scripts/verify-sample.ps1`, `scripts/verify-sample-js.ps1` (the published plugin from the scratch Ivy home) | PASS: `samples/hello` on the JVM, `samples/hello-js` with `fastLinkJS`, `fullLinkJS` and `sbt run` on Node.js, every expected line printed (module `hello_hello`, ABI 4) | `final-sample.txt`, `final-sample-js.txt` |
| CI on Linux and Windows (`ci.yml`) at `a293132` (the code of `4edd4b5` and this report) | success, 11 of 11 jobs: checks (ubuntu-latest, windows-latest), incremental and ABI scenarios (both), sbt plugin, scripted tests and sample (both), size limits and corpus, Scala Next 3.10.1, Scala.js core, link check with Scala.js and Scala Native, generated files identical on Linux and Windows | [run 47224526563](https://github.com/anjunar/scala-ee-reflection/actions/runs/47224526563) |

**Found by the final checks, and fixed.** The first runs found four faults of this work, each fixed in its own commit
before the runs above (the driver's log of every run: `final-checks-driver.txt`; the raw outputs of the failed runs
were overwritten by the reruns):

1. *Forbidden-API scan* (at `67d3ab0`): `Proxy$15`, `Thermostat`'s delegating class proxy (S5), had two
   `invokedynamic` constants: its placeholder for the by-name constructor parameter was a closure, and the class
   carried `$deserializeLambda$`. ADR-006 allows no lambdas in generated code. A by-name constructor parameter is now a
   by-name parameter of the proxy class, forwarded to the superclass, and the creation fills it through SPI
   `ByNameCall` (`d0d2ab1`). A first version passed a `null` thunk; it throws where an inert initialiser evaluates the
   parameter (a constructor parameter is inert, P-10), so the thunk is an anonymous `Function0` whose value is
   `null.asInstanceOf[T]`, an inner class and not a lambda, and `Thermostat`'s initialiser now evaluates its by-name
   parameter in check 24 (`c2c3102`).
2. *Check 26 in the native image* (at `67d3ab0`): an image that registers no class for serialisation refuses the
   proxied class itself, before any proxy, with `MissingSerializationRegistrationError`, an `Error` the check's
   platform seam did not catch. The seam catches `Throwable`, and the check expects that error for the class in the
   image (`d0d2ab1`). P-15 is unchanged: on the JVM, `NotSerializableException` names the handle class.
3. *Agent trace of 13.5* (at `c2c3102`): the JVM run under `native-image-agent` recorded 14 reflection entries: the
   serialisation check 26 performs on purpose, and `FormatterImpl.ordering$lzy1`, because a given alias is a lazy val,
   whose initialisation looks its field up reflectively, unless its right-hand side is a stable member of its own class.
   The agent run sets `p5.checks.agent` and skips check 26; `FormatterImpl`'s alias names a private val (`e4afe5d`).
   Neither entry came from Reflection's code.
4. *Golden test on Scala 3.10.1* (at `e4afe5d`): the positions files of `ap0-phase1` and `ap0-phase2` held positions
   of Scala library members flattened into described classes (`Mirror.Singleton#fromProduct`, `Ordered`'s
   comparisons), whose lines differ between the libraries of 3.9.0 and 3.10.1. Such members now have no position
   (5.2, `4edd4b5`).

One run of the checks driver itself was invalid: `verify-static.ps1 -ScalaVersion 3.10.1` leaves
`SCALA_EE_SCALA_VERSION` set in the calling process, so the corpus run after it ran with 3.10.1 and failed on
`scala.annotation.unroll` (`@preview` in 3.10.1, which part X's `isExperimental` change on `master` handles). The
driver now clears the variable, and the corpus, Scala.js, scripted and sample steps were repeated with 3.9.0.

## 10. The budgets of 14.4

This work changes runtime code (the registry's member-annotation index, the reader of the new records, the proxy
factory's `proxyShapeOf`, the constructor choice of S4, `ofInstance`) and generated code (the index records of 8), so
the budgets were measured with the method of phase 4: `scripts/measure-phase1.ps1 -Parts clean,edit,static,native` on
two detached snapshot worktrees, before `5345ed4` (`master`, the base of this branch) and after `52150e6` (this branch
before its golden files and report), five runs per number, a fresh sbt server with a private, empty action cache; then
`ap0Realistic/measureNative` three times on each (decision 7 of phase 5); process affinity `0xFFFF`, one image builder at
a time **[V]** (`measure-driver-summary.txt`, `measure-synthetic-{before,after}.txt`,
`realistic-measurements-{before,after}-{1,2,3}.txt`). Other sessions were building on the machine (20 to 28 Java
processes): the first before run measured plain compilation at 36 to 59 s against 13 to 16 s in every later run, so a
second pair of clean and edit builds, before then after, was added (ABAB) **[V]** (`measure-synthetic-{before,after}-2.txt`).
The first attempt of the realistic step failed with `OutOfMemoryError` (the measuring script leaves a server with sbt's
default 1 GB heap) and was repeated with 6 GB; the driver log keeps both. Synthetic module: 1,112 classes, 12,140
members; realistic module: 1,088 classes, 17,659 members **[D]** (phase 4, 10).

| Measure (14.4) | Budget | Before (`5345ed4`) | After (`52150e6`) | Verdict |
|---|---|---|---|---|
| Generated source per class | at most 60 lines | 49.7 lines | 49.7 lines | met |
| Generated class file per class, module class included | at most 4.5 KB | 4,398 bytes | 4,398 bytes (+10 bytes over all 1,114 files: `x w` and one `x M`) | met |
| Clean build: generator plus second pass, relative to plain compilation | at most 2 times | 1.55 (1.43 to 1.67) in the second run; the first, under load, 0.82 (0.58 to 1.49) | 1.62 (1.55 to 1.69); second run 1.56 (1.48 to 1.90) | met |
| Edit of one class: generator plus second pass | at most 4 s | 2.54 s (2.39 to 4.22) in the second run; the first 3.40 s (2.75 to 3.93) | 2.62 s (2.60 to 2.92); second run 2.65 s (2.56 to 4.23) | met (median) |
| Native metadata alone per described member, synthetic module | at most 450 bytes | 404.2 (4,907,008 bytes) | 399.1 (4,845,568 bytes) | met |
| Native metadata alone per described member, realistic module, three builds | at most 450 bytes | 418.0, 426.8, 395.5; median 418.0 | 424.5, 424.0, 426.6; median 424.5 | met in every build |
| JVM registry bootstrap added by the index | at most 30 ms | 16.4 ms (123.4 − 107.0) | 19.1 ms (111.5 − 92.4) | met |
| Native registry bootstrap at 1,112 classes | no regression | 1.83 ms (1.81 to 2.06) | 1.75 ms (1.70 to 1.98) | met |

The realistic executables with metadata, by which decision 7 of phase 5 judges a change between commits, are
44,146,688, 44,138,496 and 44,130,304 bytes before and 44,130,304, 44,138,496 and 44,158,976 after: the same within
the spread between builds of one commit. The synthetic executable with metadata grew by 4,096 bytes (28,270,592 →
28,274,688). The two single edit runs of 4.2 s are the first run of each second series, on both sides alike. The
commits after `52150e6` change golden files, phase-5 fixtures and checks, and the generated code of one case only, the
delegating class proxy of a class with a by-name constructor parameter (9); neither measured module requests a proxy (no `@proxied` in
`ap0/synthetic`, `ap0/realistic` or `scripts/GenerateSynthetic.java`), so the numbers stand for the head of the branch
**[V]**.

**No new collection types on the runtime path** (R7). The registry's member-annotation index uses `mutable.HashMap`,
`ArrayBuffer`, `LinkedHashSet`, `Vector.newBuilder` and `toMap`, the runtime provider a `mutable.HashSet` and `toSet`;
`master`'s runtime and API already use each of them on the same paths (`effectiveByAnnotation` is built the same way)
**[V]** (`git grep` counts over `scala-ee-reflection-runtime/src/main` and `scala-ee-reflection-api/src/main`, uses before → after:
`mutable.HashMap` 13 → 14, `ArrayBuffer` 34 → 37, `LinkedHashSet` 3 → 4, `Vector.newBuilder` 53 → 55, `.toMap` 8 → 10,
`mutable.HashSet` 6 → 7, `.toSet` 1 → 1).

## 11. Decisions, deviations and open issues

### 11.1 Decisions

Every decision below was taken as recommended, on the owner's instruction of 2026-12-03.

| # | Decision | Rejected alternative | Why |
|---|---|---|---|
| P-1 | `Reflection.ofInstance` of an intercepted instance (S4) and of a delegating class proxy (S5) is the descriptor of the class the generated class extends, the bean class, read from `getSuperclass` (no call on the proxy, so also during an S4 constructor and for a target-less proxy); a trait proxy gives `None` | The target's descriptor for a delegating proxy; the trait's descriptor for a single-trait shape | `ofInstance` names the class the value is an instance of (`isInstance` agrees); resolving the target would call the `TargetSource` (contextual lookup, side effects) and fails target-less; a multi-trait shape has no single descriptor |
| P-2 | New `ProxyFactory.proxyShapeOf(value)`: the shape of a delegating proxy (trait or S5, contextual or target-less); `None` for an S4 instance, a plain value, an S4 instance under construction | No new method (frameworks keep the shape themselves) | CDI and tools must tell a client proxy from an intercepted instance from a bean; the handle knows its shape at no cost |
| P-3 | Proxy reasons (`x q`, `x u`, `x v`) become symbols of the index's symbol table, after every other symbol, referenced by the new sub-tags `x Q`, `x U`, `x V`; the reader accepts both forms | Keep writing `x q/u/v` beside the new ones for readers of before; a separate reason table `x r` | Additive under ABI 4 without the old form's bytes; a reader of before skips the new records and reports "no reason recorded", which is only a poorer message; the symbol table is the index's one string table |
| P-4 | The forms on the request: `@proxied(optional, delegating = true, intercepted = true)`. `delegating` covers the trait shape and, for a class, S5; `intercepted` covers S4. A class gets the union over its requests, a request through meta-annotations the union over its routes to `@proxied`. A trait request without the delegating form registers nothing | Forms that govern S5 and S4 only, the trait shape always registered; one annotation per form (`@proxiedDelegating`, `@proxiedIntercepted`); a build setting | A trait shape is a delegating proxy: an interception-only request (CDI's `@InterceptorBinding`) would register a class it never uses. One annotation keeps the meta-annotation routes, `optional` and the forms together; the default is phase 5's behaviour; a build setting cannot tell two annotations of one class apart |
| P-5 | R138 and R139 only for a form the requests need; a form not requested is not generated and its index reason says so ("it requests no intercepted subclass: its requests (...) ask for a delegating proxy only") | No reason recorded for a form not requested | `classShape` and `interceptable` keep answering why, as for every other missing form |
| P-6 | RR-3: a class result type without proxyable trait gets its delegating class proxy (S5) only, not S4 | Both forms | A producer constructs its product itself, so `newIntercepted` never creates it; a producer's interception is a fixed-target delegating proxy (CDI's ADR-C17) |
| P-7 | Q-45: `optional` on `@proxiedResult` and `@proxiedParameter` (R136, R137 as infos), optional when every route says so, as for `@proxied`. A parameter type that is a class gets no S5 | S5 for class parameter types too | A decorator's delegate is typed by the decorated types, which its delegate proxy implements as traits (CDI 9.4) |
| P-8 | RR-19: an info R150 per class when interception is requested, no intercepted subclass exists and a delegating proxy (trait shape or S5) serves it, naming each call through `this` (written, implicit or a self alias; not `super`, not constructors) in the class's own method bodies to a member the proxy delegates, with caller and line | A warning; a report for every class with a delegating proxy; inherited bodies too | Only the framework knows which members are bound, so the generator cannot say a call is wrong; without requested interception a self-call loses nothing; inherited bodies are reported on their own class |
| P-9 | 11.7: no S5 when the code of the class, of an ancestor class or of their companion objects reaches a member that is not public on an instance other than `this` (R138 names it and its line); S4 is unaffected | Generate S5 and document the hazard; check the class's own body only | A call on the proxy reads placeholders silently; ancestors and companions reach the same private state; S4 runs on real state |
| P-10 | 11.7: the inertness rule set stays closed as built (literals, constructor parameters, `None`, `Nil`, empty allowlisted collections by `empty`, empty factory call or allocation with literal arguments, atomics and locks, `uninitialized`; lazy vals, objects and definitions are not run); one negative fixture per expression form that is not inert; `uninitialized` is recognised by owner, not by the package object's name | Admit side-effect-free expressions (arithmetic, lambdas, conditionals) | A closed list is auditable; a lambda captures `this`, which on the proxy is placeholders; arithmetic on placeholders gains nothing |
| P-11 | 11.7, placeholders: value classes (over `Long` and `Double`), repeated and `using` constructor parameters are written `null.asInstanceOf[T]` as built; a by-name parameter becomes a by-name parameter `byName<k>` of the proxy class, forwarded to the superclass, and the creation fills it through SPI `ByNameCall` with an anonymous `Function0` whose value is `null.asInstanceOf[T]` (a by-name parameter whose type names a class type parameter is not proxyable); check 24 constructs and calls such an S5 on every platform, its initialiser evaluating the by-name parameter. An opaque type of the class's own module renders and works (check 24, `Heater`); since the merge with part T (13) also an opaque type of another module (check 24, `Scale` over `p5.lib.Mass.Grams`) | A placeholder per kind (`0L`, a dummy value class); a `null` thunk for by-name parameters | `null.asInstanceOf[V]` of a value class over a primitive is its zero, of a reference its null; the target, not the proxy, holds the state. A placeholder expression passed by name compiles to a closure, which ADR-006 forbids in generated code; a `null` thunk throws where an inert initialiser evaluates the parameter (9) |
| P-12 | 11.7, extension methods: overridden as extension methods (`extension (p0: T) override def m...`), since E164 forbids a plain override; one whose receiver is not one parameter in its first clause (a leading `using` clause) is not proxyable (R131, R138) | Not proxyable at all | A trait or bean with an extension method is ordinary Scala; the receiver form covers it, the leading-`using` form is rare |
| P-13 | 11.7, given members: an abstract given is overridden like any `def`; a given alias is final, so a trait with one is not proxyable and a class with one has no S5 (its S4 leaves it alone), with "a given alias, which Scala makes final" in R131 or R138 | Treat given aliases specially (override the alias's lazy val) | Scala makes given aliases final; the diagnostic names the cause, and an abstract given in a trait is the remedy |
| P-14 | 11.7, `js.Object` and facades: a type that extends `scala.scalajs.js.Any` is not proxyable and has no class proxies (R131, R130), recognised by name, tested on the JVM with a stand-in in the negative library | Generate and let the Scala.js compiler fail | A generated Scala class cannot extend a JavaScript trait; the build should not fail in generated code |
| P-15 | 11.7, serialisation: generated proxies are not serializable; `ObjectOutputStream` throws `NotSerializableException` naming the handle class on the JVM; a native image without serialisation registrations refuses every class earlier, the proxied class itself included, with `MissingSerializationRegistrationError` (check 26 on the JVM and in the native image, skipped on Scala.js and Scala Native); R151, an info, where a proxied type declares `java.io.Serializable` in its source (not case classes, enums, objects) | A transient handle; serializable handles | A transient handle would deserialise a proxy that silently skips interception; serializable handles need serializable interceptors and target sources, which is CDI passivation work (its phase C4) |
| P-16 | RR-28: a new build-time marker `@proxiedConstructor`, on a constructor or on an annotation class (CDI's `@Inject`), chooses the constructor both class proxies call; it must be public; the index records it as `x I str:constructor` (`x K` before the merge, 13) after the intercepted class's `x t` when it is not the primary one, and `newIntercepted` validates against it. A chosen secondary constructor must be inert for S5 (its body only `this(...)` with its parameters, literals or allowlisted values). Two chosen constructors: no class proxies. A protected primary constructor is not built: the descriptor lists public constructors only, so a framework could not learn its parameters; R130/R138/R139 now suggest `@proxiedConstructor` | Recognise CDI's `@Inject` by name; one intercepted subclass per public constructor; describe protected constructors | Reflection knows no CDI names (the marker pattern of `@proxied`); a subclass calls one superclass constructor, so one per constructor multiplies classes; generated metadata cannot call a protected constructor |
| P-17 | RR-24: `ClassRegistry.memberAnnotatedWith[A]` and `memberMetaAnnotatedWith[A]` list the classes whose constructors, properties, methods or their parameters carry `A` in their effective annotations (stereotypes as in `metaAnnotatedWith`). The index records the annotation classes per entry as `x M nat*` after `x c`, and the module flag `x w` before the first entry says that it does; the symbols follow every symbol of before. A module without `x w` (generated before 6a) has its classes' specifications decoded on the first query. Which member carries it is left to the descriptor | One `x M` per member with its id; a query that returns members; no module flag (an empty `x M` list as the marker) | A class list is what a CDI bean scan needs first (then it reads the descriptor it has to read anyway); per-member records cost a string per member in every index; without the flag a reader could not tell "no member annotations" from "generated before 6a" |
| P-18 | RR-12: a side file `META-INF/com/anjunar/scalaee/reflection/<module>.positions` (format `anjunar-positions 1`: a file table `f`, one `p SymbolId file line column` per class, constructor, property and method in `SymbolId` order, the end record of the index) next to the build manifest; `SourcePositions.resource(moduleId)` and `SourcePositions.parse` in the API for build-time tools; positions as the generator's diagnostics name them (relative to the build's base directory, never absolute); none for members flattened from ancestors outside the module. The runtime never reads it; native images do not contain it | Positions in the index or the class specifications; positions in the build manifest | The index and specifications are on the run-time path and in every native image (14.4 budgets); the manifest is the generator's input on dependency class paths and would grow for every downstream generator run |
| P-19 | RR-15, Q-43: yes, the generator describes JDK interfaces (and any Java class without TASTy) from their class files, on request: a literal `reflectionAdopt` name that matches no TASTy file and has a class file in the JDK or on the class path is adopted as in 9.6 (index flag and fingerprint), together with the Java interfaces it extends that declare members and that no module describes (R152, an info); its metadata class lives in the module's generated package as `java_sql_Connection$$Reflection`, because `java.*` and named JDK modules' packages cannot hold classes of the class path; a name without class file is R153. A bean setter of a Java interface is matched by name and parameter type (`setClientInfo` is overloaded). `java.sql.Connection` gets a generated proxy that compiles (negative module); `java.io.Closeable` is proxied and intercepted on every platform (check 29) | Adopt every JDK interface a shape request names, without a setting; JDK proxies for them; no JDK interfaces | Explicit over transparent: the build names what it describes, as for library classes (9.6); JDK proxies were replaced by generated ones on 2026-12-03; CDI's standard producer pattern (`def connection: java.sql.Connection`) needs it (RR-15, P1) |
| P-20 | RR-29: the build manifest records, per described class that a generated class of another module can extend, its members as the class proxies need them (`c` records, in specification order, with why generated code cannot call a member); a class whose described base class is of another module gets both class proxies | The downstream generator decodes the ancestor's specification from the dependency's module class; describe the ancestor again from its TASTy | The manifest is already the generator's input on dependency class paths, with the trait records `p` and `q` for the same purpose; decoding generated classes at build time would tie the generator to the runtime's codec of that module's ABI; describing again duplicates work and ignores the upstream module's own accessibility findings |
| P-21 | Item 3 measurement: the size harness measures the forms by requests (`@proxied(intercepted = false)`, `@proxied(delegating = false)`) at 1 and 100 classes, against `master`'s `@proxied` at 1, 10 and 100 | Measure the forms with hand-written requests on the realistic module | The harness isolates proxies from metadata with its descriptor-only main, as phase 5 and milestone 6 did; the realistic module has no proxy requests |

### 11.2 Deviations from the architecture document, with proposed corrections

Against `docs/ARCHITECTURE.md` at `5345ed4`; the documentation session's revision 11 may already have moved some of
these sentences.

| Section | Old sentence | Proposed sentence |
|---|---|---|
| 11.4, row "Public trait or Java interface" | "JDK interfaces such as `java.sql.Connection` have no descriptor and cannot be members **[Q-43]**." | "JDK interfaces such as `java.sql.Connection` are described from their class files when `reflectionAdopt` names them, with the Java interfaces they extend (R152), and can be members **[V]** (phase 6a-P, Q-43 answered)." |
| 11.5, row "Bean without proxyable trait ..." | "Whether `@proxiedResult` and `@proxiedParameter` take the same argument is open **[Q-45]**." | "`@proxiedResult` and `@proxiedParameter` take the same argument, R136 and R137 becoming infos when every route is optional **[V]** (phase 6a-P, Q-45 answered)." |
| 11.6, "As built" | "where two modules register one combination it is one shape, the first module's, by the code, not yet tested" | "where two modules register one combination it is one shape, the first module's **[V]** (phase 6a-P, check 30)" |
| 11.9, rows RR-3, RR-11, RR-15, RR-19, RR-21 | "Met: `@proxiedResult`"; "... not tested"; "JDK interfaces open **[Q-43]**"; "Not built: the generator does not enter method bodies"; "Met as decided: `@proxied(optional = true)` ..." | "Met, S5 for class result types of this or another module"; "Met for shapes, tested (check 30)"; "Met, JDK interfaces through `reflectionAdopt`"; "Met: R150, an info"; "Met for classes, results and parameters (Q-45)"; and new rows RR-12 (positions side file), RR-24 (`memberAnnotatedWith`), RR-28 (`@proxiedConstructor`, public constructors only), RR-29 (`c` records), RR-30 (`@proxied(delegating, intercepted)`) |
| 9.2, manifest lines | lines `p` and `q` for traits | add "and `c` for the members of classes another module's generated class can extend (phase 6a)" |
| 10.9 or 9.2, the index's records | the records `x b`, `x s`, `x p`, `x q` (and `x u`, `x v` of generated proxies) | add `x Q`, `x U`, `x V` (reasons as symbols, replacing the text records in writing), `x I`, `x w`, `x M` (section 8 of this report) |
| 12.5, diagnostics | R130 to R139 | add R150 to R153 |
| 16, R15 | "a build-time report of self-invocations is not built (CDI's RR-19, 11.9)" | "a build-time report of self-invocations is built (R150, an info; CDI's RR-19)" |
| 16.4, Q-43, Q-44, Q-45 | open | resolved: Q-43 yes, on request through `reflectionAdopt`; Q-44 by reasons once as symbols (each text once per module); Q-45 yes |
| 18, row of phase 5, "Remaining" | "a test of one shape registered by two modules; `reflectionProxyShapes` in a scripted test" | "none: both built in phase 6a-P (check 30, scripted test `reflection/proxy-shapes`)" |

### 11.3 Open issues

1. **RR-28, protected primary constructors.** Not built (P-16): the descriptor would have to list protected
   constructors and generated metadata could not call them. A CDI bean whose only constructor is protected needs a
   public `@Inject` constructor; if CDI needs more, the descriptor change belongs to the freeze (6c).
2. **Opaque types of other modules in S5 placeholders.** Closed at the merge (13): check 24 constructs the S5 of
   `Scale`, whose constructor takes `p5.lib.Mass.Grams`, on every platform.
3. **Merge with 6a-T and 6a-X.** Done (13): the index record of RR-28 is `x I`, part T's class-specification record
   keeps `x K`; the collection-usage list is unchanged (three calls rewritten instead of pinned).
4. **Positions of parameters (RR-12).** The side file has classes, constructors, properties and methods; CDI's
   injection points are often parameters, whose positions a later additive `p` record per parameter could carry.
5. **Serializable proxies (P-15).** CDI passivation (its phase C4) needs serializable client proxies; generated
   proxies are not serializable, and the decision how (serializable handles, interceptors and target sources) is CDI's
   to request.
6. **JDK interfaces on Scala.js (P-19).** Adoption from class files works where the JDK's class files are on the
   generator's class path; a Scala.js module that adopts `java.sql.Connection` would generate code for a class Scala.js
   does not have. `java.io.Closeable` works on Scala.js (check 29); a diagnostic for adopted classes that the target
   platform lacks is not built.
7. **Self-invocations in inherited bodies (P-8).** R150 reports a class's own bodies; a self-call in an inherited body
   is reported on the class that declares it only when that class requests interception itself.
8. **Native size of class proxies (4).** With identical generated code the per-class cost of `@proxied` moved from
   50.6 to 17.5 KB between `master` and this branch, and a delegating-only request costs 31.2 KB, more than all forms.
   The same reachable methods compile to very different sizes; the inlining at the generated overrides should be
   analysed with `--emit build-report` in 6b, and the figure of 11.6 (41.7 KB, milestone 6) is not a stable property of
   the generated code. Proposed for 6b: decide whether the runtime's handle call should be kept from being inlined into
   every override (one call per override, a stable size).
9. **`scripts/verify-static.ps1 -ScalaVersion` leaks its version.** It sets `SCALA_EE_SCALA_VERSION` in the calling
   PowerShell process and leaves it there, so a later build from the same process runs with that Scala version (9).
   Fixed at the merge (13, `5f71cb7`): the script restores `SCALA_EE_SCALA_VERSION` and `SBT_OPTS` when it ends, also
   on a terminating error.

## 12. Commits

| Commit | Content |
|---|---|
| `d0470f4` | Item 1 and 2: `ofInstance` with generated proxies, `proxyShapeOf`, reasons once in the index (`x Q/U/V`); check 21 |
| `690d533` | Item 3 and RR-3, RR-21: proxy forms per request (RR-30), S5 for class result types, `optional` on result and parameter requests (Q-45); check 22 |
| `1d552ed` | RR-29 and RR-3: class member records `c` in the manifest, S5 of another module's produced class; check 23 |
| `e805f58` | RR-19 and 11.7: R150, no S5 over another instance's private state, inertness negatives |
| `06eef9f` | 11.7: extension methods and given members, `js.Any` types, serialisation (R151); placeholder check 24, checks 25 and 26 |
| `2b19746` | RR-28: `@proxiedConstructor`, `x K` (now `x I`); check 27 |
| `262e369` | RR-24: `x w`, `x M`, `memberAnnotatedWith`, `memberMetaAnnotatedWith`; check 28 |
| `9ab792f` | RR-12: `<module>.positions`, `SourcePositions` |
| `004b081` | RR-15 and Q-43: JDK interfaces from their class files through `reflectionAdopt` (R152, R153); check 29 |
| `67dcd88` | Item 6: check 30 (one shape from two modules), scripted test `reflection/proxy-shapes` |
| `52150e6` | Size harness for the form variants (item 3) |
| `67d3ab0` | Golden files regenerated |
| `d0d2ab1` | Found by the final checks (9): by-name constructor arguments of an S5 through `ByNameCall`, no closure in generated code; check 26's native baseline |
| `c2c3102` | The by-name placeholder a thunk object, not a `null` thunk; `Thermostat`'s initialiser evaluates its by-name parameter (check 24) |
| `e4afe5d` | Found by the final checks (9): the agent trace of 13.5 records only the `ServiceLoader` resources again (check 26 skipped under the agent; `FormatterImpl`'s given alias without lazy val) |
| `4edd4b5` | Found by the final checks (9): no positions for members flattened from ancestors outside the module (the golden test on Scala 3.10.1) |
| `a293132` | This report and its evidence |
| `37fbb7b` | Section 9: the CI run of `a293132` |
| `c2c294a` | Merge of `master` `a5ecf08` (13) |
| `0d35780` | The index record of RR-28 is `x I`, not `x K` (13) |
| `5f71cb7` | `verify-static.ps1` restores `SCALA_EE_SCALA_VERSION` and `SBT_OPTS` (11.3, 9) |
| `6e4afbe` | Check 24: an S5 over another module's opaque type (`Scale`, `p5.lib.Mass.Grams`) |
| `09bf952` | Golden files regenerated after the merge |
| `cee831f` | No collection calls outside the pinned list (`collectionUsageCheck`) |
| `6624c38` | Phase-5 expectations after the merge: negative lines, Scala.js and Scala Native pins |
| `564b0e1` | Section 13 and its evidence |
| (this commit) | The scripted test `reflection/proxy-shapes` takes its Scala version from `scala.version` (13, CI after the merge) |

## 13. Merge of master a5ecf08

`master` moved to `a5ecf08`: architecture revision 11, part X (platforms: Scala Native suites, `collectionUsageCheck`,
LF sources, the `@preview` skip, the plugin's Scala.js source mapping) and part T (types: the renderer for opaque
types, `x N`, `x K` of P8, generic helpers). It was merged into this branch as `c2c294a` **[V]**.

**Conflicts.** Three source files, resolved by hand: `build.sbt` (the negative check's registered shapes gain part T's
`neg.Thermo` beside this work's), `Extractor` (`signatureSkeletons` defaults to `true` as on `master`, plus this work's
`adoptedJava`), `Model.Described` (part T's `opaques` and `generic`, plus this work's `metadataIn`). Ten generated files
conflicted; they were taken from `master` in the merge commit and regenerated with `ap0GoldenUpdate` (`09bf952`), not
merged by hand. The worktree's 1,391 Scala and Java files still had CRLF from before part X's `.gitattributes`; they were
checked out again as LF before any build, since the TASTy positions depend on them.

**`x K` and `x I`** (decided as recommended, owner's instruction of 2026-12-03). Part T's class-specification record
`x K` (P8: the constructors annotation occurrences call) is on `master`. This work's index record of RR-28 (the
constructor an intercepted subclass calls) moved to `x I`, free in both documents and next to its `x i`; codec,
decoder, tests and golden files use it (`0d35780`). Rejected: keeping both as `x K`. They never met in one decoder, but
one letter with two meanings invites a wrong reader, and no reader of before knew either record, so renaming costs
nothing before the freeze.

**Collection usage (R7, 14.4).** Part X's `collectionUsageCheck` found three calls of this work outside the pinned list:
`Seq.sortBy` in `SpecCodec.encodePositions`, `Vector.iterator` in `SourcePositions.parse` (api) and `Iterable.foreach` in
`Registry.byMemberAnnotation` (runtime). Decision (as recommended, as part T's T14): no new pins. Each call now goes
through one the list already has (`SeqOps.sortBy`, `Iterable.iterator`, `LinkedHashSet.foreach` and `Seq.foreach`,
`cee831f`). The list is unchanged, 309 entries, PASS **[V]** ([`collection-usage.txt`](evidence/proxies-index/merge-a5ecf08/collection-usage.txt)).
Rejected: `collectionUsageUpdate` with three entries, because 14.4 asks for code with the types already listed first,
and each change is one line.

**Opaque types of other modules (11.3, 2).** With part T's renderer, the S5 of `com.acme.proxy.Scale`, whose
constructor takes `p5.lib.Mass.Grams` (opaque over `Int`, another module), renders its placeholder as
`null.asInstanceOf[_root_.p5.lib.Mass.Grams]`; check 24 constructs it and its call delegates, on the JVM, in a native
image, on Node.js and in the Scala Native link (`6e4afbe`) **[V]**. `Scale` is also a registered shape, so check 9 counts
28 shapes on the JVM.

**Expectations after the merge** (`6624c38`). The first check run after the merge (at `cee831f`) failed in three
places, none a fault of the code: part T's lines in `neg/Negative.scala` moved this work's negatives by two lines, the
Scala.js pins of check 9 counted 27 shapes, and part X's Scala Native pins of the phase-5 suite were written for
`master`'s 20 checks (now 30, with checks 12 and 26 skipped on Scala Native as on Scala.js). The expected lines and pins
were updated, and the failed steps were run again **[V]** ([`checks-driver.txt`](evidence/proxies-index/merge-a5ecf08/checks-driver.txt)).

**`verify-static.ps1` (11.3, 9).** The script restores `SCALA_EE_SCALA_VERSION` and `SBT_OPTS` in the calling process
when it ends, and on a terminating error through a `trap` (`5f71cb7`). Tested with a copy of the script whose sbt
client throws: afterwards the variable is unset again and `SBT_OPTS` keeps its value **[V]**
([`verify-static-env-restore.txt`](evidence/proxies-index/merge-a5ecf08/verify-static-env-restore.txt)).

**Checks after the merge** (one after the other in this worktree, each build in a fresh sbt server, `-FreshCache`):

| Check | Result | Evidence |
|---|---|---|
| `verify-static.ps1 -FreshCache`, Scala 3.9.0, at `6624c38`: 25 steps, among them unit tests, golden test, scans, `collectionUsageCheck`, the checks of phases 1, 4 and 5, native images, the agent trace, `phase5Platforms`, `ap0ScalaNative/scalaNativeConformance` | every step ok | [`final-verify-static.txt`](evidence/proxies-index/merge-a5ecf08/final-verify-static.txt) |
| The same with Scala 3.10.1, golden test against the oracles of 3.9.0 | every step ok | [`final-verify-static-3.10.1.txt`](evidence/proxies-index/merge-a5ecf08/final-verify-static-3.10.1.txt), [`golden-test-3.10.1.txt`](evidence/proxies-index/merge-a5ecf08/golden-test-3.10.1.txt) |
| Forbidden-API scan | 0 violations, 14 exempt findings; generated code 0 `invokedynamic` constants, `ap0-phase5` 84 class files | [`forbidden-api-scan.txt`](evidence/proxies-index/merge-a5ecf08/forbidden-api-scan.txt) |
| Phase-5 suite | 30 passed on the JVM and in the image; 28 passed, 2 skipped (12, 26) on Node.js and Scala Native; negative PASS; agent trace PASS | `final-phase5-*.txt` in [`merge-a5ecf08/`](evidence/proxies-index/merge-a5ecf08/) |
| Part X's Scala Native suite (`scalaNativeConformance`) | PASS with 3.9.0 and 3.10.1; 4 pins listed, 4 occurred | [`scala-native-core.txt`](evidence/proxies-index/merge-a5ecf08/scala-native-core.txt), [`scala-native-core-3.10.1.txt`](evidence/proxies-index/merge-a5ecf08/scala-native-core-3.10.1.txt) |
| `ap0JsCore/jsConformance` at `6624c38` | PASS; 13 pins listed, 13 occurred | [`js-conformance.txt`](evidence/proxies-index/merge-a5ecf08/js-conformance.txt) |
| `ap0Corpus/corpusRun` (Scala 3.9.0) at `cee831f` | PASS: scala-library (941 TASTy files), scala3-compiler (1,148), scalatest-core (500) | [`final-corpus.txt`](evidence/proxies-index/merge-a5ecf08/final-corpus.txt) |
| `sbtScalaEeReflection/scripted` (scratch Ivy home) at `cee831f` | 12 passed, 0 failed (part X's `scalanative` added) | [`final-scripted.txt`](evidence/proxies-index/merge-a5ecf08/final-scripted.txt) |
| `verify-sample.ps1`, `verify-sample-js.ps1` at `cee831f` | PASS: `samples/hello` on the JVM; `samples/hello-js` with `fastLinkJS`, `fullLinkJS` and `sbt run` on Node.js | [`final-sample.txt`](evidence/proxies-index/merge-a5ecf08/final-sample.txt), [`final-sample-js.txt`](evidence/proxies-index/merge-a5ecf08/final-sample-js.txt) |

Corpus, scripted tests and samples were not repeated after `6624c38`. That commit changes only the expected lines of
the negative check in `build.sbt` and the pins in `project/JsCore.scala` and `project/NativeCore.scala`, which those
checks do not read. The budgets of 14.4 (10) were not measured again: the merge adds no `@proxied` code to the measured
modules; the size limits are checked by the CI job "size limits and corpus" on the pushed head.

**CI after the merge.** [Run 47270938959](https://github.com/anjunar/scala-ee-reflection/actions/runs/47270938959) on
`564b0e1` passed 15 of 16 jobs. The one that failed is "Scala Next 3.10.1, scenarios, scripted tests and samples",
a job that `master` added after this work's first CI run. Its scripted step failed in `reflection/proxy-shapes`:
the test's `build.sbt` set `scalaVersion := "3.9.0"` instead of reading `scala.version` as the other eleven scripted
tests do. sbt 2 therefore stopped at a Scala library of 3.10.1 on a compiler of 3.9.0 **[V]**. The test now reads the
property, with 3.9.0 as its default. It passes locally with `SCALA_EE_SCALA_VERSION=3.10.1` and without it; its outputs
are under `scala-3.10.1` and `scala-3.9.0` respectively **[V]**
([`scripted-proxy-shapes-scala-version.txt`](evidence/proxies-index/merge-a5ecf08/scripted-proxy-shapes-scala-version.txt)).
The CI run of the fixed head is reported in the session's closing message.
