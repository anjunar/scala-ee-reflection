# Phase 5: proxies and interception with JDK interface proxies

| | |
|---|---|
| Date | 2026-12-02 to 2026-12-03 |
| Scope | Phase 5 of `docs/ARCHITECTURE.md` (11, 18, 19 "Phase 5"): the proxy runtime and interception API on ABI 3 (milestone 1), generated key tables, shape requests, call sites and native-image registration (2), the semantics of section 11 (3), conformance on the JVM and in native images (4), platform separation (5); measurements of 14.4 "Proxy overhead" and "Proxy shapes" and the budgets of 14.4 |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0, Scala.js 1.23.0 with Node.js 26.4.0, Scala Native 0.5.13 with LLVM 23.1.6 |
| Branch | `claude/phase5-6846b5`, cut from `master` at `cf90778`; commits in section 15 |
| Status | Milestones 1 to 5 built and committed (`e690c4a`, `01c4ea2`, `58b7b74`, `d0762a1`, `ade1838`, `8301fe0`). Every check of this repository green on Windows with Scala 3.9.0 (static set, phase 2, realistic dump, scenarios, corpus run, scripted tests) and the static set with 3.10.1 (13). Phase-5 criteria of 19: met, except the allocation criterion with three interceptors on C2 and 11.8's values on C2 with three interceptors and natively without interceptors (by 0.35 ns) (1, 8). Budgets of 14.4 met before and after (8.5). Two generator faults found by the verification and fixed: the request scan's cost and wildcard arrays (3, 13). CI changed and not run (nothing pushed); Linux not run. Decisions proposed in section 11. **Follow-up (17):** the first CI run with phase 5 passed on Linux and Windows; decisions 3 and 4 built (`@proxiedResult`, `@proxiedParameter`, `@proxied(optional = true)`); decision 2 not buildable as decided, because the JDK passes one `Method` for both proxy methods, so the owner decides again. |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/`](evidence/) as `.txt` files.
`docs/ARCHITECTURE.md`, every earlier report and its evidence under `docs/`, `spikes/**` and the CDI repository were not
changed. Nothing was pushed and nothing merged into `master`. `publishLocal` wrote only into a scratch Ivy home of this
work (13), never into the local Ivy repository of the machine.

## 1. Result: the phase-5 criteria of section 19 and the requirements of every phase

| Criterion (section 19) | Result | Where; evidence |
|---|---|---|
| All checks of AP0-P pass with generated, not hand-written, key tables, call sites and `reachability-metadata.json` | **Met** **[V]**: AP0-P's checks 1 to 10 are checks 01 to 10 of the phase-5 suite, on the fixture without its hand-written tables, call sites and JSON; 14 of 14 pass on the JVM and in the native image with identical lines; check 9's image A (generated call sites, JSON removed) and image B (generated JSON, call sites unreachable) print the JVM's lines, image C fails as intended; AP0-P's check 11 (measurements) is 8 | 5; `final-phase5-checks-jvm.txt`, `final-phase5-checks-native.txt`, `final-phase5-check9.txt` |
| Every supported row of 11.5 has conformance tests on JVM and native image; every unsupported row and every non-proxyable trait property of 11.4 produces its diagnostic | **Met** **[V]**: the supported rows are covered by checks 01 to 13 (mapping in 5); the unsupported rows and the properties of 11.4 by the negative check (R130 to R135) and, at run time, by checks 08 and the key test (`UnmappedProxyMethodException`). One property cannot be written in source: a Java *hidden* interface is created at run time, so no build can describe it **[A]** | 5; `final-phase5-negative.txt` |
| Chain semantics: order, exception propagation as specified, `proceed` zero, one and several times, `proceedWith` with validation, `proceed` from another thread | **Met** **[V]** (check 03, JVM and native image; unit test) | 4, 5 |
| The generated key tables match `Class.getMethods()` for every trait of the fixture corpus (JVM test) | **Met** **[V]**: 26 traits and Java interfaces, 82 stored and 88 JVM methods, 92 methods of 8 proxy classes | 5; `final-phase5-keys.txt` |
| Multi-module: a shape combining traits from two modules, and a shape declared with `reflectionProxyShapes`, work in a native image of the assembled application without hand-written metadata | **Met** **[V]**: check 11 in the native images built with `--exact-reachability-metadata` and only generated registrations (A: call sites, B: JSON) | 5 |
| Allocation per proxied call beyond the JDK proxy's own argument array and boxing is zero (JMH `gc.alloc.rate.norm`), and the overhead does not exceed the values of 11.8 | **Partly met** **[V]**. Allocation: zero beyond the JDK's array and boxes without interceptors and with one on both JITs, and with three on the Graal JIT; **not with three on C2** (120 B/op more: the context values; AP0-P had 16 B more with two). Overhead against 11.8: met on the Graal JIT; on C2 met without and with one interceptor, not with three (22 ns against 13 ns for two; AP0-P's own two measure 24.4 ns on the same day); natively met with interceptors, 0.35 ns over without (10.35 against 10.0, within AP0-P's own spread today). Proposals: section 11, items 8 and 9 | 8; `jmh-graal-2.txt`, `jmh-c2.txt`, `call-overhead.txt`, `ap0p-*.txt` |
| A value class in a proxyable trait is converted when it is described and diagnosed when it is not. Java interfaces work as members of shapes (A-19) | **Met** **[V]**: check 13 (own key, generic bridge, result); negative `UsesCm` (R131, R130); check 12 (`[Counter, JNamed]`) | 4, 5 |

| Requirement of every phase | Result | Evidence |
|---|---|---|
| Conformance suite green on the JVM and in a native image | **Met on Windows** **[V]**: with Scala 3.9.0 every step of `verify-static.ps1`, phase 2's checks, the realistic module's dump, the scenarios, the corpus run and the scripted tests; with 3.10.1 the static set (13) | `final-verify-static.txt`, `final-verify-static-3.10.1.txt`, `final-checks.txt` |
| On Linux and Windows | **Met in CI** **[V]** after the merge: run 47007701403 of `master` `f40e476`, every job, the phase-5 steps on both systems included (17); at the time of this report's first version open | 14, 17; `followup-ci-run-47007701403.txt` |
| For Scala 3.9 LTS and the current Next release | **Met locally for the static set with 3.10.1** **[V]**, the phase-5 checks, native images and the link check included; not run with 3.10.1: the scenarios, the scripted tests, the corpus run | `final-verify-static-3.10.1.txt` |
| No new forbidden-API finding | **Met** **[V]**: 0 violations; the proxy-boundary uses listed, only in the runtime's proxy package and generated `Proxies` classes; `Method.invoke`/`invokeDefault` referenced nowhere; every `newProxyInstance` with a constant array | `final-forbidden-api-scan.txt` |
| Every unsupported construct of the phase covered by a negative test | **Met** **[V]** (negative check, 5) | `final-phase5-negative.txt` |
| The budgets of 14.4 | **Met before and after** **[V]**: class file 4,398 bytes per class unchanged; clean build 1.61 in the median; edit 2.26 s; native metadata alone 383.6 bytes per member (synthetic) and 412.4 in the median of three builds (realistic, every build under 450); JVM bootstrap 15.7 ms; native bootstrap 1.79 ms | 8 |

## 2. Milestone 1: the runtime and the API on ABI 3

Commit `e690c4a`. AP0-P's runtime (`spikes/ap0-proxy/proxy-runtime`, built against ABI 1) was rewritten onto the current
SPI and moved into `scala-ee-reflection-runtime`; the spike itself is unchanged **[V]**.

**API** (`scala-ee-reflection-api`, package `com.anjunar.scalaee.reflection.intercept`, `Intercept.scala`): `TargetSource[+T]`
with `TargetSource.fixed`, `InvocationContext` (`target`, `member: Member`, `parameters`, `proceed()`,
`proceedWith(Seq[Any])`, `attributes: scala.collection.concurrent.Map[String, Any]`), `Interceptor`, `ProxyHandler`,
`ObjectMethods`, `ProxyShape` and `ProxyFactory` as 11.6 lists them, with three additions: `ObjectMethods.TargetToString`
(CDI's RR-18, 9), `ProxyFactory.proxyability(cls): Either[String, ProxyShape]` (RR-4) and
`ProxyFactory.shapeFor(interfaces): Option[ProxyShape]` (RR-1, RR-4; commit `58b7b74`). `ClassRegistry.proxies` and
`ClassDescriptor.proxyShape` (7.2) exist. The annotation `com.anjunar.scalaee.reflection.annotation.proxied` is the
meta-annotation of 11.4. The two exceptions of 7.5 that phase 1 left to phase 5, `UnregisteredProxyShapeException` and
`UnmappedProxyMethodException`, are in `Exceptions.scala` and covered by `ErrorModelSuite` **[V]**.

**SPI.** `MetadataModule` is unchanged (ADR-028). The proxy creation call sites are a separate class,
`com.anjunar.scalaee.reflection.spi.ProxyModule`, in `src/main/scalajvm` of the api only, so that Scala.js and Scala
Native never see it (11.1, 13.7): `id`, `abiVersion`, `newProxyInstance(shape: Int, h: InvocationHandler): AnyRef` and the
final helper `noSuchShape`. The runtime finds the generated subclasses through `ServiceLoader` on the first use of
`registry.proxies`, not at registry assembly, joins each to the metadata module of the same id, checks its ABI version
and rejects two with one id (`Discovery.proxyModules`, `ModuleCallSites`). As for `MetadataModule`, the runtime's own
service file names an anchor class (`NoProxyModuleAnchor`) that is skipped by type, so that the service resource exists
in every native image and `--exact-reachability-metadata` needs no registration for it **[V]** (agent trace: three
`ServiceLoader` globs, 5).

**Encoded specification and index** (`Specs.scala`, `SpecCodec.scala`): additive extension records of format 2 (7):
`MethodSpec.proxyKeys` and `PropertySpec.proxyKeys` (`x b`), `IndexEntry.proxyable` and `notProxyable` (`x p`, `x q`),
`ModuleIndex.proxyShapes: Seq[ProxyShapeSpec]` (`x s`). Defaults keep every existing constructor call and every module
generated before phase 5 readable; `ProxyCodecSuite` round-trips the records and rejects malformed keys **[V]**.

**Runtime** (`scala-ee-reflection-runtime`, package `runtime.proxy`):

* `ProxyShapes` (shared by all platforms) lists the shapes from the indexes in module id order, the first module's
  copy of a combination that two modules register wins, a shape whose interface no module on the class path describes
  is left out and named in the message of a later request; answers `shapeOf`, `shapeFor` and `proxyability` from the
  index flags without loading a metadata class (11.4 "Index").
* `JvmProxyFactory`, `ShapeRuntime`, `MemberTable`, `ProxyInvocationHandler`, `Invocation` (JVM and native image): the
  pipeline of 11.2. Per shape a `ConcurrentHashMap[Method, KeyEntry]`; on a miss the key is built from `getName` and
  `getParameterTypes` and looked up in the merged table of the shape's interfaces and their described base traits, the
  most specific declaration winning (11.3). The target is resolved once per invocation and checked before the chain; the
  interceptors are evaluated once per member and proxy (`AtomicReferenceArray`); the chain is a value (`Invocation`)
  per step, not bound to a thread; the attributes map is created on first use and shared by the contexts of one
  invocation. Object methods per `ObjectMethods` without resolving the target (`Identity`).
* `ListingProxyFactory` (Scala.js, Scala Native): lists shapes and answers the questions; creating a proxy fails with
  `UnsupportedOperationException` after the closed-world check.
* `ProxyTesting`: a test seam (a factory with another creation function) that check 9's image B and the unit tests use;
  production code never reaches it.

**Forbidden-API scan** (`project/ForbiddenApiScan.scala`, `project/ClassFileReferences.java`): ADR-007's proxy-boundary
allowances (`Proxy`, `newProxyInstance`, `isProxyClass`, `getInvocationHandler`, `InvocationHandler`, `Method` with
`getName`, `getParameterTypes`, `getParameterCount`, `getDeclaringClass`) hold only in the runtime's proxy package and
in generated `Proxies` classes; `InvocationHandler` in the signature of `spi.ProxyModule`; `Method.invoke` and
`InvocationHandler.invokeDefault` are forbidden everywhere; every `Proxy.newProxyInstance` must receive an array of
class constants built in the same method (13.1 rule 7) **[V]** (`m1-forbidden-api-scan.txt`, `final-forbidden-api-scan.txt`).

Checks after milestone 1, from a detached snapshot of `e690c4a`: every step of `verify-static.ps1 -FreshCache` **[V]**
(`m1-verify-static.txt`).

## 3. Milestone 2: the generator

Commit `01c4ea2` (milestones 2 to 5 share one commit, because the fixtures of milestone 4 are what milestone 2 was
developed against).

**Keys (11.3).** For every trait and Java interface the run describes, `Extractor` decides proxyability and, for the
proxyable ones, records per member its JVM methods: the key of its own erased signature and those of every member it
overrides (`Symbol.allOverriddenSymbols`), from `Symbol.signature` (`paramSigs` without the integers of type-parameter
sections, `NameTransformer.encode`, `@targetName`, class names resolved to symbols and written as binary names from the
owner chain), with this generator's own erasure where the signature is not enough: an array of a value class
(`lengths(xs: Array[Meters])` gives `lengths([Lcom/acme/proxy/Meters;)D`, not `([D)`) and a result the signature does not
carry. The table maps both a getter and a setter key of a property (`note_$eq`, and `getX`/`setX` of a Java bean
property) to the property **[V]** (`KeyTableSuite`, 5.4).

**Deviation:** each record holds the full JVM method descriptor, `name(params)return`, not only the key of 11.3
(`find(I)` becomes `find(I)Ljava/lang/String;`). The key is the descriptor up to `)`, so lookups are unchanged; the
return type is what the generator needs to apply the JDK's return-type rule across the traits of a shape (R132) and what
the runtime needs to convert a value-class result (4). Cost: about 28 bytes per key, record included, in the class
file of a proxyable trait (8.6). Proposed correction: section 10, item 1.

**Proxyability (11.4).** Not proxyable, with the reason recorded in the index (`x q`) and in the build manifest (`q`):
a Scala `sealed` trait; a Java sealed interface; a member the generator cannot invoke or a property it cannot read (an
inline method is no obstacle: it is never called through a proxy); a value class in a signature that is not described
or has no public `val` for its underlying value (11.2); a key declared with return types the JDK refuses together
(`get()I` beside `get()Ljava/lang/Object;`, the JDK's rule that one return type must be assignable to all others); a
described base trait that is not proxyable (its members are dispatched through its metadata, ADR-012). One more rule
was found necessary **[V]**: a member returning a value class under a key that a generic member it overrides shares
with another return type (`trait NameBox extends GBox[Name] { def get(): Name }` declares `get()Ljava/lang/String;` and
the bridge `get()Ljava/lang/Object;`): the JDK passes two `Method`s with one key, one expecting the underlying `String`,
the other the boxed `Name`, and only `Method.getReturnType`, which ADR-007 does not allow at the boundary, could tell
them apart. Such a trait is not proxyable (R131); proposal in section 11, item 2.

**Requests (11.4).** A class requests its shape when it carries, on the class or on a member, an annotation whose class
carries `@proxied` directly or through other annotation classes, transitively (CDI's RR-2, cycles end the search), and
also when it inherits such an annotation from a base class or trait (8.7, `@notInherited` honoured). An annotation class
that carries such an annotation is a meta-annotation, not a request. A trait that requests gets a shape of its own
(target-less use); a class gets the minimal set of proxyable traits and Java interfaces it implements, platform
interfaces excluded; a described trait of the class that is not proxyable is left out with R131, so that a class whose
own trait is not proxyable falls back to the proxyable base trait. `reflectionProxyShapes` (new sbt setting,
`Seq[Seq[String]]`; generator option `--proxy-shapes "a,b;c"`) declares combinations known only at assembly: each entry
names traits, or one class whose minimal set is meant; names are Scala full names or JVM binary names, resolved by
walking packages and objects, because `Symbol.requiredClass` of a missing name enters a stub that fails the whole
inspector run **[V]** (negative check: an entry `neg.Missing` gives R135 and the run continues).

**Output** (`Generator`, `Emitter`; JVM only, where the module registers shapes): the shapes in the index (`x s`,
interfaces in canonical order, by binary name); `generated.<id>.Proxies extends spi.ProxyModule` with one case per
shape, each `Proxy.newProxyInstance(classOf[First].getClassLoader, Array[Class[?]](classOf[A], classOf[B]), h)`, split
into ranges above 64 shapes as the dispatchers are (10.7); its line in
`META-INF/services/com.anjunar.scalaee.reflection.spi.ProxyModule`; and
`META-INF/native-image/<organization>/<module name>/reachability-metadata.json` with one
`{ "type": { "proxy": [...] } }` entry per shape (plugin option `--native-image-dir`, `-test` appended for the test
configuration). For Scala.js and Scala Native (`--platform js|native`) the index carries the shapes and the flags, and
no call site and no JSON are written **[V]** (link check, 6). Example: [`ap0/phase5/fixture-metadata`](../../ap0/phase5/fixture-metadata).

**Diagnostics (11.4, 11.5)**, all warnings with the position of the class or member, each raised by the negative check
**[V]** (`final-phase5-negative.txt`):

| Code | Case |
|---|---|
| R130 `ProxyNotPossible` | A class requests a proxy and implements no proxyable trait or Java interface; names the class, the requesting annotation and the traits without descriptor |
| R131 `NotProxyable` | A trait that requests a shape, or a trait of a requesting class, is not proxyable; the reason of 11.4 |
| R132 `ShapeRejected` | Two traits of one shape declare one key with return types the JDK refuses together |
| R133 `NotIntercepted` | A requesting annotation on a method no trait of the class's shape declares (11.5 "Public method declared only in the class") |
| R134 `UndeclaredThrows` | An implementing method declares with `@throws` a checked exception its trait method lacks (11.5 "Checked exceptions") |
| R135 `ProxyShapeSetting` | An entry of `reflectionProxyShapes` names nothing on the class path |

**Generic arrays (10.5), found by the fixture.** The generator's dispatch code cast a parameter of type `Array[A]`
(erased to `Object`) to `Array[Any]`; a call with an `int[]` failed with `ClassCastException`. AP0-P's dispatch code was
hand-written and did it right; the generator had not implemented the rule of 10.5. It now passes such a parameter
through a generated generic helper (`genericArray[A](x: Any): Array[A]`), written into a class only where used **[V]**
(check 1, `Exotic.first[A](xs: Array[A])` with `Array(1, 2, 3)`; golden oracles of every fixture unchanged except where
the rule applies). The first version applied the helper to every array parameter erased to `Object`, including
`Array[?]` and `Array[? <: B]`; the corpus run then failed with ten syntax errors in generated sources of
scala-library (`Array.copyAs`, `ArrayOps.prependedAll`, `ArrayBuilder.addAll`, …), because a wildcard is no type
argument **[V]** (`corpus-run-ade1838-failed.txt`). Such a parameter keeps the cast to its wildcard array type, which
erases to no check (`8301fe0`); the corpus run passes **[V]** (`corpus-run.txt`). The fixtures had no wildcard array
parameter, so only the corpus run could find it; it is not part of `verify-static.ps1`, as phase 2 learned after its
merge (`docs/phase2/report.md`, 17).

**Report and manifest.** `--report` lists shapes, flags and keys; the manifest has `p <binary name>` and
`q <binary name> <reason>` lines for the module's traits **[V]** (golden oracles).

## 4. Milestone 3: the semantics of section 11

The handler of 2, now fed by generated tables. Rules as built, each with its check (5):

* **Value classes (11.2).** Parameters are converted by the argument's class, not by the declared type: under its own
  key a value-class parameter arrives as its underlying value; under the key of a generic member it overrides (a bridge,
  `Finder[UserId].find(Object)`) as the boxed value class. The handler boxes an argument only if it is not already an
  instance of the value class. A result is unboxed only if the called JVM method's stored return type is not the value
  class itself. Conversion goes through the value class's generated metadata (`construct`, `get`); interceptors see the
  value class **[V]** (check 13; unit test).
* **By-name** parameters pass through as `Function0` unevaluated **[V]** (check 1, `lazily`).
* **Generic arrays**: see 3 **[V]**.
* **Object methods**: `Identity` (no target resolved, no interceptor run), `Target` (all three delegated), and
  `TargetToString` (only `toString` delegated, CDI's RR-18) **[V]** (check 5).
* **Exceptions**: unchecked ones and checked ones the trait method declares with `@throws` arrive unchanged; an
  undeclared checked exception arrives as `UndeclaredThrowableException` with the original as cause, identical with
  and without interceptors **[V]** (check 6).
* **Target source** once per invocation, also when an interceptor proceeds twice; `null` or an object of the wrong class
  is an `ArgumentTypeException` before the chain **[V]** (check 2).
* **Asynchronous results**: an interceptor that attaches to a `Future`'s completion holds a resource until it completes
  **[V]** (check 4).

## 5. Milestone 4: conformance

Fixture modules under `ap0/phase5/`, all built with the plugin:

| Module | Content |
|---|---|
| `lib` (`ap0Phase5Lib`) | `@proxied` annotations: `Scoped`, `RequestScoped` (meta-annotated `@Scoped`, so transitive), `Logged`, `Remote`; the trait `Clock`; the Java interface `JNamed` (bean property, method, default method) |
| `fixture` (`ap0Phase5`) | AP0-P's fixture (`com.acme.proxy`) with its hand-written tables, call sites and JSON removed, the classes requesting through the library's annotations; added: `Exotic.lengths(Array[Meters])`, `Counter` with `NamedCounter extends Counter, JNamed`, `Finder[ID]`/`UserFinder` with the value class `UserId` |
| `app` (`ap0Phase5App`) | `AppService` requesting `[Auditable, Clock]` (traits of two modules); `ClockGreeter` whose `[Greeter, Clock]` is declared with `reflectionProxyShapes` |
| `negative`, `negative-lib` | One case per diagnostic (3) |
| `checks` (`ap0Phase5Checks`) | The 14 checks, the call-overhead loop |
| `keys` (`ap0Phase5Keys`) | The JVM test of the key tables |

**Checks 1 to 14** (`Phase5Checks.scala`; one line per check, compared between the JVM and the native image) **[V]**
(`final-phase5-checks-jvm.txt`, `final-phase5-checks-native.txt`):

| Check | AP0-P (E-22) | What it shows now |
|---|---|---|
| 01 method mapping | 1 | 40 JVM methods of 3 proxy classes mapped (16, 21, 3, as AP0-P), each result equal to the direct call, one miss per method, then identity hits |
| 02 contextual target | 2 | `target()` once per invocation; switched target; `null` and wrong class rejected before the chain |
| 03 interceptor chain | 3 | Order; interceptor function once per member and proxy; `proceed` zero, one and three times; `proceedWith` validated (type and count, also for a property write); exceptions through the chain; shared attributes; `proceed` on another thread; self-invocation not intercepted |
| 04 asynchronous result | 4 | Resource held until the `Future` completes |
| 05 object methods | 5 | `Identity`, `Target`, `TargetToString` |
| 06 exceptions | 6 | Unchecked, declared checked, undeclared checked |
| 07 target-less proxy | 7 | Abstract and concrete trait members through the `ProxyHandler` (Q-16); properties as `Property` |
| 08 unregistered shape | 8 | `UnregisteredProxyShapeException` before the JDK is asked; canonical order |
| 09 native registration | 9 | 8 shapes instantiated; images A, B, C below |
| 10 no `Method.invoke` | 10 | Every application method through generated dispatchers; with the scan and the agent trace |
| 11 shapes across modules | new | `[Auditable, Clock]` requested in the application module, `[Greeter, Clock]` from `reflectionProxyShapes`, `shapeFor` in any order |
| 12 Java interfaces | new (A-19) | `[Counter, JNamed]`: bean property read and written, method, default method; interceptors see `JNamed`'s descriptors |
| 13 value classes | new | Own key, generic bridge, result |
| 14 proxyability | new (RR-4) | `proxyShape` of classes and traits; `proxyability` with the reason |

The supported rows of 11.5 and where each is tested, on the JVM and in the native image **[V]**:

| 11.5 row | Check |
|---|---|
| Bean with a proxyable trait, final or a case class | 01, 02 (`UserRepoImpl` final, `FriendlyGreeter` a case class) |
| Method declared in a proxied trait, abstract or concrete (the class's override runs) | 01 (`Exotic.concrete`, `Base.describe`) |
| Self-invocation not intercepted | 03 |
| `val`, `var` and parameterless `def` as `Property` members, resolved on the current target | 01, 02, 03 (property write through `proceedWith`), 12 (Java bean property) |
| Method declared by several traits of one shape: one proxy method, the merge rule's descriptor | 01 (`find(I)` of `Auditable` and `UserRepo` maps to `Auditable.find`, as in AP0-P) |
| Target source returns `null` or the wrong type | 02 |
| Unchecked exceptions and errors; checked exceptions with and without `@throws` | 06 |
| Asynchronous results | 04 |
| Target-less proxy, abstract and concrete trait method | 07 |
| Value-class, by-name and generic-array parameters | 01 (by-name, generic and primitive arrays, `Array[Meters]`), 13 (value classes) |
| Generic traits | 01 (`Base[T]`, bridges), 13 (`Finder[ID]`) |
| Unregistered shape | 08 |

**Check 9** (`ap0Phase5Checks/phase5Native`, `project/Phase5.scala`) **[V]** (`final-phase5-check9.txt`): image A is the
production main with the generated call sites and *without* the generated JSON (removed from a copy of the class path),
so the call sites alone register the shapes; image B uses the test seam with interface arrays the builder cannot see,
with the generated JSON, so the JSON alone registers them; image C has neither and must fail with
`MissingReflectionRegistrationError`. A and B print the JVM's lines; C fails as intended. All three with
`--exact-reachability-metadata` and no hand-written metadata. A first version of image C passed, because it called
`ClassDescriptor.proxyShape`, which reaches `registry.proxies` and so the generated call sites: each main now takes its
own `proxyShapeOf` function **[V]**.

**Agent trace** (`ap0Phase5Checks/phase5Agent`) **[V]** (`final-phase5-agent.txt`): the native-image agent over the JVM run
records the 8 proxy shapes and the three `ServiceLoader` resource globs, and no reflective method access.

**Key tables against `Class.getMethods()`** (`ap0Phase5Keys/test`, `KeyTableSuite`) **[V]** (`final-phase5-keys.txt`): for every
trait and Java interface of the fixture corpus (the AP0 domain and app, phase 1, phase 2 with its Java classes, the
extension corpus, the annotation fixtures, phase 5's modules):

* 26 traits and Java interfaces, 23 proxyable; the three that are not (`p1.Animal`, `p1.Expr`, `p2.Mode`, all Scala
  `sealed`) carry their reason;
* every one of the 82 stored JVM methods of the 23 proxyable traits is a method of `Class.getMethods()`, return type
  included;
* every one of the 88 methods of `Class.getMethods()` of those traits (instance methods not declared by `Object`,
  without the compiler-added initialiser of a concrete trait `val`) is in the merged table of the trait and its
  described base traits and reaches a member of its JVM name, with its descriptor or a covariant one;
* the parameter classes of the descriptors accept what the JVM passes: equal, a value class the handler converts
  (`Exotic.length`: `Meters` against `double`; `UserFinder.load`: `UserId` against `long`), or more general than the
  JVM's erasure (`Exotic.text`, a union: `Object` against `CharSequence`; `Exotic.both`, an intersection: `Object`
  against `Auditable`; `Exotic.firstRef[A <: AnyRef](xs: Array[A])`: `Object` against `Object[]`). The last three are the
  descriptors' erasure of 10.3, not phase 5's; they make `proceedWith`'s validation weaker than the JVM's for such
  members (section 12, item 11);
* every method of the 8 registered proxy classes resolves (92 methods); the trait-`val` initialiser
  `com$acme$proxy$UserRepo$_setter_$origin_$eq` raises `UnmappedProxyMethodException` naming its JVM key.

One of its first runs failed 4 of 5 tests passing: the parameter-class test compared a union parameter too strictly
(a fault of the test, which now accepts a more general class).

**Negative check** (`ap0Phase5Negative/phase5NegativeCheck`) **[V]** (`final-phase5-negative.txt`): the generator over the
negative module with `--proxy-shapes "neg.A1,neg.B1;neg.JSealed;neg.Missing"`; every expected diagnostic present, no
other proxy diagnostic, and exactly the proxyable `[neg.Box]`, `[neg.Fine]`, `[neg.GBox]`, `[neg.Io]`, `[neg.Svc]`
registered in the call sites and the JSON.

| 11.4 / 11.5 row | Case in `neg` | Diagnostic |
|---|---|---|
| Scala `sealed` trait | `Sealed` (`@Remote`), `SealedImpl` | R131, R130 |
| Java sealed interface | `JSealed` in `--proxy-shapes` | R131 |
| Same key, incompatible return types, one trait | `IntBox extends Box[Int]` | R131 (the class gets `[Box]`) |
| Same key, incompatible return types, two traits | `[A1, B1]` in `--proxy-shapes` | R132 |
| Member whose key cannot be derived / not invocable | `Ctx` (context function), `Thermo` (opaque type, until phase 4) | R131 |
| Value class not described | `UsesCm` (`neglib.Cm` from a module without the plugin) | R131, R130 |
| Value-class result sharing a key with a generic member | `NameBox extends GBox[Name]` | R131 |
| Bean without proxyable trait | `Plain`; `UsesLib` (trait without descriptor) | R130 |
| Interceptor annotation on a method only the class declares | `SvcImpl.extra` | R133 |
| `@throws` the trait method lacks | `IoImpl.read` | R134 |
| Unknown name in `reflectionProxyShapes` | `neg.Missing` | R135 |
| Unregistered shape at run time | check 8 | `UnregisteredProxyShapeException` |
| Compiler-added member called through a proxy | `KeyTableSuite`, test 4 | `UnmappedProxyMethodException` |

**Golden oracles** (`ap0GoldenTest`): three new oracles (`ap0/phase5/lib-metadata`, `fixture-metadata`, `app-metadata`);
the existing ones changed only by data **[V]**: `x b` records in the specifications of proxyable traits, `x p`/`x q` in
the indexes, `p`/`q` in the manifests (`git diff cf90778 -- ap0/*-metadata`).

**CI and `verify-static.ps1`.** New steps in the job `checks` (Linux and Windows) and in `scala-next`: the negative check,
the key test, the 14 checks on the JVM and in native images (A, B, C), the agent trace; reports uploaded. CI was changed
and not run (nothing pushed). `verify-static.ps1` runs the same steps where the checkout has `ap0/phase5`.

## 6. Milestone 5: platform separation

The link check (`linkCheck`, `ap0/link-check`) gained a proxied trait (`link.Greeting` requested through an annotation
meta-annotated `@proxied`) and prints `registry.proxies.shapes`, `proxyShape`, `proxyability` and `isProxy`. It fails if the
Scala.js output references `java.lang.reflect.Proxy` or `InvocationHandler`, or if a JAR linked for Scala.js or Scala
Native contains a `Proxies` class or native-image metadata **[V]** (`final-link-check.txt`): 249 lines, identical on the JVM,
Node.js and natively (phase 3: 164, phase-5 milestone 1: 165); `proxy shapes: [link.Greeting]`, the shape of
`link.GreetingImpl`, the reason why `com.acme.domain.User` has none, and `isProxy` false on all three platforms; no
reference to `jl_reflect_Proxy` or `jl_reflect_InvocationHandler` in `main.js`; no call sites and no native-image
metadata in the four Scala.js and Scala Native JARs. On Scala.js and Scala Native, `newProxy` fails with
`UnsupportedOperationException` after the closed-world check (2); the link check does not call it.

One run of the link check failed in this work, for an environment reason: the sbt server of `verify-static.ps1
-FreshCache` had been started before `LLVM_BIN` was set, and Scala Native found no clang (the script sets the variable
only for servers it starts later). With the variable set before the server started, it passed **[V]**
(`log-link-check-no-clang.txt`). The script now sets `LLVM_BIN` before it restarts the server (report commit).

## 7. SPI, format and ABI

**ABI 3 stays, format 2 stays, the SPI changes only by additions (ADR-028)** **[V]** for what is listed:

| Change | Kind | Effect on modules of before |
|---|---|---|
| `spi.ProxyModule` (JVM only) | New abstract class beside `MetadataModule` | None: a module without shapes has no `Proxies` class; the runtime looks for one only on the first use of `registry.proxies` |
| `MethodSpec.proxyKeys`, `PropertySpec.proxyKeys`, `IndexEntry.proxyable`, `IndexEntry.notProxyable`, `ModuleIndex.proxyShapes`, `ProxyShapeSpec` | Fields with defaults; one new case class | Generated code does not construct specification objects (it holds the encoded text), so no generated class links against these constructors |
| Class record `x b str*` (after a property's or method's other records) | Extension record of format 2 | A reader of before skips unknown `x` sub-tags in class specifications (`SpecCodec` at `cf90778`, line 1263) |
| Index records `x s nat*` (before the first entry), `x p`, `x q str` (after an entry's `x a`) | Extension records of format 2 | The reader of before knows `n`, `c`, `a`, `m` in the index and skips the others (line 1422). The letters `s` and `q` also name class-level records of phase 2; the two grammars are separate, as the decoder's two contexts are |
| Manifest lines `p <binary name>`, `q <binary name> <reason>` | New manifest lines | The manifest reader of before skips unknown record tags (`BuildManifest` at `cf90778`, line 112), so an upstream module generated now is readable by a generator of before |

A module of before read by this runtime has no keys, no shapes and no flags: its traits answer `proxyability` with
"its module records no proxy keys for it (generated before phase 5?)" and it registers no shape; a module generated now
read by the runtime of before is read without its proxy data. Both **[V]** (`abi-probe.txt`): `scripts/AbiProbe.java` assembles the registry and decodes every class specification of the realistic module (1,088 classes, 45 sealed traits, two proxyable ones) with the runtime of `master` and of `8301fe0`, each over the module generated by `master` and by `8301fe0`: all four combinations are accepted and print identical member counts (1,089 lines, one SHA-256). Over the module of `master`, `registry.proxies` of `8301fe0` lists no shape and gives each trait the reason "its module records no proxy keys for it (generated before phase 5?)".

`MetadataModule`, `ClassMetadata`, `Abi.Version` and every generated entry point are unchanged; the dispatch contract
is untouched, so no stop was needed (brief: "stop and report if the dispatch contract would change") **[V]**
(`git diff cf90778` changes, of `spi`, only `Specs.scala` and `SpecCodec.scala`, and adds `ProxyModule.scala`; `MetadataModule.scala` and `ClassMetadata.scala` are unchanged).

## 8. Measurements

All from detached snapshots, one after the other, with nothing else building (machine load at the start: CPU 0 %, no
other JVM than an idle Bloop daemon; other Claude Code sessions open; `measure-synthetic-before.txt`, "machine load" lines). **Before** is `master` at `cf90778`
(`p5-before`), **after** is `8301fe0` (`p5-snap`). Windows 11, 28 logical CPUs; Oracle GraalVM 25.3.4.1. The driver
scripts are `driver-measure.txt`. **[V]** for every figure of this section.

### 8.1 Overhead per proxied call (14.4 "Proxy overhead", 11.8)

Method `Exotic.++(x: Int): Int`, as in AP0-P. JMH 1.37 (sbt-jmh), 2 forks, 5 warm-up and 5 measurement iterations of
1 s, average time, ± JMH's 99.9 % error (`ap0Phase5Jmh`, `ProxyCallBenchmark`); native image: the loop harness
`CallOverhead` (20 million calls per round, 7 rounds, the first 2 warm-up, median and range of the other 5; each variant
its own loop method), `ap0Phase5Checks/callOverhead`. As the same-machine baseline, AP0-P's own benchmark and loop
harness were run from `spikes/ap0-proxy` in the snapshot on the same day (`ap0p-*.txt`; the spike itself unchanged).
ns per call:

| Variant | HotSpot, Graal JIT (JMH) | HotSpot, C2 (JMH) | Native image (loop) |
|---|---|---|---|
| Direct call | 0.48 ± 0.00 | 0.37 ± 0.00 | 0.83 |
| JDK proxy, handler calls the target directly | 0.74 ± 0.00 | 0.84 ± 0.07 | 1.48 |
| JDK proxy, handler through `Method.invoke` (14.4 baseline) | 3.08 ± 0.15 | 5.55 ± 5.30 | — |
| Framework proxy, fixed target, 0 interceptors | 6.31 ± 0.58 | 8.25 ± 0.06 | 10.35 [10.31, 10.53] |
| … fixed, 1 interceptor | 6.90 ± 0.62 | 8.52 ± 0.14 | 11.80 [11.64, 11.90] |
| … fixed, 3 interceptors | 7.71 ± 0.75 | 22.11 ± 0.15 | 12.35 [12.31, 12.47] |
| … contextual target (a volatile read), 0 interceptors | 6.43 ± 0.42 | 8.28 ± 0.05 | 10.40 [10.32, 10.56] |
| … contextual, 1 interceptor | 7.14 ± 1.00 | 8.53 ± 0.09 | 11.87 [11.68, 11.96] |
| … contextual, 3 interceptors | 7.71 ± 0.88 | 22.00 ± 0.16 | 12.39 [12.15, 12.58] |
| *AP0-P today: 0 interceptors* | *6.77 ± 0.07* | *18.10 ± 0.91* | *10.04 [9.79, 11.24]* |
| *AP0-P today: 2 interceptors* | *7.57 ± 0.11* | *24.40 ± 3.09* | *14.25 [14.13, 15.70]* |
| *11.8 (AP0-P, E-22): 0 / 2 interceptors* | *7.2 / 7.7* | *11.0 / 13.0* | *10.0 / 14.3* |

The Graal column is the second run (`jmh-graal-2.txt`); in the first (`jmh-graal.txt`) one fork of
`proxy_fixed_0_interceptors` drifted from 9 to 22 ns over its iterations while its other fork stayed at 6 to 7 ns, and
`proxy_context_3_interceptors` scattered between 7.6 and 27 ns in both forks; the second run, right after, has no such
fork. Not explained: other Claude Code sessions were open on the machine, and whether one of them built during that run
is not known; the JIT recompiling is another candidate **[A]**. The loop harness on the JVM (`call-overhead.txt`) agrees for the
Graal JIT (6.5 to 7.4 ns); its C2 rows are not comparable, because on C2 it also puts the bare JDK proxy at 5.25 ns.

**Against 11.8** (the criterion: "the overhead does not exceed the values of 11.8"):

* **Graal JIT: met.** 6.3 to 6.4 ns without interceptors (11.8: 7.2; AP0-P today 6.8), 7.7 ns with three (11.8, two: 7.7).
* **C2: met without interceptors and with one** (8.3 and 8.5 ns against 11.0; AP0-P today 18.1). **Not met with three**:
  22 ns against 13.0 for two in 11.8; AP0-P's two interceptors measure 24.4 ns today, so the comparison with 11.8 is
  partly the machine's day: 11.8's C2 figures were "indicative" **[D]**, and today the same spike is 7 ns slower than
  them without interceptors.
* **Native image: not met by 0.35 ns without interceptors** (10.35 against 10.0; AP0-P today 10.04, its rounds ranging
  up to 11.24, so within AP0-P's own spread); **met with interceptors**: 11.8 and 12.4 ns with one and three against
  14.3 for two.

Where the time goes was not profiled, as in AP0-P; candidates for phase 6 as 11.8 lists them (an identity-hash method
cache, a fast path for fixed targets). The contextual target (a volatile read per call) costs no measurable time
against the fixed one.

### 8.2 Allocation per proxied call (19: zero beyond the JDK's array and boxing)

JMH `gc.alloc.rate.norm`, B/op (`jmh-c2.txt`, `jmh-graal-2.txt`):

| Variant | Graal JIT | C2 | Of it, the JDK's own (C2) |
|---|---|---|---|
| JDK proxy, direct handler | ≈ 0 | ≈ 0 | — (C2 removes the array and boxes when the handler is trivial) |
| Framework proxy, 0 interceptors (fixed or contextual) | ≈ 0 | 56 | 56: `Object[1]` (24) and two `Integer` (2 × 16), as AP0-P |
| Framework proxy, 1 interceptor | ≈ 0 | 56 | 56 |
| Framework proxy, 3 interceptors | ≈ 0 | 176 | 56; **120 more: the three `InvocationContext` values (40 bytes each)** |
| *AP0-P today, 0 / 2 interceptors* | *≈ 0 / ≈ 0* | *56 / 72* | *56; 16 more with two* |

**Met for 0 and 1 interceptor on both JITs and for every case on the Graal JIT; not met for 3 interceptors on C2.** With
one interceptor C2 scalar-replaces the context; with three it does not. A chain of contexts is a recursion (`proceed` →
next interceptor → `proceed`), and C2 inlines recursive calls only one level deep by default **[A]**
(`MaxRecursiveInlineLevel`). The contexts are values by design (11.6: `proceed` from another thread, several times), so
one mutable context per invocation is not an option. AP0-P did not meet it either with two interceptors (16 B, 11.8).
Proposal: section 11, item 8.

### 8.3 First use of a shape (14.4, 11.8)

`ap0Phase5Size100/sizeMeasure`, main `FirstCallMain` over the 100-shape synthetic module, five fresh JVMs (Graal JIT) and
one native run (`size-and-first-use.txt`). Per shape: the first proxy (on HotSpot the JDK spins the proxy class; the
member table is built), its first call (one method-table miss), a second call, a second proxy. Shapes 2 to 100, median;
range over the five JVMs:

| Step | HotSpot | Native image | AP0-P (11.8) |
|---|---|---|---|
| Registry, factory and descriptors, once | 120 to 126 ms | 1.7 ms | 110 to 124 ms; 1.4 ms |
| First proxy of a shape (JDK class and member table) | 755 to 797 µs | 10.5 µs | 0.47 to 0.52 ms + 0.19 to 0.20 ms; 7.7 µs |
| Its first call | 38 to 40 µs | 3.6 µs | 21 to 23 µs; 2.6 µs |
| Second call | 2.2 to 2.3 µs | 0.1 µs | 1.7 to 1.8 µs; 0.1 µs |
| Second proxy of the shape | 16 to 17 µs | 0.2 µs | 12 µs; 0.3 µs |
| Shape 1 (class loading of the proxy runtime included): first proxy | 13.7 to 15.5 ms | 77 µs | 27 to 37 ms |
| Total for 100 shapes (proxy and first call) | 102 to 113 ms | 1.8 ms | 101 to 116 ms; 1.2 ms |

**About 0.8 ms per new shape on HotSpot before its first call returns**, as in 11.8 (0.7 ms), and about 14 µs in a native
image (11.8: about 10 µs). Not measured: HotSpot with an AOT cache (section 12, item 7).

### 8.4 Native executable size per shape (14.4 "Proxy shapes")

Synthetic modules with 1, 10 and 100 shapes of a five-member trait (`project/Phase5Size.scala`; the real generator, the
same form as AP0-P's), two images each: **proxies** (one proxy per shape, every member called through it; generated call
sites and JSON) and **descriptors only** (the same members through descriptors, the generated JSON removed); both
`--exact-reachability-metadata`, both print the same checksum (`size-and-first-use.txt`):

| Shapes | Proxies [bytes] | Descriptors only [bytes] | Difference [bytes] |
|---|---|---|---|
| 1 | 15,765,504 | 15,499,264 | 266,240 |
| 10 | 15,867,904 | 15,540,224 | 327,680 |
| 100 | 17,833,984 | 15,892,480 | 1,941,504 |

Marginal cost per shape between 1 and 100 shapes: 20,894 bytes with proxies, 3,972 for descriptors only, so **16,922
bytes per shape of a five-member trait are attributable to the proxy** (AP0-P: about 22.5 KB). The **fixed cost of the
proxy runtime and the first shape is 266,240 bytes** (AP0-P: 159,744). The runtime is larger than AP0-P's: value-class
conversion, `ObjectMethods`, the closed-world messages, `proxyability`, `shapeFor`, the `ServiceLoader` discovery of
`ProxyModule` and its ABI check, and `TrieMap` for the attributes **[A]** for the attribution: the images were not
analysed per class. No budget exists for either figure (14.4 names the measure, not a limit).

### 8.5 The budgets of 14.4, before and after

`scripts/measure-phase1.ps1 -Parts clean,edit,static,native` on each snapshot (five runs per number, a fresh sbt server
with a private, empty action cache) and `ap0Realistic/measureNative` three times on each (Q-40)
(`measure-synthetic-before.txt`, `measure-synthetic-after.txt`, `realistic-measurements-{before,after}-{1,2,3}.txt`).
Synthetic module: 1,112 classes, 12,140 members; realistic module: 1,088 classes, 17,659 members.

| Measure (14.4) | Budget | Before (`cf90778`) | After (`8301fe0`) | Verdict |
|---|---|---|---|---|
| Generated source per class | at most 60 lines | 49.7 lines | 49.7 lines | met |
| Generated class file per class, module class included | at most 4.5 KB | 4,398 bytes | 4,398 bytes (+89 bytes over all 1,114 files) | met |
| Clean build: generator's own time plus second pass, relative to plain compilation | at most 2 times | 1.57 per run (1.39 to 2.25) | 1.61 per run (1.51 to 1.73) | met in the median; one run before at 2.25 |
| Edit of one class: generator plus second pass | at most 4 s | 2.20 s (2.13 to 2.35) | 2.26 s (2.17 to 2.42) | met |
| Native metadata alone per described member, synthetic module | at most 450 bytes | 384.6 (4,669,440 bytes) | 383.6 (4,657,152 bytes) | met |
| Native metadata alone per described member, realistic module, three builds | at most 450 bytes | 401.5, 397.3, 396.6; median 397.3 | 412.4, 426.8, 397.3; median 412.4 | met in every build |
| JVM registry bootstrap added by the index | at most 30 ms | 14.3 ms (104.5 − 90.2) | 15.7 ms (111.5 − 95.8) | met |
| Native registry bootstrap at 1,112 classes | no regression (1.6 ms) | 2.26 ms (1.88 to 2.77) | 1.79 ms (1.75 to 2.11) | met within noise (phase 3: 1.71 and 1.76) |

Reported without a budget (Q-34), bytes:

| Native growth | Synthetic, before | Synthetic, after | Realistic, before (median) | Realistic, after (median) |
|---|---|---|---|---|
| Executables with / without / reachable | 28,004,352 / 14,708,736 / 23,334,912 | 28,012,544 / 14,716,928 / 23,355,392 | 43,896,832 / 15,843,328 / 36,876,288 | 43,909,120 / 15,855,616 / 36,626,432 |
| Growth per class (per member) | 11,956 (1,095) | 11,956 (1,095) | 25,784 (1,589) | 25,784 (1,589) |
| Application code made reachable per member | 711 | 712 | 1,191 | 1,176 |
| Metadata alone per member | 384.6 | 383.6 | 397.3 | 412.4 |

Readings:

* **Phase 5 costs a program without proxies almost nothing** **[V]**: the synthetic executables with metadata differ by
  8 KB, the growth per class is identical to the byte, the metadata alone moves by −1 byte per member. The proxy runtime
  is reachable only through `registry.proxies` and `proxyShape`, which these programs do not call; the codec's new
  records cost nothing measurable.
* **The realistic module's "metadata alone" rose by 15 bytes per member in the median, and that is the third
  executable's noise, not phase 5** **[V]**: the executable with metadata grew by 12 KB (0.7 bytes per member), the one
  without by 12 KB too, while the "application reachable" executable, against which metadata alone is computed, fell by
  250 KB; across the three builds of one commit it moved by 410 KB (after) and 102 KB (before). Q-40's proposal, the
  median of three builds, does not remove a spread of this size; comparing the executables *with* metadata directly
  would (section 11, item 7).
* **Generator time.** The clean-build generator's own time is 2.95 s against 2.88 s, the edit's 1.28 s against 1.25 s
  **[V]**. Before the fix of `ade1838` the request scan had added about a second to a full run of the synthetic module
  (13).

### 8.6 Class files

`classfiles.txt` **[V]**:

* **Key records**: on the realistic module the two proxyable traits grew by 144 bytes (`Repository`, 5 keys) and 113
  bytes (`Audited`, 4 keys), about 28 bytes per key; the synthetic module's generated class files by 89 bytes in all.
* **Index**: the realistic module class grew by 7,343 bytes, nearly all of it the reason text of its 45 sealed `Event`
  traits (`x q` with 158 characters each, percent-encoded; about 163 bytes per trait in the class file). A reason code instead of the text would save about 7 KB per
  45 sealed traits (section 12, item 12).
* **Call sites**: `Proxies` is 1,347 bytes with one shape, 1,761 with 10, 6,276 with 100 (about 50 bytes per shape;
  split into two range methods above 64 shapes); 1,722 bytes for the fixture's six shapes. The class-file budget is an
  average per described class, module class included; the module with 100 shapes averages 2,881 bytes per generated
  class file, the fixture 2,936.

## 9. CDI requirements (section 14 of the CDI draft)

The CDI draft (`scala-ee-cdi/docs/ARCHITECTURE.md`, section 14) lists RR-1 to RR-22; the brief named RR-1 to RR-19. Every
one that concerns phase 5, and the others for completeness **[V]** where a check is named, **[D]** for the CDI draft's
own statements:

| Id | Requirement (short) | Result |
|---|---|---|
| RR-1 | Proxy runtime and API with `registry.proxies`, `TargetSource`, `Interceptor`, `InvocationContext.member`, `ObjectMethods`, `isProxy`, `newTargetless`, plus `shapeFor(interfaces)` | **Met** **[V]**: 11.6 as listed, `shapeFor` added (`58b7b74`, check 11, unit test). Not published: nothing was published, so CDI's E-C1 still compiles against the API without `proxies` |
| RR-2 | Shape requests through meta-annotations, transitively | **Met** **[V]**: `RequestScoped` is meta-annotated `@Scoped`, which carries `@proxied`; `UserRepoImpl` gets its shape through it (check 1). Deviation from 11.4's one level; proposed correction: section 10, item 3 |
| RR-3 | Shapes from producer result types | **Not built.** 11.4 gives a member annotation a different meaning: it requests the shape of the *declaring class* (an interceptor binding on a method). A producer's `@RequestScoped def session: UserSession` would request the class's shape too, not `UserSession`'s. Reading the annotation's target from its class would need a rule the generator cannot know (is `@RequestScoped` on a method a binding or a scope?). Proposal (section 11, item 3): a second meta-annotation, for example `@proxiedResult`, on CDI's scope annotations, or a member-level directive; until then `reflectionProxyShapes` can declare `UserSession` by name |
| RR-4 | Proxyability and shape facts with reasons, at run time and in the manifest | **Met** **[V]**: `ClassDescriptor.proxyShape`, `ProxyFactory.proxyability` with the reason of 11.4, `shapeFor`; index flags `x p`/`x q`; manifest lines `p`/`q` (check 14, golden oracles) |
| RR-5 | Root-driven scope following CDI's discovery | **Not addressed**: a scope change of phase 3's follow-up, not of phase 5. One part touches proxies: "the traits a root's proxy shape needs" are described only if the scope describes them; today a trait without descriptor gives R130 for its class (negative `UsesLib`) |
| RR-6 to RR-8 | Conformance algebra, matching with bindings, skeleton types | Phase 4; not touched |
| RR-9 | No generator extension point needed | Recorded; nothing built |
| RR-10 | Documented downstream-plugin contract; `reflectionProxyShapes` built | **`reflectionProxyShapes` built** **[V]** (check 11, negative check); the contract document itself is not written |
| RR-11 | Run-time duplicate rules of 9.6 | Built before phase 5 (`a7dee94`) **[D]**; for proxy shapes a combination that two modules register is one shape, the first module's in id order, by the code of `ProxyShapes`; **not tested** (12) |
| RR-12 to RR-14 | Positions, annotation type arguments, build-time initialisation | Not touched |
| RR-15 | Java interfaces in proxy shapes (A-19) | **Met** **[V]**: `[Counter, JNamed]` with a Java interface of another module, bean property, method, default method, interceptors (check 12); `KeyTableSuite` covers phase 2's Java interfaces. JDK interfaces such as `java.sql.Connection` have no descriptor and cannot be shape members (11.3: their keys need described members) **[V]** (negative `UsesLib` shows the diagnostic for an undescribed trait). Open: JDK interfaces, 12 |
| RR-16 | Private access stays as built | Unchanged **[V]** (verify-static: extension corpus, private-access scenarios) |
| RR-17 | Scala.js and Scala Native registry and link check | Unchanged and extended **[V]** (6) |
| RR-18 | Mixed `ObjectMethods` policy | **Met** **[V]**: `ObjectMethods.TargetToString` (check 5) |
| RR-19 | Build-time report of self-invocations | **Not built**: needs the generator to enter method bodies, which it does not (4.2). Estimate in 12 |
| RR-20 | Invocable signatures with opaque types | Phase 4. Effect on proxies **[V]**: a trait with an opaque type in a signature is not proxyable (negative `Thermo`), because its member is not invocable; with RR-20 it becomes proxyable without further proxy work **[A]** |
| RR-21 | No diagnostic and no shape for a class without proxyable trait | **Not met by decision of the document**: 11.5 requires the diagnostic (R130), and phase 5 builds 11.5. No shape is registered for such a class, as RR-21 asks; the diagnostic is a warning, so the build does not fail, and with `reflectionStrict` it would. Proposal: section 11, item 4 |
| RR-22 | Shapes requested by a parameter annotation (`@Delegate`) | **Not built**: 11.4 has class and member requests only. What it would take: parameter annotations are already extracted (phase 2, site `Parameter`); a request rule "a parameter annotation requests the shape of the parameter's type" and its diagnostics, about a day **[A]**; section 11, item 3 |

## 10. Deviations from the architecture document, with proposed corrections

`docs/ARCHITECTURE.md` was not changed. Each deviation with the text proposed for it:

1. **11.3, the stored form of a key.** Built: the full JVM method descriptor (`find(I)Ljava/lang/String;`); the key is
   its prefix up to `)`. Proposed text for 11.3 "Build time": "… records, for every member the trait declares, the JVM
   methods that reach it, as name and JVM method descriptor (`find(I)Ljava/lang/String;`); the key is the descriptor
   without its return type. The return type lets the generator apply the JDK's return-type rule across the traits of a
   shape and the runtime convert a value-class result." **[V]** (3, `KeyTableSuite`).
2. **11.3, value-class arrays: [A] becomes [V].** The rule of the last derivation row holds: `lengths(xs: Array[Meters])`
   gives `lengths([Lcom/acme/proxy/Meters;)D`, and the JVM agrees **[V]** (`KeyTableSuite`; check 1). Proposed: replace
   "**[A]** for keys: AP0-P's fixture had no such member (R17)" by "**[V]** for keys (phase 5)".
3. **11.4, requests.** 11.4 states one level: "an annotation whose class carries the meta-annotation `@proxied`".
   Built: directly or through other annotation classes, transitively (RR-2), and also when the class inherits the
   annotation (8.7; `@notInherited` honoured). Proposed text: "… carries, on the class or on a method, written there or
   inherited (8.7), an annotation whose class carries `@proxied` directly or through other annotation classes (as
   `metaAnnotatedWith` follows them, 8.5) …". A downstream annotation that must not be inherited, such as a target-less
   client marker on a trait, carries `@notInherited`.
4. **11.4, proxyable traits: rows to add** **[V]** (negative check): "A member returning a value class under a key that a
   generic member it overrides shares with another return type (`NameBox extends GBox[Name]`): not proxyable; only
   `Method.getReturnType` could tell the two JVM methods apart (section 11, item 2, of the phase-5 report)"; "A described base
   trait that is not proxyable: not proxyable, because its members are dispatched through its metadata"; "An inline
   method: no obstacle, it is never called through a proxy"; "A member with an opaque type in its signature: not
   invocable until phase 4 (16.6), so the trait is not proxyable". And to "Shape of a class": "A described trait of the
   class that is not proxyable is left out with a diagnostic; its proxyable base traits stay candidates."
5. **11.4, index.** "whether a trait is proxyable and which shape a class has is recorded in the module index". Built:
   the index records each trait's proxyability (and the reason) and the module's shapes; a class's shape is derived at
   run time from its base classes, which the index also records, and the flags **[V]** (check 14); that the question
   loads no metadata class is read from the code, not tested **[A]** (section 12, item 8). Proposed: "… the proxyability
   of every trait, with its reason, and the module's shapes are recorded in the module index; the shape of a class is
   derived from its base classes, which the index lists, so these questions load no metadata class."
6. **11.6, API.** Three additions: `ObjectMethods.TargetToString` (RR-18), `ProxyFactory.proxyability` (RR-4),
   `ProxyFactory.shapeFor` (RR-1, RR-4). Proposed: add them to the listing.
7. **11.2, value-class representation.** "The handler converts between this and the descriptor representation"
   holds, with a precision found by check 13 **[V]**: under the key of a generic member the value class is overridden
   by (a bridge, `find(Ljava/lang/Object;)`), the JDK passes the *boxed* value class, not the underlying value.
   Proposed sentence: "Parameters are converted by the class of the argument the proxy passes (the underlying value
   under the member's own key, the value class itself under a bridge's); results by the return type of the called JVM
   method."
8. **10.5 and E-22: generic arrays were not handled by the generator.** 11.2 cites E-22 for "casts to `Array[?]` or uses
   a generic helper, never to `Array[Any]`"; AP0-P verified it with hand-written dispatch code, and the generator still
   emitted `Array[Any]` until this phase (3). Not a text deviation; the state line of 10.5 should say the rule is now
   generated and tested (check 1).
9. **10.1, the proxy class.** "its name and how the runtime finds it are fixed in phase 5". Proposed text: "The SPI class
   is `com.anjunar.scalaee.reflection.spi.ProxyModule` (`src/main/scalajvm` of the api); the generator writes
   `generated.<module id>.Proxies extends ProxyModule` for every module that registers shapes, and names it in
   `META-INF/services/com.anjunar.scalaee.reflection.spi.ProxyModule`. The runtime loads them through `ServiceLoader` on
   the first use of `registry.proxies`, joins each to the metadata module of the same id and checks its ABI version.
   Shape `n` of a module's index is case `n`." **[V]** (2).
10. **ADR-007 and 13.5, the SPI signature.** ADR-007 says the type `InvocationHandler` "also appears in the SPI signature
    `MetadataModule.newProxyInstance`", and that the boundary APIs are allowed "in generated module classes". Built, as
    10.1 and ADR-028 decided: `MetadataModule` is unchanged, `InvocationHandler` appears in `ProxyModule.newProxyInstance`,
    and the boundary allowances hold in the runtime's proxy package and in generated `Proxies` classes only **[V]**
    (scan). Proposed: name `ProxyModule` and `Proxies` in both places.
11. **11.5, "Bean without proxyable trait".** Built as written (R130, a warning). CDI's RR-21 asks for no diagnostic;
    see section 11, item 4.
12. **11.1 "State"** and **19**: AP0-P's runtime is now in `scala-ee-reflection-runtime` on ABI 3 and the fixture in
    `ap0/phase5`; the checks run in CI (changed, not run) and locally on Windows only, not on Linux (12).

## 11. Decisions proposed to the owner

1. **Full descriptors as the stored key form** (section 10, item 1). Cost: about 28 bytes per key, key and record together, in a proxyable trait's class file
   (8). Recommendation: accept.
2. **A value-class result under a shared generic key** (3; section 10, item 4). Two options: (a) keep such traits non-proxyable (built);
   (b) allow `Method.getReturnType` at the proxy boundary, beside `getParameterTypes`, so that a miss can pick the entry by
   the full descriptor. (b) is about 30 lines (scan allowance, lookup by descriptor on a miss, the generator rule
   removed) and makes `NameBox` proxyable; it widens ADR-007 by one read-only accessor of the same kind, used once per
   `Method`. Whether `getReturnType` works under `--exact-reachability-metadata` for a proxy's `Method` was not tried
   **[A]**. Recommendation: (b), with a native-image check.
3. **Shapes from producer result types (RR-3) and from parameter annotations (RR-22).** 11.4 gives a member annotation
   one meaning, "intercept the declaring class". Proposal: a second meta-annotation, `@proxiedResult`, on annotation
   classes whose use on a method, `val` or `def` requests the shape of the *result type* (CDI's scope annotations would
   carry both), and `@proxiedParameter` (or a rule on `@proxied`'s use site) for a parameter annotation requesting the
   shape of the parameter's type (`@Delegate`). Each about a day with its negative cases **[A]**. Recommendation: build
   both as a phase-5 follow-up before CDI's phase C2.
4. **A class without proxyable trait that requests a shape (RR-21 against 11.5).** Options: (a) keep R130 as a warning
   (built; CDI's own validator reports the injection point later anyway); (b) an argument `@proxied(optional = true)`
   whose requests report R130 as an info; (c) drop R130. Recommendation: (b): CDI marks its scope annotations optional,
   an interceptor binding stays a warning, because an intercepted class without a trait is never intercepted.
5. **Request inheritance** (section 10, item 3). Built: requests are inherited from base classes and traits as effective annotations
   are (8.7). CDI reads type-level annotations from classes only (S ch. 4, CDI draft 4.8). Recommendation: keep, and let
   a downstream framework mark an annotation that must not be inherited with `@notInherited`.
6. **`ProxyTesting`** is a public object in the runtime (`runtime.proxy`), used by check 9's image B and the unit tests.
   Recommendation: keep it, documented as a test seam, until a test kit exists (phase 6).
7. **Q-40** (the realistic module's figure as the median of three builds): this phase measured three builds before and
   three after (8.5) **[V]**. The executables *with* and *without* metadata are stable to about 30 KB between builds of
   one commit; the executable "without metadata, application reachable" moved by 102 KB and 410 KB, and metadata alone
   (with − reachable) inherits it: 396.6 to 401.5 bytes per member before, 397.3 to 426.8 after, for code that is the same
   for this program. The median of three does not remove a spread of this size. Recommendation: keep the budget on
   metadata alone, measured as the median of three builds, and judge a *change* between two commits by the executables
   with metadata (here +12 KB, 0.7 bytes per member), which do not depend on the third executable.
8. **Allocation with interceptors on C2** (8.2). Section 19 asks for zero allocation beyond the JDK's; with three
   interceptors on C2 the three context values (120 bytes) escape, as AP0-P's did partly with two (16 bytes; 11.8). The
   contexts are values by design (11.6). Options: (a) state the criterion as met for calls without interceptors and with
   one, on both JITs, and for every chain on the Graal JIT, and record the C2 figure for longer chains in 11.8; (b) look
   in phase 6 for a context form C2 can scalar-replace through a recursive chain (for example one value per invocation
   that holds the position and is copied only when an interceptor keeps it or proceeds from another thread), with a
   JMH check. Recommendation: (a) now, (b) as a phase-6 experiment.
9. **The 11.8 comparison** (8.1). Against 11.8's values the native path without interceptors is 0.35 ns slower (10.35
   against 10.0), within the spread of AP0-P's own harness on the same day (9.79 to 11.24 ns); C2 with three interceptors
   is 22 ns against 13 ns for two, while AP0-P itself measures 24.4 ns for two today. Recommendation: replace 11.8's table
   by this phase's, measured beside AP0-P on one day, and keep "indicative".

## 12. Open issues

1. **CI** was changed and not run: nothing was pushed. The phase-5 steps have run on Windows only; Linux not tried.
2. **Scala Next** (3.10.1): the static set passes, phase 5's checks and native images and the link check included
   **[V]**; the scenarios, the scripted tests and the corpus run were run with 3.9.0 only.
3. **Two modules registering one shape**: one shape, the first module's in id order, by code; no test (9, RR-11).
4. **JDK interfaces as shape members** (`java.sql.Connection`, CDI's RR-15): their keys need described members; JDK
   classes are not described (no TASTy, and phase 3's adoption reads dependency JARs, not the JDK's modules) **[A]**.
   Open until the owner decides whether the generator may describe JDK interfaces from their class files.
5. **RR-3, RR-19, RR-22** not built; proposals in section 11, item 3; RR-19 needs the generator to enter method bodies (4.2), about
   two days for a report of `this.m()` calls to proxied members **[A]**.
6. **Where the handler's time goes** was not profiled (11.8; candidates for phase 6 in 8).
7. **First use with an AOT cache** on HotSpot (13.6) not measured.
8. **`proxyShape` loading metadata**: `ClassDescriptor.proxyShape` answers from the index flags and the base-class list,
   but the descriptor itself may already have loaded its metadata class for other reasons; that no metadata class is
   loaded *by the question* was established by reading the code (`ProxyShapes` uses `slot.entry` only), not by a test
   **[A]**.
9. **The sample build** (`verify-sample.ps1`) and the BSP probe were not run: both publish to the local Ivy repository,
   which this work did not touch; the scripted tests cover the published plugin with a scratch Ivy home (13).
10. **`reflectionProxyShapes` through the published plugin**: tested in this repository's build (`ap0Phase5App`), not
    in a scripted test.
11. **`proceedWith` validation for unions, intersections and generic reference arrays** (5, key test): the descriptor's
    parameter class is `Object` where the JVM's erasure is narrower (`CharSequence`, `Auditable`, `Object[]`), so
    replaced arguments of a wrong class pass validation and fail later with `ClassCastException` in the dispatcher. This
    is the erasure of 10.3 (phase 1), which `proceedWith` inherits; not changed here.
12. **Reason text in the index**: each non-proxyable trait carries its reason as text (`x q`), about 163 bytes per sealed
    trait in the module class (8.6). A reason code for the fixed reasons (sealed, Java sealed, base trait, …) expanded
    by the runtime would save most of it; a format addition, not done.
13. **The first Graal-JIT JMH run** had two forks that drifted (8.1); not explained.
14. **Proxy runtime size**: the fixed native cost of the proxy runtime and the first shape is 266 KB against AP0-P's
    160 KB (8.4); not analysed per class.

## 13. Verification: what ran when

All on Windows, from detached snapshot worktrees of this branch (`p5-snap`), each sbt server freshly started with a
private, empty action cache unless the line says otherwise **[V]**:

| When | Commit | What | Result | Evidence |
|---|---|---|---|---|
| After milestone 1 | `e690c4a` | `verify-static.ps1 -FreshCache` | Every step ok | `m1-verify-static.txt`, `m1-forbidden-api-scan.txt` |
| After milestones 2 to 5 | `58b7b74` | `verify-static.ps1 -FreshCache`, with phase 2's checks and registry dump | Every step ok but the link check, which found no clang (6); the comparison with milestone 1 showed the generator's own time on the synthetic module up from 4.15 to 5.1–5.25 s, fixed in `ade1838` (3) | `verify-static-58b7b74.txt`, `log-link-check-no-clang.txt` |
| Final static set, Scala 3.9.0 | `ade1838` | `verify-static.ps1 -FreshCache` with phase 2's checks and registry dump: unit tests, golden test, scans, the 1,000-member class, agent trace, conformance and registry dumps of the fixture and the synthetic module (JVM and native image), calls over every member, no-module checks, extension corpus, effective annotations, phase-1 checks, concurrency, allocation, isolation, duplicates, phase 5's negative check, key test, 14 checks (JVM and native images A, B, C) and agent trace, link check | Every step ok; every result file equal to that of `58b7b74` except times and the link check's (that run's file was a stale copy of milestone 1's, its own link check having failed) | `final-verify-static.txt` and the `final-*.txt` results |
| Final static set, Scala 3.10.1 | `ade1838` | The same set with Scala 3.10.1, the link check included (phase 3 had not run it with 3.10.1) | Every step ok; the golden test byte-identical to the 3.9.0 oracles | `final-verify-static-3.10.1.txt` |
| Further checks | `ade1838` | Phase 2's negative check; the realistic module's sizes and registry dump (94,171 lines, JVM and native image identical, as in phase 3); the 27 steps of `verify-incremental.ps1 -FreshCache -Batch`, the five annotation and the four private-access scenarios (`-Batch`) | All pass | `final-checks.txt` |
| Corpus run | `ade1838`; `8301fe0` | `ap0Corpus/corpusRun` (`sbt --server -batch`, `-Xmx6g -Xss4M`) | Failed on `ade1838` (ten syntax errors in generated scala-library sources, 3); passed on `8301fe0`, run in the branch's worktree: three JARs generated and compiled without error, scala-library 721 files as in phase 3 | `corpus-run-ade1838-failed.txt`, `corpus-run.txt` |
| Scripted tests | `8301fe0` | `sbtScalaEeReflection/scripted` with `-Dsbt.ivy.home` set to a scratch directory for the sbt server and, through `scriptedLaunchOpts`, for every scripted build | All nine pass: `adopt`, `annotation-hash`, `basic`, `cache`, `export-jars-false`, `publish`, `scope-annotated`, `stale-tasty`, `three-levels`; everything published went to the scratch directory | `final-scripted.txt` |

`8301fe0` changes, against `ade1838`, only the generated dispatch code of parameters typed `Array[?]` or `Array[? <: B]`
with an erasure of `Object`; no fixture of the static set, the scenarios or the scripted tests has one (the golden test
is unchanged by it) **[V]**, so their results stand for `8301fe0` **[A]** for everything the golden test does not cover.

**The local Ivy repository.** The task allowed `publishLocal` only into a scratch Ivy home. Before the scripted tests a
single `scalaEeReflectionApi/publishLocal` with `-Dsbt.ivy.home=<scratch>` showed sbt 2.1.2 publishing to
`<scratch>/local`; the SHA-256 of every JAR under `~/.ivy2/local/com.anjunar/{scala-ee-reflection-*,
sbt-scala-ee-reflection_sbt2_3}` and `~/.ivy2/local/scalaee.scripted` was the same before and after the whole work
**[V]** (`final-scripted.txt`, last lines).

Not run: the sample build and the BSP probe (section 12, item 9); CI (section 12, item 1).

## 14. Continuous integration

`.github/workflows/ci.yml`, changed and not run (nothing pushed): in the job `checks` (Linux and Windows) the steps
"Phase 5 - proxy diagnostics (11.4, 11.5) and the key tables against Class.getMethods() (JVM)"
(`ap0Phase5Negative/phase5NegativeCheck ap0Phase5Keys/test`) and "Phase 5 - proxy conformance on the JVM and in native
images (call sites only, JSON only, negative control), agent trace" (`ap0Phase5Checks/phase5Checks phase5Native
phase5Agent`), with the reports uploaded; in the job `scala-next` (Linux, Scala 3.10.1) the same five tasks. The golden
test and the forbidden-API scan of the phase-5 fixtures run inside the existing `ap0GoldenTest` and
`forbiddenApiCheck`; the link check's new assertions inside `linkCheck`. The measurement projects (`ap0Phase5Jmh`,
`ap0Phase5Size*`, `callOverhead`) are not in CI.

## 15. Commits

| Commit | Content |
|---|---|
| `e690c4a` | Milestone 1: proxy runtime and interception API on ABI 3 |
| `01c4ea2` | Milestones 2 to 5: generated key tables, shapes, call sites and registration; fixtures, checks, CI, link check, measurement programs |
| `58b7b74` | `ProxyFactory.shapeFor` (RR-1, RR-4) |
| `d0762a1` | `callOverhead`, the loop harness as a measurement task |
| `ade1838` | The generator reads each base class's requesting annotations once (found by `verify-static.ps1`'s comparison, 13) |
| `8301fe0` | The generic-array helper only for a type-parameter element, not for a wildcard (found by the corpus run, 3) |
| (this commit) | Report and evidence; `verify-static.ps1` sets `LLVM_BIN` before it starts an sbt server (6) |

## 16. How to reproduce

From PowerShell in the project root (the thin client works only there on this machine); on a shell started before LLVM
was installed, set `$env:LLVM_BIN = "C:/Program Files/LLVM/bin"` for Scala Native.

```powershell
sbt --client "ap0Phase5Negative/phase5NegativeCheck; ap0Phase5Keys/test; ap0Phase5Checks/phase5Checks; ap0Phase5Checks/phase5Native; ap0Phase5Checks/phase5Agent"
```

```powershell
scripts/verify-static.ps1 -Evidence target/evidence/static -FreshCache -Extra ap0Phase2Checks/phase2Checks=ap0-phase2-checks/ap0/phase2/phase2-checks,ap0Phase2Checks/phase2RegistryDump=ap0-phase2-checks/ap0/phase2-dump/phase2-registry-dump
```

Measurements, with nothing else building:

```powershell
sbt --client "ap0Phase5Checks/callOverhead; ap0Phase5Size100/sizeMeasure"
```

```powershell
sbt --client "ap0Phase5Jmh/Jmh/run -prof gc"
```

```powershell
sbt --client "ap0Phase5Jmh/Jmh/run -prof gc -jvmArgsAppend -XX:-UseJVMCICompiler"
```

```powershell
scripts/measure-phase1.ps1 -Tag phase5-after -Root <detached snapshot> -Parts clean,edit,static,native
```

The driver scripts that ran the checks and measurements of 13 and 8 one after the other are in the evidence
(`driver-checks.txt`, `driver-measure.txt`).

The scripted tests without touching the local Ivy repository: a file `p5-scratch-ivy.sbt` in the checkout with
`LocalProject("sbtScalaEeReflection") / scriptedLaunchOpts += "-Dsbt.ivy.home=<scratch>"`, and
`SBT_OPTS=-Dsbt.ivy.home=<scratch>` for `sbt --server -batch "sbtScalaEeReflection/scripted"` (`driver-checks.txt`
shows the first form of this, whose `.sbt` file named the project wrongly; the run of 13 used `LocalProject`). The
cross-version probe: `java -cp <api and runtime JARs of one commit>;<a module JAR of the other>;<Scala 3.9.0 libraries>
scripts/AbiProbe.java` (`abi-probe.txt`).

## 17. Follow-up after the merge: decisions 2, 3 and 4 (2026-12-03)

Phase 5 was merged into `master` as `a6944ac` (master `f40e476`). The owner accepted the nine proposals of section 11 as
recommended; items 1 and 5 to 9 need no code and are recorded by the architecture session. Items 2, 3 and 4 were
built on `claude/phase5-followup`, cut from `f40e476`, one commit each (`f265bfa`, `90ae3f1`, `d63c6e9`; `9b71da4`
removes an empty file that `f265bfa` added by mistake).

**The CI run of `f40e476`** (run 47007701403, the first with phase 5's steps): every job passed **[V]**
(`followup-ci-run-47007701403.txt`): both phase-5 steps of `checks` on Linux and on Windows (negative check and key
test; the 14 checks on the JVM and in native images A, B and C, and the agent trace), the phase-5 step of `scala-next`
(Scala 3.10.1, Linux), the corpus run, the link check, the scripted tests and the sample on both systems, the
scenarios on both systems, and the comparison of generated files between Linux and Windows. Nothing of phase 5 needed
fixing; the "on Linux and Windows" requirement of section 1 is met for phase 5 as merged.

### 17.1 Decision 2: `Method.getReturnType` cannot tell the two methods apart; not built

Decision 2 (b) was taken on an assumption of section 11, item 2: that the JDK passes two `Method` objects for one key
with two return types, which only `getReturnType` could tell apart (marked **[A]** there). **It is false for the shapes
the generator registers** **[V]** (`followup-item2-jdk-method.txt`; `KeyTableSuite`, last test, on every run):

* Built as decided: the codec kept every descriptor of a key (a new record `x br`, skipped by older readers), the
  runtime held one entry per return type where their conversions differ and picked it on a miss by
  `Method.getReturnType`, the scan allowed `getReturnType` at the boundary, and a fixture
  `LabelHolder extends Holder[Label]` (`Label` a value class over `String`) got a check on the JVM and in native images.
* The JVM check failed: through `Holder[Label].get()` the handler returned the underlying `String`, and the caller's
  cast to `Label` threw `ClassCastException`. The key table was as designed; both calls arrived with the same `Method`,
  `LabelHolder.get()` returning `String`.
* Why: the proxy class of `[LabelHolder]` has both `get()String` and `get()Object`, and the JDK hands both the `Method`
  of the *foremost interface* that contains the method (`java.lang.reflect.Proxy`, "Methods Duplicated in Multiple Proxy
  Interfaces" **[D]**); it obtains it with `Class.getMethod(name, parameterTypes)`, which returns the most specific return
  type. Only with the generic interface foremost, the shape `[Holder, LabelHolder]`, does each proxy method pass its own
  `Method` (`Holder.get()Object`, `LabelHolder.get()String`); `[LabelHolder, Holder]` again passes the same one twice
  **[V]**. The generator's shapes are the minimal set (base traits left out) in canonical order by name (11.4), so
  neither holds in general.

The attempt was reverted (kept as `followup-item2-attempt.diff.txt`). Such traits stay not proxyable (R131), as phase 5
built them, with the reason corrected: "the JDK passes the same java.lang.reflect.Method to both proxy methods, so no
handler can tell which was called". ADR-007 is unchanged: no `getReturnType`. **A decision is needed again** from the
owner:

* (a) keep them not proxyable (built). The case is a value class over a reference type returned by an override of a
  generic member: rare in a domain model **[A]**.
* (c) make it work: register such a class's shape with the generic declaring trait added and placed first, and pick the
  entry by `getReturnType`. That changes 11.4 twice (a base trait inside a shape, and an order other than by name for
  such shapes, which every registration and lookup must reproduce) and rests on the JDK's "foremost interface" rule and
  on `Class.getMethod`'s choice of return type. About a day, reusing the attempt's runtime and codec parts **[A]**.

Recommendation: (a). Section 10, item 4, should then read "the JDK passes the same `Method` to both proxy methods, so no
handler can tell them apart" instead of "only `Method.getReturnType` could tell the two JVM methods apart", and
section 11, item 2, no longer stands.

### 17.2 Decision 3: `@proxiedResult` and `@proxiedParameter`

Two meta-annotations beside `@proxied` in `com.anjunar.scalaee.reflection.annotation`, followed through annotation
classes as `@proxied` is (RR-2) **[V]**:

* **`@proxiedResult`** (CDI RR-3): a method, `val` or parameterless `def` that carries such an annotation registers the
  shape of its result type: the type itself if it is a proxyable trait or Java interface, the minimal set of proxyable
  traits for a class, the parts of an intersection. **On a member it takes precedence over `@proxied`**: an annotation
  class that carries both (a CDI scope) requests the class's shape where it is used on a class and the result type's
  where it is used on a member, not the declaring object's.
* **`@proxiedParameter`** (CDI RR-22): a parameter of a constructor or method that carries such an annotation registers
  the shape of its type.
* Diagnostics, warnings with positions: **R136** (a result type) and **R137** (a parameter type) without a proxyable
  trait: not a class or trait type, a type parameter or abstract type, a class without proxyable trait, a trait that is
  not proxyable with the reason of 11.4.

Tests: check 15 on the JVM and in native images A and B (`[Ledger]` from `@Produced def ledger`, `[Notifier]` from
`Decorated(@Delegate delegate: Notifier)`, `AppService`'s shape from `@Session def service()`, where `@Session` carries
`@proxied` and, through `@Produced`, `@proxiedResult`; no shape and no diagnostic for the object `Producers`); the
negative check (four R136: a class without trait, `Int`, a sealed trait, a type parameter; three R137: a class without
trait, a sealed trait, a trait with an undescribed value class); the agent trace expects the two new shapes.

### 17.3 Decision 4: `@proxied(optional = true)`

`proxied` gains `optional: Boolean = false`. A class without a proxyable trait whose requests are **all optional**
(every route from the annotation to `@proxied`, through meta-annotations, says `optional = true`) gets R130 as an
**info**, no shape, and the requesting framework decides (CDI RR-21). Any other request keeps the **warning**: an
interceptor binding, and an annotation with one optional and one required route. A class with a proxyable trait
registers its shape as for any request **[V]**: check 16 on the JVM and in native images A and B (`@OptionalScoped
InventoryImpl` gets `[Inventory]`); the negative check (two R130 infos, one of them through a stereotype; two R130
warnings, one with an interceptor binding, one with a mixed stereotype). Not built, a proposal: the same argument on
`@proxiedResult` and `@proxiedParameter`, for a producer of normal scope whose result type has no trait (R136 as an
info); CDI's RR-21 asks it of classes only.

### 17.4 SPI, format, ABI, budgets

The follow-up changes no SPI type, no record of the format and no runtime code (the attempt of 17.1 did, and was
reverted) **[V]** (`git diff f40e476 -- scala-ee-reflection-api/src/main/scala/com/anjunar/scalaee/reflection/spi
scala-ee-reflection-runtime` is empty). The api gains two annotation classes and a parameter of `proxied`, all read at
build time only. The budgets of 14.4 are therefore unchanged by construction for everything at run time **[A]**, and
were not measured again; the generator's additional pass over each class's own members and parameters reads only
their annotations. Its own time on the synthetic module in the golden test's runs, on a quiet machine **[V]**: 4.22 to
4.23 s on `ade1838` (phase 5), 4.35 to 4.38 s on `d63c6e9`, where the new pass computed every method's signature, and
4.23 to 4.25 s on `70ca4f4`, which computes it only where a parameter requests (`followup-verify-static.txt`,
`followup-checks.txt`).

### 17.5 Verification

From a detached snapshot, each sbt server or process with a private, empty action cache **[V]**:

| Commit | What | Result | Evidence |
|---|---|---|---|
| `d63c6e9` | `verify-static.ps1 -FreshCache` with phase 2's checks and registry dump (Scala 3.9.0): every step of 13, the phase-5 checks now 16 on the JVM and in native images A, B, C, the link check | Every step ok | `followup-verify-static.txt` |
| `d63c6e9` | The same set with Scala 3.10.1 | Every step ok | `followup-verify-static-3.10.1.txt` |
| `d63c6e9` | Phase 2's negative check; the realistic module's sizes and registry dump (94,171 lines, JVM and native identical); the corpus run; the nine scripted tests with a scratch Ivy home; the 27 steps of `verify-incremental.ps1 -FreshCache -Batch`, the five annotation and the four private-access scenarios (`-Batch`) | All pass | `followup-checks.txt` |
| `70ca4f4` | Golden test, negative check, key test, the 16 checks on the JVM and natively, check 9, agent trace, forbidden-API scan, corpus run, in one `sbt --server -batch` | All pass | `followup-checks.txt`, `followup-phase5-*.txt` |

`70ca4f4` changes, against `d63c6e9`, only when the generator computes a method's signature, with byte-identical
output (golden test). The 16 checks now: 01 to 14 as in 5, **15** shapes from result and parameter types, **16**
optional requests. The negative check now holds 29 expected diagnostics, each found (`followup-phase5-negative.txt`).

**The local Ivy repository.** The scripted tests published only into the scratch Ivy home, as in 13. Between 03:09 and
03:11 on 2026-12-03 the `0.1.0-SNAPSHOT` artifacts of `com.anjunar` under `~/.ivy2/local` were replaced, and Scala.js
and Scala Native ones added, by a process outside this work: their api JAR is `master`'s (739,143 bytes, no
`proxiedResult`), while every build of this branch since `90ae3f1` has that class, and no script this work ran
publishes locally (only `verify-sample.ps1` and `verify-bsp.ps1` do; neither was run) **[V]** for the contents,
**[A]** that another session published `master` for the CDI repository.

### 17.6 Commits

| Commit | Content |
|---|---|
| `f265bfa` | Decision 2: the JDK passes one `Method`; the rule kept with a corrected reason; `KeyTableSuite` pins the JDK's behaviour; evidence of the reverted attempt |
| `9b71da4` | Removes an empty `Extractor.scala.new` that `f265bfa` added by mistake |
| `90ae3f1` | Decision 3: `@proxiedResult`, `@proxiedParameter`, R136, R137, check 15, negative cases |
| `d63c6e9` | Decision 4: `@proxied(optional = true)`, R130 as an info for optional requests, check 16, negative cases |
| `70ca4f4` | The scan of decision 3 computes a method's signature only where a parameter requests (generator time, 17.4) |
| (this commit) | This section and its evidence |
