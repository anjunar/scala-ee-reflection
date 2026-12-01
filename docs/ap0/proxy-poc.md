# AP0-P: JDK proxy proof of concept (ADR-023)

| | |
|---|---|
| Date | 2026-12-01 |
| Scope | Architecture section 17.9 (AP0-P): checks 1 to 11, A-13 to A-15, Q-16 |
| Environment | Windows 11 Pro, Intel Core i7-14700KF (28 threads), 32 GB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1) as `JAVA_HOME`; sbt 2.1.2 (pinned in `project/build.properties`; the runs used launcher 2.1.1, the machine's launcher is now 2.1.2, with which the thin client still fails from Git Bash); Scala 3.9.0 |
| Code | `spikes/ap0-proxy/` (own sbt build against the published `reflection-api` and `reflection-runtime` 0.1.0-SNAPSHOT); nothing in the root build or in `reflection-*` was changed |
| Not covered | Linux. Everything below ran on Windows only; 17.9's exit criterion "Windows and Linux" is not met. |
| Status | Checks 1 to 10 pass on the JVM and in the native images (identical result lines); check 10 with two proposed ADR-007 allowances; check 11 measured; Windows only |

**Short answer.** JDK interface proxies carry the contextual and intercepted cases of section 11 on HotSpot and in a native image with identical results. The generated `@switch` call sites register their shapes without any metadata (A-14), the generated JSON registers them on its own, the key derivation from TASTy matches the JVM for every tested member form (A-13), and `proceed` works from another thread (A-15). The PoC found three places where the proxy passes values in another representation than the descriptor model of 10.3 (value classes, by-name parameters, generic arrays), several precise rules the generator needs for the keys, two allowances that ADR-007 lacks, and an API gap for properties. None of them questions the decision; all are fixed or specified below. Recommendation: **confirm ADR-023 with the changes of section 9.**

## 1. Result

| # | Check (17.9) | JVM | Native image |
|---|---|---|---|
| 1 | Every proxied JVM method maps to the right dispatcher index; JVM test against `Class.getMethods()` (A-13) | PASS: 40 methods of 3 proxy classes, results equal to direct calls; JVM test 8/8 | PASS (identical lines) |
| 2 | `TargetSource.target()` once per invocation; switched target observed | PASS | PASS |
| 3 | Chain: order, skip, repeated `proceed`, `proceedWith`, `proceed` from another thread (A-15) | PASS | PASS |
| 4 | `Future` result: resource released on completion | PASS | PASS |
| 5 | Object methods, default policy of 11.2 | PASS | PASS |
| 6 | Exceptions: unchecked and `@throws` unchanged, undeclared checked wrapped | PASS | PASS |
| 7 | Target-less proxy, abstract and concrete trait methods through the `ProxyHandler` | PASS | PASS |
| 8 | Unregistered shape: `UnregisteredProxyShapeException` | PASS | PASS |
| 9 | Image A with call sites only (A-14), image B with JSON only | PASS (both mains) | PASS: A and B print the JVM's lines byte for byte; negative control C fails with `MissingReflectionRegistrationError` as intended |
| 10 | No `Method.invoke`, no `invokeDefault`: scan with the proxy-boundary allowances | PASS with two proposed allowances (section 9.4); agent trace PASS | PASS (images A and B have no reflection registration for any method) |
| 11 | Measurements | Recorded (section 5) | Recorded (section 5) |

Check 10 in detail: 0 violations; `Method.invoke` and `InvocationHandler.invokeDefault` are referenced nowhere. Against the literal allowance list of ADR-007 the scan reports two findings that the PoC needs and proposes to add: the `InvocationHandler` type in the SPI signature that 10.1 itself prescribes, and `Proxy.getInvocationHandler` for an exact `isProxy`.

## 2. What exists

```text
spikes/ap0-proxy/
├── build.sbt, project/build.properties (sbt 2.1.2), project/plugins.sbt (sbt-jmh 0.4.8)
├── project/ProxyPoc.scala            JVM runs, native images, check 9, agent trace, measurements (build code)
├── project/ForbiddenApiScan.scala    root scan adapted to the proxy boundary (check 10)
├── project/ClassFileReferences.java  root reader plus a constant-array check of Proxy.newProxyInstance call sites
├── project/SizeGen.scala             synthetic modules with 1, 10, 100 shapes (check 11)
├── proxy-api/        anjunar.reflection.intercept (11.6) and the SPI stand-ins (later: reflection-api)
├── proxy-runtime/    anjunar.reflection.runtime.proxy: handler, chain, ProxyFactory (later: reflection-runtime)
├── fixture/          com.acme.proxy: traits and implementations with the mapping cases of 17.9
├── fixture-metadata/ hand-written generated code: trait metadata with key tables, module with call sites,
│                     src/native-json/…/reachability-metadata.json, and the JVM key-table test (check 1)
├── app/              conformance mains (ConformanceMain, ConformanceDynamicMain), CallOverhead loop
├── native/           run-time assembly; tasks check9, jvmOnly, agentTrace, overhead, sizeMeasure, firstCall
├── bench/            JMH benchmark (check 11)
├── size/size{1,10,100}/  generated synthetic modules (check 11)
└── q16/              Q-16 experiment and native-q16.ps1
```

| Project | Content | Lines |
|---|---|---|
| `proxy-api` | `TargetSource`, `InvocationContext`, `Interceptor`, `ProxyHandler`, `ProxyShape`, `ObjectMethods`, `ProxyFactory`, `UnregisteredProxyShapeException`, `UnmappedProxyMethodException`; SPI stand-ins `ProxyClassMetadata`, `ProxyMetadataModule`, `ProxyShapeSpec`, `ByNameCall` | 177 |
| `proxy-runtime` | `ProxyRuntime`, `ProxyFactoryImpl`, `RegisteredShape`, `MemberTable`, `ProxyMember`, `ProxyInvocationHandler`, `Invocation` | 527 |
| `fixture` | `Base[T]`, `UserRepo`, `Auditable`, `Greeter`, `RemoteCatalog`, `Exotic` (with `Meters`, `Outer.Inner`, `Units.Celsius`); `UserRepoImpl` (final class), `FriendlyGreeter` (case class), `ExoticImpl`, `AuditedGreeter` | 189 |
| `fixture-metadata` | 11 metadata classes, the module class, service file, JSON; test `KeyTableSuite` with the macro `TastyKeys` | 1,426 main (hand-written generated code), 247 test |

The proxy runtime lives in package `anjunar.reflection.runtime.proxy` of a separate JAR and uses `private[runtime]` members of the published runtime (`Registry`, `ClassDescriptorImpl.state`, `Slot`, `Validation`). Scala allows that across JARs because access is checked by package; in the product the code moves into `reflection-runtime` itself.

### 2.1 How the spike's SPI extension maps onto 10.1

The published SPI has no proxy members. The spike adds them in `proxy-api`, package `anjunar.reflection.spi`:

| Spike | 10.1 | Mapping |
|---|---|---|
| `abstract class ProxyClassMetadata[T] extends ClassMetadata[T]` with `proxyKeys: Array[String]`, `proxyIndices: Array[Int]` | `ClassMetadata.proxyKeys`, `ClassMetadata.proxyIndices` | The two members move into `ClassMetadata`; generated metadata of a proxyable trait then extends `ClassMetadata` again. Only the `extends` clause of the generated text changes. The spike recognises proxyable traits by the subclass; 10.1 needs an explicit marker instead (P4). |
| `proxyIndices(i) >= 0`: method index for `invoke`; `< 0`: property `~i`, read through `get` (key without parameters) or written through `set` (setter key) | "the invoke index each key maps to" | Changed: `val` accessors and parameterless `def`s are properties in the descriptor model and dispatch through `get`/`set` (P2). |
| `abstract class ProxyMetadataModule extends MetadataModule` with `proxyShapes: Array[ProxyShapeSpec]` (default empty) and `newProxyInstance(shape, handler)` (default `noSuchShape`) | `MetadataModule.proxyShapes`, `MetadataModule.newProxyInstance` | Members move into `MetadataModule`; generated module classes extend `MetadataModule` again. |
| `final class ProxyShapeSpec(val interfaces: Array[String])`, `SymbolId`s sorted by binary name | `ProxyShapeSpec`, "interface symbols in canonical order" | As specified; the order is by binary name (P7). |
| `abstract class ByNameCall[A, R]` | none | New SPI helper for by-name parameters in dispatchers (P3). |
| `ProxyRuntime.factory(registry)` | `registry.proxies` (11.6) | The published `ClassRegistry` has no `proxies`; the spike exposes the factory from the runtime package. |

## 3. How to run

From `spikes/ap0-proxy/` in Git Bash (`--server` because the sbt 2 thin client does not start from Git Bash on this machine). From PowerShell use `sbt.bat` and pass several commands as one argument, `"a; b"`: with several arguments PowerShell started the Unix script `sbt` instead and failed.

```text
sbt --server -batch fixtureMetadata/test      # check 1, JVM key-table test (A-13)
sbt --server -batch native/jvmOnly            # both conformance mains on the JVM, compared
sbt --server -batch native/check9             # JVM runs, native images A, B, C, comparison -> check9.txt
sbt --server -batch proxyScan                 # check 10 -> proxy-scan.txt
sbt --server -batch native/agentTrace         # 13.5 JVM row -> agent/agent-check.txt
sbt --server -batch native/sizeMeasure native/firstCall native/overhead "bench/Jmh/run -prof gc"   # check 11
pwsh q16/native-q16.ps1                       # Q-16 (after sbt q16/package)
```

Outputs go to `target/out/jvm/scala-3.9.0/ap0p-native/ap0p/` and `target/out/jvm/scala-3.9.0/ap0-proxy/ap0p/`. Native images are built with `native-image -cp … -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -o … <main>` through an argument file; no `-H:` configuration directory, no `--no-fallback`.

## 4. Results per check

### 4.1 Conformance output

Standard output of the JVM run with the call sites. The JVM run of the JSON main, native image A and native image B printed the same lines byte for byte (`check9.txt`: `result lines identical (jvm-callsites, jvm-dynamic, image-a-callsites, image-b-json): true`):

```text
AP0-P conformance suite (JDK proxies, ADR-023)
[PASS] 01 method mapping: 40 JVM methods of 3 proxy classes mapped, each result equal to the direct call; one miss per method (Auditable,UserRepo 16, Exotic 21, Greeter 3), then identity hits only; mapping digest eaa0f0ee
[PASS] 02 contextual target: target() called once per invocation (4 calls for 4 invocations, also with an interceptor that proceeds twice); switched target observed; null target -> ArgumentTypeException
[PASS] 03 interceptor chain: order A>B><B<A; interceptor function evaluated once per member and proxy; skip, repeated proceed, proceedWith (validated: ArgumentTypeException, ArgumentCountException), shared attributes; proceed on another thread ran the method there (A-15); self-invocation not intercepted
[PASS] 04 asynchronous result: resource held while the Future was pending, released by its completion; synchronous result released at once
[PASS] 05 object methods: identity equals and hashCode, toString 'Proxy[com.acme.proxy.Greeter]@<identity hash>' without resolving the target or running interceptors; ObjectMethods.Target delegates all three; getClass not proxied
[PASS] 06 exceptions: unchecked and @throws-declared checked exceptions arrive unchanged; an undeclared IOException arrives as UndeclaredThrowableException with the IOException as cause; identical with and without interceptor
[PASS] 07 target-less proxy: handler answered lookup:Method(A) describe:Method(A) fetch:Method(A) region:Property(); concrete trait method not executed (Q-16); object methods by identity
[PASS] 08 unregistered shape: [Auditable, Greeter] and [Auditable] rejected with UnregisteredProxyShapeException before the JDK is asked; shapeOf returns None; [UserRepo, Auditable] is canonicalised to the registered [Auditable, UserRepo]
[PASS] 09 native registration: 4 registered shapes instantiated: [Auditable, UserRepo] [Exotic] [Greeter] [RemoteCatalog]; which registration made them available is decided by the harness (JVM, call-site image, JSON image, negative control)
[PASS] 10 no Method.invoke, no invokeDefault: checks 01-08 reached every application method through generated dispatchers; static proof: proxyScan (ADR-007 with proxy-boundary allowances); JVM proof: agent trace; native proof: these lines from images built with --exact-reachability-metadata and no reflection registration
RESULT: 10 passed, 0 failed
```

Lines 09 and 10 state what the program can know; the harness decides them (as in the runtime half, P18 there). Standard error carries the creation path (`# creation path: generated module call sites (constant interface arrays)` or `… non-constant interface arrays (JSON registration)`), the full method mapping and timings; it is not compared.

### 4.2 Check 1 and A-13: the key tables

The fixture covers: overloads (`find(Int)`, `find(String)`, `find(Long, Boolean)`); inherited methods (`describe`, `kind` from `Base`); `Base[T]` with `UserRepo extends Base[String]` overriding `save` and `saveAll(Array[T])`; concrete trait methods (`Base.describe`, `Greeter.shout`, `Exotic.concrete` overridden in the class, `RemoteCatalog.describe` for the target-less case); abstract and concrete `val`, an abstract `var`, a parameterless `def`; `find(Int)` declared by both `Auditable` and `UserRepo`; parameters of value-class (`Meters`), union (`Int | String`, `String | StringBuilder`), intersection (`Auditable & Greeter`), array (`Array[Int]`, `Array[String]`, `Array[Array[Long]]`), generic-array (`first[A](Array[A])`, `firstRef[A <: AnyRef]`, `Base.saveAll(Array[T])`), by-name, repeated, opaque (`Units.Celsius`), nested-class (`Outer.Inner`), bounded type parameter, `Char`/`Byte`/`Short`/`Float` type; a symbolic name (`++`), an encoded name (`` `odd name` ``), two parameter lists, a `Unit` result; `@throws[IOException]` and an undeclared `IOException`; a `Future` result. Implementations: a final class (`UserRepoImpl`), a case class (`FriendlyGreeter`).

The JVM test `fixtureMetadata/test` (munit, 8 tests, all pass) compares three views:

1. **Generator view.** The macro `TastyKeys.declared[T]` derives the keys exactly as the generator would, through `Quotes`: `Symbol.signature.paramSigs`, `Symbol.allOverriddenSymbols`, `NameTransformer.encode`. The hand-written tables equal these keys for all six traits.
2. **JVM view.** Every non-static method of `Class.getMethods()` of every trait (except the setter of a concrete trait `val`, see below) has a key in the merged table of the trait and its base traits, and the key reaches a member with the same JVM name. No table key is missing from `getMethods()`.
3. **Proxy-class view.** For every registered shape, every method of the JDK proxy class (`getDeclaredMethods`) resolves through the shape's table. The one method that does not is `com$acme$proxy$UserRepo$_setter_$origin_$eq(Ljava/lang/String;)`, the initialiser of the concrete `val origin`; calling it reflectively on the proxy throws `UnmappedProxyMethodException` ("Proxy shape Proxy[com.acme.proxy.Auditable, com.acme.proxy.UserRepo] has no member for the JVM method …"), as 11.3 specifies. Proxy classes have 23, 24, 7 and 7 methods.

The key tables of the fixture (key → member reference; `m` = method index for `invoke`, `p` = property for `get`/`set`):

```text
Base           describe() m2 | kind() m3 | save(Ljava/lang/Object;) m0 | saveAll(Ljava/lang/Object;) m1
UserRepo       async() m8 | declared() m6 | fail() m7 | find(I) m2 | find(JZ) m4 | find(Ljava/lang/String;) m3 |
               label() p0 | note() p3 | note_$eq(Ljava/lang/String;) p3 | origin() p2 | risky() m5 |
               save(Ljava/lang/Object;) m0 | save(Ljava/lang/String;) m0 |
               saveAll(Ljava/lang/Object;) m1 | saveAll([Ljava/lang/String;) m1 | version() p1
Auditable      audit() m1 | find(I) m0
Greeter        greet(Ljava/lang/String;) m0 | greetLater(Ljava/lang/String;) m1 | greeting() p0 | shout(Ljava/lang/String;) m2
RemoteCatalog  describe(Ljava/lang/String;) m1 | fetch(Ljava/lang/String;) m2 | lookup(Ljava/lang/String;) m0 | region() p0
Exotic         $plus$plus(I) m15 | both(Lcom/acme/proxy/Auditable;) m5 | bounded(Ljava/lang/CharSequence;) m13 |
               concrete() m19 | curried(ILjava/lang/String;) m17 | either(Ljava/lang/Object;) m3 |
               first(Ljava/lang/Object;) m9 | firstRef([Ljava/lang/Object;) m10 | ints([I) m6 |
               lazily(Lscala/Function0;) m1 | length(D) m0 | matrix([[J) m8 |
               nested(Lcom/acme/proxy/Outer$Inner;) m11 | nothing() m18 | odd$u0020name() m16 | prims(CBSF) m14 |
               strings([Ljava/lang/String;) m7 | sum(Lscala/collection/immutable/Seq;) m2 | temp(D) m12 |
               text(Ljava/lang/CharSequence;) m4 | unit() p0
```

Merged per shape at run time (stderr of the conformance main, `# mapped …`), for example in shape `[Auditable, UserRepo]`: `find(I) -> Auditable.find(Int)`, `describe() -> Base.describe()`, `save(Ljava/lang/Object;) -> UserRepo.save(String)` (the override wins over `Base.save`). JVM and native images print the same mapping digest.

Rules the derivation needs beyond 11.3 (all enforced by the test):

| Rule | Example | What goes wrong without it |
|---|---|---|
| `paramSigs` contains an `Int` per type-parameter section; skip it | `first[A](xs: Array[A])`: `(1, java.lang.Object)` | key `first(1Ljava/lang/Object;)` |
| JVM names are encoded | `++` → `$plus$plus`, `` `odd name` `` → `odd$u0020name`, `note_=` → `note_$eq` | no match |
| Arrays: `X[]` in the signature name | `scala.Long[][]` → `[[J` | — |
| Signature class names use `$.` after module classes and must be resolved to symbols: longest package prefix, then type members, a `$`-suffixed segment as the class of the module of that name | `com.acme.proxy.Outer$.Inner` → `Lcom/acme/proxy/Outer$Inner;` | naive splitting gives `Lcom/acme/proxy/Outer$/Inner;`; so does `Symbol.classSymbol("com.acme.proxy.Outer$.Inner")`, which returns a class owned by a phantom package `com.acme.proxy.Outer$` (both kept as negative tests). `typeMember("Outer$")` finds nothing; the module class is reached through `fieldMember("Outer").moduleClass`. |
| The setter of an abstract `var` is a key of its own | `note_$eq(Ljava/lang/String;)` → property `note`, written through `set` | — |

What the compiler erases to, as observed: value class `Meters` → `D`; opaque `Celsius` (over `Double`) → `D`; `Int | String` → `Object`; `String | StringBuilder` → `CharSequence`; `Auditable & Greeter` → `Auditable`; by-name → `scala/Function0`; `Int*` → `scala/collection/immutable/Seq`; `Array[A]` with unbounded `A` → `Object`, with `A <: AnyRef` → `[Ljava/lang/Object;`; `A <: CharSequence` → `CharSequence`; two parameter lists flattened.

**Representation, not only keys.** The keys are right, but three forms reach the handler in another representation than the descriptor model of 10.3 expects:

| Form | What the JDK proxy passes | What 10.3 / the dispatcher expects | Consequence and fix in the PoC |
|---|---|---|---|
| Value-class parameter and result (`length(m: Meters): Meters`, `val unit: Meters`) | `java.lang.Double`; expects a `Double` back | the boxed value-class instance (`Meters`) | Passing the proxy's array to `invoke` throws `ClassCastException: java.lang.Double cannot be cast to com.acme.proxy.Meters` (negative test). The handler converts at the boundary through the value class's own generated metadata (`construct(0, …)`, `get(0, …)`), so interceptors see `Meters` like every descriptor caller. Only members with value-class parameters copy the argument array. |
| By-name parameter (`lazily(x: => Int)`) | the `Function0` thunk | 10.3: "the already evaluated value" | Evaluating it in the handler would change semantics (the target evaluates it zero or more times). The PoC passes the thunk through; the target evaluated it twice (`evaluations == 2`). Scala source cannot hand a `Function0` to a by-name parameter without a new closure, which is `invokedynamic` in generated code; `() ?=> Int` is not writable and naming `scala.ContextFunction0` crashed the Scala 3.9.0 compiler. Solution: the SPI helper `ByNameCall`, subclassed anonymously in the dispatcher (an ordinary class, no `invokedynamic`); the one closure is in framework code. |
| Generic array (`first[A](xs: Array[A])`, `Base.saveAll(Array[T])`) | e.g. `int[]` as `Object` | the dispatcher casts to `Array[Any]` | `asInstanceOf[Array[Any]]` compiles to `checkcast [Ljava/lang/Object;` and rejects `int[]` (negative test). Fixed in the generated text: `asInstanceOf[Array[?]]` for a method type parameter, a generic private helper (`saveAll$1[T](target: Base[T], a0: Any)`) for a class type parameter. |

The descriptor `ParameterSpec.runtimeClass` equals the JVM parameter type for every fixture member except the value class (test "parameter classes"): `Exotic.length: generated com.acme.proxy.Meters, JVM double`.

### 4.3 Check 2: contextual target

`target()` ran once per proxied call (4 calls for 4 invocations), also when an interceptor called `proceed` twice; the target switched between calls was used; `shout`, a concrete trait method that calls `greet`, resolved the target once and its inner `greet` ran on the target; identity object methods did not resolve the target; a `null` target raised `ArgumentTypeException`.

### 4.4 Check 3: chain, A-15

Order `A>B><B<A`; the interceptor function was evaluated once per member and proxy (3 calls of `greet`: 1 evaluation; `shout`: 1 more); a skipping interceptor returned `cached` without calling the target; repeated `proceed` called the target twice; `proceedWith(Seq(42))` raised `ArgumentTypeException`, `proceedWith(Seq("a", "b"))` `ArgumentCountException`, a valid replacement reached the target and the rest of the chain ran once; attributes were shared along the chain. An interceptor ran `proceed` on a new thread `ap0p-proceed-worker` and joined it: the application method ran on that thread (`FriendlyGreeter.lastThread`), on the JVM and in both native images. Self-invocation inside `shout` was not intercepted.

### 4.5 Check 4: `Future`

An interceptor acquired a resource before `proceed` and released it in `Future.andThen` (`ExecutionContext.parasitic`). After `greetLater` returned, the resource was still held and the future pending; completing the target's promise released it and delivered `Hello, Ann`. A synchronous call released at once.

### 4.6 Check 5: object methods

Default policy: `equals` is identity (not equal to another proxy over the same target, nor to the target), `hashCode` is `System.identityHashCode`, `toString` is `Proxy[com.acme.proxy.Greeter]@<hex identity hash>`; neither the target source nor the interceptors run. `ObjectMethods.Target` (addition to 11.6) delegates all three to the target (case-class `toString`, `hashCode`, `equals`). `getClass` is final and not proxied; two proxies of a shape share one class. `isProxy` is true for the proxies and false for the target.

### 4.7 Check 6: exceptions

With and without an interceptor: `IllegalStateException` arrived unchanged; the `IOException` of `@throws[IOException] def declared()` arrived unchanged; the `IOException` of the undeclared `risky()` arrived as `UndeclaredThrowableException` with the `IOException` as cause, identically in the native images.

### 4.8 Check 7: target-less proxy

The `ProxyHandler` answered `lookup:Method(A) describe:Method(A) fetch:Method(A) region:Property()`. The concrete `describe` returned the handler's `remote A`, not the trait body's `local:A=42` (Q-16, section 7). Object methods used identity without calling the handler.

### 4.9 Check 8: closed world

`shapeOf(AuditedGreeter)` is `None` (its shape `[Auditable, Greeter]` is not registered); `newProxy` with `[Auditable, Greeter]` and `newTargetless` with `[Auditable]` threw `UnregisteredProxyShapeException` before the JDK was called:

```text
No proxy shape [com.acme.proxy.Auditable, com.acme.proxy.Greeter] is registered (registered: [com.acme.proxy.Auditable, com.acme.proxy.UserRepo], [com.acme.proxy.Exotic], [com.acme.proxy.Greeter], [com.acme.proxy.RemoteCatalog]). A class requests its shape through an annotation meta-annotated with @proxied; combinations known only at assembly are declared with reflectionProxyShapes (11.4).
```

A request listing `[UserRepo, Auditable]` was canonicalised and produced the same proxy class as `[Auditable, UserRepo]`.

### 4.10 Check 9 and A-14: native registration

`check9.txt` of the final run (build times are inflated: the parallel session was measuring at the same time):

```text
classpath entries: 10; META-INF/native-image entries on the classpath of image A: none
image B adds: native-json:META-INF/native-image/com.anjunar/ap0p-fixture/reachability-metadata.json
jvm-callsites      exit 0, wall 427 ms, 10 PASS, 0 FAIL
jvm-dynamic        exit 0, wall 729 ms, 10 PASS, 0 FAIL
image-a-callsites  exit 0, wall 33 ms, 10 PASS, 0 FAIL
image-b-json       exit 0, wall 35 ms, 10 PASS, 0 FAIL
image-c-negative   exit 1, wall 45 ms, 1 PASS, 9 FAIL
image-a-callsites  build 36,2 s, executable 15769600 bytes
image-b-json       build 22,2 s, executable 15831040 bytes
image-c-negative   build 31,8 s, executable 15634432 bytes
result lines identical (jvm-callsites, jvm-dynamic, image-a-callsites, image-b-json): true
negative control image-c-negative failed with MissingReflectionRegistrationError: true
  [FAIL] 01 method mapping: org.graalvm.nativeimage.MissingReflectionRegistrationError: Cannot reflectively access the proxy class inheriting ['com.acme.proxy.Auditable','com.acme.proxy.UserRepo']. …
  … (02 to 09 alike; 10 is a static line)
```

Image A in numbers: 4,390 types, 4,709 fields and 20,780 methods reachable; 95 types, 61 fields and 396 methods registered for reflection by Native Image itself (JDK internals, launcher, `ServiceLoader` providers, proxy classes); no metadata file involved. As in the runtime half, the builder reports "2 warnings" without printing them.

* **Image A** (`ConformanceMain`): proxies are created only through `Module.newProxyInstance`, a `tableswitch` over 4 cases, each `Proxy.newProxyInstance(classOf[X].getClassLoader, Array[Class[?]](…), handler)`. No `META-INF/native-image` entry anywhere on the classpath. All four shapes worked: **A-14 holds.** The array literal compiles to `anewarray`, `ldc` per class, `aastore`, then a `checkcast [Ljava/lang/Class;` that Scala inserts before the call; the builder recognises the shape through that cast as well.
* **Image B** (`ConformanceDynamicMain`): a test-only `ProxyCreation` builds the interface array in a loop from the descriptors' run-time classes, and the module call sites are unreachable from this main. The only registration is `fixture-metadata/src/native-json/META-INF/native-image/com.anjunar/ap0p-fixture/reachability-metadata.json` in the form of 13.2. All four shapes worked.
* **Image C** (B without the JSON) is the control that B does not profit from the call sites: every proxy creation failed with `MissingReflectionRegistrationError: Cannot reflectively access the proxy class inheriting ['com.acme.proxy.Auditable','com.acme.proxy.UserRepo']`.

### 4.11 Check 10: no `Method.invoke`, no `invokeDefault`

`sbt proxyScan` reads every class of the published `reflection-api` and `reflection-runtime`, of `proxy-api`, `proxy-runtime` and `fixture-metadata` with the JDK Class-File API:

```text
Forbidden-API scan, AP0-P (ADR-007 with the proxy-boundary allowances, architecture 13.5)
reflection-api (published)    120 class files,   2999 references, 125 invokedynamic (lambda classes: 6, indy concat classes: 14), boundary classes: 0
reflection-runtime (published)   24 class files,   1120 references,  78 invokedynamic (lambda classes: 10, indy concat classes: 8), boundary classes: 0
proxy-api                      17 class files,    179 references,   3 invokedynamic (lambda classes: 0, indy concat classes: 2), boundary classes: 0
proxy-runtime                  19 class files,    817 references,  50 invokedynamic (lambda classes: 3, indy concat classes: 8), boundary classes: 19
fixture-metadata (generated)   13 class files,    554 references,   0 invokedynamic (lambda classes: 0, indy concat classes: 0), boundary classes: 1; generated code: indy must be 0
proxy creation: fixture-metadata (generated): anjunar/reflection/generated/ap0p_fixture/Module.newProxyInstance: constant [Auditable, UserRepo]
proxy creation: fixture-metadata (generated): anjunar/reflection/generated/ap0p_fixture/Module.newProxyInstance: constant [Exotic]
proxy creation: fixture-metadata (generated): anjunar/reflection/generated/ap0p_fixture/Module.newProxyInstance: constant [Greeter]
proxy creation: fixture-metadata (generated): anjunar/reflection/generated/ap0p_fixture/Module.newProxyInstance: constant [RemoteCatalog]
exempt (compile time only): 14 findings in anjunar/reflection/internal/quoted/
PROPOSED: proxy-api: anjunar/reflection/spi/ProxyMetadataModule -> java/lang/reflect/InvocationHandler: type in the SPI signature of newProxyInstance (10.1)
PROPOSED: proxy-runtime: anjunar/reflection/runtime/proxy/ProxyFactoryImpl -> java/lang/reflect/Proxy.getInvocationHandler: ProxyFactory.isProxy must recognise the framework's own handler
Method.invoke or InvocationHandler.invokeDefault referenced: false
result with the literal ADR-007 allowances: FAIL (2 findings)
result with the proposed amendments: PASS (0 violations, 2 proposed allowances)
```

The report also lists every allowed boundary reference (omitted here): in `proxy-runtime` only `Proxy`, `Proxy.isProxyClass`, `InvocationHandler`, `Method`, `Method.getName`, `Method.getParameterTypes`, `Method.getDeclaringClass`; in the generated module only `Proxy`, `Proxy.newProxyInstance`, `InvocationHandler`. The generated code, including the by-name dispatcher and the module's call sites, has no `invokedynamic`.

Rules: `java.lang.reflect` is forbidden except in the runtime's proxy package and in generated module classes, where exactly the ADR-007 allowances are accepted; `Method.invoke` and `InvocationHandler.invokeDefault` are forbidden everywhere; every `Proxy.newProxyInstance` must get an array literal of class constants, and the runtime package must contain none (13.1 rule 7). The other rules of the root scan are unchanged. During the PoC the scan found a real violation in the spike's runtime: `Array[Any](x)` compiles to `Array.apply` with `ClassTag.Any` (13.1 rule 3); replaced by `new Array[Any](1)`.

**Agent trace** (13.5, JVM row; caller filter `anjunar.reflection.**`, `com.acme.**`): recorded exactly the four proxy shapes (identical to the generated JSON) and the two `ServiceLoader` resources, no method, field, JNI or serialization entry (`agent/agent-check.txt`: `result: PASS`). The rejected shapes of check 8 left no trace.

**Native**: images A and B contain no reflection registration for any application method; a `Method.invoke` on an application method would have thrown `MissingReflectionRegistrationError`.

## 5. Measurements (check 11)

All numbers from one machine, Windows, a parallel session building in the same period; single runs unless stated.

### 5.1 Overhead per proxied call

Method `Exotic.++(x: Int): Int` (one boxed argument, boxed result), implementation `x + 1`.

JMH 1.37 through sbt-jmh 0.4.8 (`bench/Jmh/run -prof gc`; the plugin works with sbt 2.1.2): 2 forks, 5 warm-up and 5 measurement iterations of 1 s, average time, ± is JMH's 99.9 % error. Native image: the loop harness `CallOverhead` (20 million calls per round, 7 rounds, 2 of them warm-up, median of the other 5; each variant has its own loop method so every call site stays monomorphic). Oracle GraalVM runs HotSpot with the Graal compiler as JIT by default (`UseJVMCICompiler = true`); the C2 column (`-jvmArgsAppend -XX:-UseJVMCICompiler`) is what an OpenJDK deployment would see.

| Variant | HotSpot, Graal JIT (default): ns/op, B/op | HotSpot, C2: ns/op, B/op | Native image: ns/call |
|---|---|---|---|
| direct call | 0.79 ± 0.04, 0 | 0.44 ± 0.10, 0 | 0.34 |
| JDK proxy, handler calls the target directly | 1.38 ± 0.08, 0 | 0.87 ± 0.08, 0 | 1.45 |
| Anjunar proxy, 0 interceptors | 7.16 ± 0.62, 0 | 10.99 ± 2.78, 56 | 10.02 |
| Anjunar proxy, 2 pass-through interceptors | 7.72 ± 0.44, 0 | 12.99 ± 1.93, 72 | 14.29 |

The loop harness on the JVM (Graal JIT) gave 7.18 and 7.72 ns for the two Anjunar variants, matching JMH (its direct loop, 0.05 ns, was optimised away and is not meaningful).

Reading:

* The handler costs about 6 ns per call over the JDK's own proxy cost with the Graal JIT, about 10 ns with C2 and about 8.6 ns in the native image. Two interceptors add 0.5 ns (Graal JIT), 2 ns (C2) and 4.3 ns (native image, where the two `InvocationContext` values and the attributes holder are allocated). E-18's rough 15 ns difference (35 ns against 20 ns direct, string workload) is of the same order.
* Allocation (phase-5 criterion of section 19): with C2, 56 B/op is exactly the JDK's own allocation, the `Object[1]` argument array (24 B) and two `Integer` boxes (2 × 16 B). **The handler allocates nothing more with 0 interceptors.** With 2 interceptors 72 B/op remain after escape analysis. The Graal JIT scalar-replaces everything, including the JDK proxy's array and boxes.
* The C2 error bars are wide; the parallel session may have been building during this run (not verified).
* Where the handler's time goes was not profiled. From the code: every call computes `Method.hashCode()` (hash of the declaring class name XOR hash of the method name) for the `ConcurrentHashMap` lookup before the identity compare; the target check reads the trait class through `ClassDescriptorImpl.state` (a volatile field); the chain is an `AtomicReferenceArray` read; dispatch is a virtual call on `ClassMetadata` and a `tableswitch`. Candidates for phase 6 (10.8): an identity-hash method cache, the trait class cached in `ProxyMember`, a fast path for fixed targets. Not measured.

### 5.2 Native executable size

Synthetic modules `size1`, `size10`, `size100` (generated by `project/SizeGen.scala` in the form of the fixture metadata): per shape one trait with four methods and one parameterless `def` (keys `m0(I)`, `m1(Ljava/lang/String;)`, `m2(JZ)`, `m3()`, `v()`), its implementation, its trait metadata with key table and dispatcher, an index entry, a shape spec and one case of the module's `@switch` of constant-array call sites. Two images per module, both with the registry, the proxy runtime on the classpath and all metadata:

* **proxies** (`sz.ProxyMain`): one proxy per shape through `ProxyFactory`, every member called once through it;
* **descriptors only** (`sz.MetadataMain`): the same members called once through the descriptors (`Method.invoke`, `Property.get`), no proxy. Both print the same checksum.

| Shapes | Proxies [bytes] | Descriptors only [bytes] | Difference [bytes] | Code area (proxies / descriptors) | Image heap (proxies / descriptors) |
|---|---|---|---|---|---|
| 1 | 14,299,136 | 14,139,392 | 159,744 | 6.49 / 6.34 MiB | 6.75 / 6.75 MiB |
| 10 | 14,614,528 | 14,299,136 | 315,392 | 6.72 / 6.49 MiB | 6.81 / 6.75 MiB |
| 100 | 17,883,136 | 15,491,072 | 2,392,064 | 8.93 / 7.56 MiB | 7.69 / 6.81 MiB |

Marginal cost per shape between 1 and 100 shapes: 36.2 KB with proxies, 13.7 KB for descriptors only, so **about 22.5 KB per shape of a five-member trait is attributable to the proxy** (the proxy class with its eight methods and its `Method` constants, its share of reflection metadata in the image heap, the call-site case). Between 10 and 100 shapes about 13 KB of that is code and 10 KB image heap. The fixed cost of the proxy runtime plus the first shape is about 156 KiB (difference at 1 shape). For comparison, the conformance images of check 9: image A (4 shapes) 15,769,600 bytes; the negative control C, in which no proxy class is built, 15,634,432 bytes (its main differs slightly from A's, so the 120 KB difference is indicative only). E-18's "about 0.1 MiB for one registered shape" is the same order as the 156 KiB here, which includes the runtime's proxy package. Executable sizes move in steps of 4 KiB-aligned sections; small differences (n = 1, 10) are coarse.

### 5.3 First call per shape on HotSpot

`sz.FirstCallMain` over the 100-shape module, five fresh JVMs (Graal JIT) and one native run. Per shape, in this order: the JDK proxy class alone (the module's call site with a trivial handler; on HotSpot the JDK generates the class here), the Anjunar proxy (class now cached; loads the trait metadata class and builds the shape's member table and handler), the first call (method-table miss), a second call, a second Anjunar proxy of the shape. Values: median over shapes 2 to 100 (shape 1 separately, it includes class loading and initialisation of the proxy runtime), range over the five JVMs.

| Step | HotSpot, shapes 2–100: median (p90) | HotSpot, shape 1 | Native image, shapes 2–100: median |
|---|---|---|---|
| registry and factory (once) | 110–124 ms | | 1.4 ms |
| JDK proxy class and instance | 474–521 µs (0.76–0.96 ms) | 6–13 ms | 0.6 µs |
| Anjunar proxy: member table and handler | 188–199 µs (0.28–0.38 ms) | 21–24 ms | 7.1 µs |
| first call: method-table miss | 21–23 µs (29–37 µs) | 0.54–0.59 ms | 2.6 µs |
| second call (still interpreted) | 1.7–1.8 µs | 4–7 µs | 0.1 µs |
| second Anjunar proxy of the shape | 12 µs | 0.3–0.4 ms | 0.3 µs |
| total for 100 shapes (class, proxy, first call) | 101–116 ms | | 1.2 ms |

**On HotSpot a new shape costs about 0.7 ms before its first call returns: about 0.5 ms for the JDK's proxy class and 0.2 ms for the framework's member table, plus about 20 µs for the first call.** For 100 shapes that is about 0.1 s at start-up or on first use, in addition to about 0.1 s of class loading for registry and runtime; in a native image it is about 1 ms in total. These costs fall on first use of each shape; an application that creates its contextual proxies at start-up pays them there. Not measured: HotSpot with an AOT cache (13.6); whether it can hold the JDK's proxy classes was not checked.

## 6. Verdicts on A-13, A-14, A-15

| Id | Verdict | Evidence |
|---|---|---|
| A-13 | **Holds for every tested form, with derivation rules the document must state.** The keys derived from `Symbol.signature` equal the JVM descriptors for value classes, unions, intersections, primitive, reference, nested and generic arrays, by-name, repeated, opaque, nested-class, bounded and unbounded type-parameter, symbolic and encoded names, multiple parameter lists and generic bridges (`save(Ljava/lang/Object;)`, `saveAll(Ljava/lang/Object;)`). Rules: skip type-parameter counts, encode names, resolve signature class names to symbols (section 4.2). Separately, three forms need a representation rule (value classes, by-name, generic arrays). | `fixtureMetadata/test` 8/8; check 1 on JVM and native |
| A-14 | **Holds.** A `tableswitch` with four constant-array `Proxy.newProxyInstance` calls registered all four shapes without metadata; the synthetic module did the same for 100 shapes in one switch (section 5.2). | Image A, check 9; size images |
| A-15 | **Holds.** `proceed` from another thread ran the application method on that thread, on the JVM and in both native images; the context holds no thread-bound state and its attributes map is thread-safe (`TrieMap`). | Check 3 |

## 7. Q-16: concrete trait methods of target-less proxies

Experiment `q16/` (`Q16Main`, `native-q16.ps1`, outputs in `q16/out/`): a trait `Defaults` with an abstract `name()` and a concrete `greet() = "hello " + name()`; a JDK proxy over `[q16.Defaults]` created with a constant interface array (so the shape is registered in every variant); a handler that answers `name()` with `world` and handles `greet()` either with `InvocationHandler.invokeDefault` or with the forwarder described below. On the JVM both print `hello world`. Native images built with `--exact-reachability-metadata`:

| Variant | Registration | `invokeDefault` in the native image |
|---|---|---|
| v0 | none | `MissingReflectionRegistrationError: Cannot reflectively access method 'jdk.proxy4.$Proxy/s2d8a0411#proxyClassLookup(java.lang.invoke.MethodHandles$Lookup)'`. The message suggests adding `{"type": {"proxy": ["q16.Defaults"]}}`, which is already registered. |
| v2 | everything `native-image-agent` records for a JVM run of `invokeDefault` without caller filter: the proxy shape, launcher and Scala-library entries; nothing about `proxyClassLookup` (the JDK's internal reflective call is not recorded) | `MissingReflectionRegistrationError: Cannot reflectively invoke method 'private static … proxyClassLookup(…)'`; now the message suggests the proxy entry with `"methods": [proxyClassLookup]` |
| v1 | that suggestion, plus `greet()` and `name()` of the interface for invocation | Registration accepted; fails one step later: `InternalError: IllegalAccessException: symbolic reference class is not accessible: interface q16.Defaults, from class jdk.proxy4.$Proxy/s2d8a0411 (module jdk.proxy4)` |
| v3 | v2 plus all declared and public methods, constructors and fields of the interface, of the proxy class and of `java.lang.reflect.Proxy` | same `IllegalAccessException` |
| v4 | v1 plus the build flag `--add-reads=jdk.proxy4=ALL-UNNAMED` | builder warning `Unknown module: jdk.proxy4 specified to --add-reads` (the module exists only once the builder has created the proxy class); same `IllegalAccessException` |

How it fails: `invokeDefault` calls `Proxy.invokeDefault`, which obtains a `Lookup` by invoking the proxy class's private static `proxyClassLookup` reflectively and then calls `findSpecial` on the interface. Once the reflective call is registered, the access check of that lookup fails. The message points to module readability: in the image, the proxy class's dynamic module `jdk.proxy4` apparently does not read the application's unnamed module, a read edge HotSpot sets up when it defines a proxy class (this explanation was not checked in the GraalVM sources). No reachability-metadata construct expresses module reads, and the build flag cannot name the module.

**Answer to Q-16: no registration that GraalVM 25.3.4.1 accepts makes `InvocationHandler.invokeDefault` work in a native image.** After the registration problem comes a module-access problem that metadata cannot fix. The ban in 13.1 rule 7 stays. Whether a later GraalVM release changes this was not checked.

**A route without reflection.** Scala 3.9.0 compiles every concrete trait method twice: as an interface default method and as a public static forwarder, here `Defaults.greet$(Defaults $this)`, which runs the body through `invokespecial` with the argument as `this`. A Java class calling `Defaults.greet$(proxy)` from the handler executed the trait body with `this` = the proxy, and the body's call of the abstract `name()` went back through the proxy to the handler: `hello world` on the JVM and in all five native images, v0 included, without any metadata. Limits:

1. The forwarder does not exist in TASTy, so Scala source cannot call it; the call site has to be Java source (one generated Java class per module with one static method per concrete method of a target-less trait). ADR-003 makes Scala source the only generation target; this would be an exception.
2. It relies on a Scala compiler encoding (static `name$` forwarders, not marked synthetic in 3.9.0, which is why `javac` accepts the call), not on a documented contract. A CI test against each supported Scala version would have to guard it.
3. Mixed compilation (Scala first, then `javac`) is needed in the generated configuration.

Recommendation: keep the decision of 11.5 for phase 5 (concrete methods of target-less proxies go to the `ProxyHandler`); close Q-16 with this answer and record the forwarder route as the option if a downstream framework needs trait bodies of target-less proxies, to be decided together with an ADR-003 exception.

## 8. Where JDK proxies behave differently from section 11

| # | Section 11 says | Observed | Consequence |
|---|---|---|---|
| B1 | 11.2: the proxy's `Object[]` is reused as the dispatcher's `Array[Any]`, not copied | True (bytecode: `ProxyMember.call` passes the array with `aload`), except for members with value-class parameters, whose arguments arrive unboxed (`Double` for `Meters`) and must be converted. Results of value-class type must be unboxed for the proxy. | Conversion rule (P1); one array copy for such members. |
| B2 | 10.3: a by-name argument is "the already evaluated value" | The proxy passes the `Function0`; evaluating it would change semantics | Thunk passes through (P3). |
| B3 | 11.3: keys from `Symbol.signature`, "`scala.Int` becomes `I` … a class becomes `L…;`" | Type-parameter counts in `paramSigs`, encoded names, and `$.` module-class segments in class names must be handled; two obvious implementations give wrong keys for nested classes | Rules of section 4.2 (P5). |
| B4 | 11.3: tables cover every member "visible in the trait (declared or inherited)" | With ADR-012 a trait's dispatcher covers only declared members; inherited ones go through the declaring trait's metadata | Table = declared members plus keys of overridden members; the runtime merges a shape's traits and their base traits, most specific declaration first (P6). |
| B5 | 11.3: "the JDK passes the `Method` of the first interface that declares it, and either trait's index reaches the same implementation" | True. The descriptor an interceptor sees is that of the first trait in canonical order (`Auditable.find`, not `UserRepo.find`) unless one trait extends the other | Interceptor bindings by annotation must consider every declaration of the member (P10). |
| B6 | 11.4: canonical order "by fully qualified name" | The JDK, the JSON and the registration use binary names (`Outer$Inner`) | Sort by binary name (P7). |
| B7 | 11.4: shape of a class = "all proxyable traits … the class implements" | Including base traits (`Base` of `UserRepo`) gives a different interface list and proxy class than E-18's `[Auditable, UserRepo]` | Minimal set: drop traits that are base traits of another member (P8). |
| B8 | 11.6: `InvocationContext.method: Method[?]`, `ProxyHandler.invoke(proxy, method: Method[?], …)`, `interceptors: Method[?] => …` | `val`, `var` and parameterless `def` reach the proxy like methods but are `Property` descriptors (7.4) | `member: Member` (P9). |
| B9 | 11.5: target-less concrete method "routed to the `ProxyHandler`" | True; `invokeDefault` fails in a native image under every registration tried (section 7) | Unchanged; a forwarder route exists (section 7). |
| B10 | 13.2/13.1: proxy shapes are created only through the generated call sites | True; the scan now proves it statically (constant-array check, none in the runtime) | Add the check to 13.5 (P16). |

Everything else in 11.2 to 11.5 behaved as written: one miss per `Method` then identity hits, concrete trait methods dispatched to the target (override runs), `val`/`def` accessors on the current target, unchecked and declared exceptions unchanged, undeclared checked wrapped, `Future` completion observable, closed world identical on both platforms, the trait-val setter unmapped.

## 9. Deviations and proposed corrections

### 9.1 Deviations of the PoC from the architecture

| # | Architecture | PoC | Reason |
|---|---|---|---|
| D1 | 10.1: proxy members in `ClassMetadata` and `MetadataModule` | Subclasses `ProxyClassMetadata`, `ProxyMetadataModule` in `proxy-api` | The published SPI could not be changed (section 2.1). |
| D2 | 11.6: `registry.proxies` | `ProxyRuntime.factory(registry)` | Same. |
| D3 | 11.6: `Method[?]` in `InvocationContext`, `ProxyHandler` and the interceptor function | `Member` | B8, P9. |
| D4 | 11.6 | `ObjectMethods` parameter on `newProxy` (default `Identity`) | 11.2 lets a framework choose delegation but the API had no way to say so. |
| D5 | 7.5 | `UnregisteredProxyShapeException`, `UnmappedProxyMethodException` in `anjunar.reflection.intercept`, extending `ReflectionException` | `anjunar.reflection` lives in the published JAR. |
| D6 | 17.9 fixture | Implementation classes (`UserRepoImpl`, `ExoticImpl`, `FriendlyGreeter`, `AuditedGreeter`) are described with their constructor only | Their members play no role in proxy dispatch; the trait metadata is complete. |
| D7 | 17.9 check 9 | The JSON-only image uses a second main with a test-only creation path (`ProxyRuntime.factoryWith`), plus a negative control | A non-constant array is needed, and the call sites must be unreachable, or the builder would register the shapes from them. |
| D8 | 17.9 check 10 | Scan passes with two proposed allowances | P14, P15. |
| D9 | 17.9 exit: Windows and Linux | Windows only | Only Windows was available. |

### 9.2 Proposed corrections to 10.1 and 10.3

| # | Problem | Proposal |
|---|---|---|
| P1 | 10.3 defines the descriptor representation of value-class arguments as the boxed instance; a JDK proxy passes and expects the underlying value | Keep 10.3 for descriptors. Add to 11.2/11.3: "For members with value-class parameters or results the handler converts between the proxy's erased representation and the descriptor representation through the value class's generated metadata (`construct`, `get`); a value class used in a proxyable trait must be described, otherwise the trait is not proxyable (diagnostic)." |
| P2 | 10.1: `proxyIndices` = "the invoke index each key maps to"; properties are dispatched through `get`/`set` | "`proxyIndices(i)`: `n >= 0` method index for `invoke`; `n < 0` property `~n`, read through `get` for a key without parameters, written through `set` for the setter key." |
| P3 | 10.3: by-name arguments are "the already evaluated value"; generated code cannot pass a thunk without `invokedynamic` | By-name arguments are passed as `scala.Function0` (their JVM representation), in descriptors and proxies alike; `ParameterSpec.runtimeClass` is `Function0`. The SPI gains `ByNameCall[A, R]` (one by-name parameter; more need variants or a closure in framework code). 13.1: generated code passes by-name arguments only through `ByNameCall`. |
| P4 | 10.1: "Every method has a default implementation that throws"; the runtime cannot tell which traits are proxyable without calling `proxyKeys` | Add `def proxyable: Boolean = false` to `ClassMetadata` (or a flag in `IndexEntry`, which avoids loading metadata classes for `shapeOf`). |
| P21 | 10.1/10.3, generator rules for dispatchers | "A parameter whose erased type is a generic array is cast to `Array[?]` (method type parameter) or through a generic helper (class type parameter), never to `Array[Any]`." |

### 9.3 Proposed corrections to section 11

| # | Section | Proposal |
|---|---|---|
| P5 | 11.3 Build time | Add the derivation rules of section 4.2: skip `Int` entries of `paramSigs`; JVM names through `NameTransformer.encode`; resolve signature class names to symbols (packages, then type members; `X$` is the class of module `X`) and build binary names from the owner chain; `X[]` → `[`. Name the trap: neither string splitting nor `Symbol.classSymbol` gives `Outer$Inner`. |
| P6 | 11.3 Build time | "For every member the trait declares, the key of its erased signature and the keys of all members it overrides. Inherited members are dispatched through the metadata of the trait that declares them (ADR-012); the runtime merges the tables of a shape's interfaces and their base traits; for a key declared by several traits the most specific declaration wins, otherwise the first in canonical order." |
| P7 | 11.4 Canonical order | "sorted by JVM binary name (`Class.getName`)". |
| P8 | 11.4 Shape of a class | "the minimal set of proxyable traits and Java interfaces the class implements: a trait that is a base trait of another member of the set is left out." |
| P9 | 11.6 | `InvocationContext.member: Member` instead of `method: Method[?]`; same for `ProxyHandler.invoke` and the interceptor function. A `Property` member's `proceedWith` takes no arguments (getter) or the new value (setter). |
| P10 | 11.5, new row | "A method declared by several traits of one shape: the context carries the descriptor of the most specific declaration, else the first trait in canonical order; frameworks that bind interceptors by annotation consider every declaration." |
| P11 | 11.6 | `ObjectMethods` (Identity default, Target), and `isProxy` via `Proxy.getInvocationHandler` (needs P14). |
| P12 | 11.2 | "A target source that returns `null` or an object that does not implement the trait raises `ArgumentTypeException` before the chain." |
| P13 | 7.5 | Add `UnregisteredProxyShapeException` and `UnmappedProxyMethodException`. |

### 9.4 ADR-007 and 13

| # | Section | Proposal |
|---|---|---|
| P14 | ADR-007 allowances | Add `Proxy.getInvocationHandler` (reads the handler field; no reflection on application code; works in a native image without metadata), for an exact `isProxy`. |
| P15 | ADR-007 allowances | Add "the type `InvocationHandler` in the signature of `MetadataModule.newProxyInstance` in `reflection-api`" (10.1 puts it there). |
| P16 | 13.5 static row | "…and checks in the bytecode that every `Proxy.newProxyInstance` receives an array literal of class constants (Scala inserts a `checkcast` before the call, which the builder accepts), and that the runtime contains no such call." |
| P17 | 13.1 rule 3 | Mention `Array[Any](…)`: it passes `ClassTag.Any`; use `new Array[Any](n)`. |
| P18 | 13.2 | Mark the two registrations as verified in the `@switch` form (A-14) and for 100 shapes in one switch; record the negative control. Record that GraalVM's `MissingReflectionRegistrationError` for `invokeDefault` suggests adding the proxy registration, which does not help (section 7). |
| P19 | 13.2 cost line | Replace "about 0.1 MiB … 15 ns" by the measurements of section 5. |
| P20 | 16.3 / 16.4 | A-13 to A-15 verified on Windows (Linux pending); Q-16 answered (section 7). |

## 10. Recommendation on ADR-023

**Confirm ADR-023, with changes.**

Why confirm:

* The mechanism carries every case of 17.9 on HotSpot and in a native image with identical results: contextual targets, interceptor chains with all `proceed` variants, `proceed` from another thread, asynchronous results, object methods, exceptions, target-less proxies, the closed world.
* Both registrations work on their own (check 9): the generated `@switch` of constant-array call sites (A-14, also with 100 shapes in one switch) and the generated JSON. The bytecode scan and the agent trace confirm that no application method is reached reflectively and that `invokeDefault` is not used.
* The key derivation from TASTy matches the JVM for every tested form (A-13), and the JVM test that compares it with `getMethods()` caught a wrong derivation (`Symbol.classSymbol` for a class nested in an object) on its first run. That test belongs in phase 5 as specified.
* The costs are moderate and predictable: 7 to 11 ns per call on HotSpot and 10 ns in the native image, no allocation by the handler beyond the JDK's own array and boxes (C2); about 22.5 KB of executable per shape of a five-member trait; about 0.7 ms per new shape on first use on HotSpot, about 10 µs in a native image.
* None of the findings would go away with another proxy mechanism. Value-class erasure, by-name thunks and generic-array erasure are properties of the JVM signatures that any dispatcher sees. A generated-subclass design would add a proxy compiler on top (ADR-023's context).

Changes that the confirmation should carry (details in section 9):

1. Representation at the proxy boundary: value classes converted through their generated metadata (P1); by-name arguments as `Function0`, with `ByNameCall` in the SPI (P3); no `Array[Any]` casts for generic arrays (P21).
2. Member model: `Member` instead of `Method[?]` in 11.6 (P9); property references in `proxyIndices` (P2); an explicit proxyable marker (P4).
3. Key tables and shapes: the derivation rules of section 4.2 (P5); declared members plus overridden keys, merged at run time (P6); canonical order by binary name (P7); minimal interface set per class (P8); the "same method in two traits" rule (P10).
4. ADR-007: allow `Proxy.getInvocationHandler` and the `InvocationHandler` type in the SPI signature (P14, P15); extend the static check by the constant-array rule (P16).
5. Q-16 closed: `invokeDefault` cannot work in a GraalVM 25.3.4.1 native image even with every registration tried; concrete methods of target-less proxies stay routed to the `ProxyHandler`; the static-forwarder route is recorded as an option (section 7).

The negative consequences that ADR-023 lists were all confirmed as stated and need no change: the trait requirement, self-invocation not intercepted (tested; methods declared only in the class are unreachable through the proxy by construction), `UndeclaredThrowableException` for undeclared checked exceptions, no execution of concrete trait methods on target-less proxies, the JDK's argument array and boxing (scalar-replaced by the Graal JIT, 56 B per call with C2 in this test).

Still open before the decision is final in the sense of 17.9's exit: the Linux run.

## 11. Not done, open

* Linux: not run.
* Java interfaces as shape members (11.4 allows them): not in the fixture.
* The generator does not yet produce key tables, call sites or the JSON; everything here is hand-written in the generated form. Phase 5 must regenerate it and pass the same checks (19, phase 5).
* `proceedWith` for property setters is implemented but not exercised by a check.
* The JMH run measured time and allocation per call; the phase-5 budget for allocation is not defined yet (Q-14).
* The two unprinted native-image warnings ("The build process encountered 2 warnings") were not identified, as in the runtime half.
