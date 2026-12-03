# Generated proxies for traits and classes: milestones 1 to 6

| | |
|---|---|
| Date | 2026-12-03 |
| Branch | `claude/generated-proxies-4e08e0`, cut from `master` at 607d1e6 (`master` has not moved since) |
| Brief | Replace the JDK interface proxies of phase 5 with proxies the generator writes, for traits and classes, the same mechanism on the JVM, in a native image, on Scala.js and on Scala Native (the owner's decision of 2026-12-03). Milestone 1 settles the class question and has a stop criterion; milestones 2 to 6 build trait proxies, class proxies (S4, S5), the removal of the JDK-proxy machinery with ABI 4, the conformance on four platforms and the measurements. |
| State | Milestones 1 to 6 done on Windows; not merged, not pushed, not run in CI or on Linux. Milestone 1 stopped, as the brief required; **the owner decided D1 to D5 as recommended on 2026-12-03** ("Ja, wie empfohlen"). Sections 1 to 10 are the report of milestone 1, kept as written then; section 11 reports milestones 2 to 6. |
| Evidence | `docs/proxies/evidence/m<n>-*.txt` per milestone; the experiments in `docs/proxies/milestone1/`, `milestone2/` and `milestone3/` |

Marks: **[V]** verified here, with the evidence file named; **[D]** from documentation, a specification or the
architecture; **[A]** assumed or reasoned, not run.

## 1. Result

**The stop criterion is met for client proxies, the proxies of normal scopes.** The brief says: stop "if no strategy proxies
idiomatic Scala classes (constructor injection) without placeholder construction that can fail or corrupt state
silently". In generated Scala source, every subclass runs the superclass's primary constructor, its class body, the
constructors of its superclasses and the initialisers of its traits **[V]** (`m1-compiler-rules.txt`, `m1-run-*.txt`). A
client proxy needs a separate object whose target changes with the context, so it must construct the class without a
real instance behind it. That object can only be built with placeholder arguments or with arguments the author supplies.
For the idiomatic class, `class UserService(repo: UserRepository, clock: Clock)` whose body uses `repo` and `clock`, both
routes run the body with values that are not the dependencies. On every platform this either throws or silently
corrupts state **[V]**.

Two strategies come out of milestone 1 without that defect, but neither one is a client proxy for the idiomatic class:

| Strategy | Use | Idiomatic class (constructor injection, body uses the dependencies) |
|---|---|---|
| **S4: the proxy is the instance.** A generated subclass is constructed once, with the real arguments, and is the bean instance; its overrides run the interceptor chain and end in `super` | Interception: interceptors, decorators' chain, Weld's model | **Works [V]**, on all four platforms, without placeholders. It cannot be a client proxy: its target is itself |
| **S5: verified inert construction.** A build-time check of the class's TASTy proves that constructing it with placeholders only stores them; a delegating subclass is generated only then | Client proxies of normal scopes | **Rejected by the check [V]**, with the offending statements named. The class becomes proxyable when its derived state is a `lazy val` or `def` and it exposes no public `val` |

The three strategies the brief named fail for the idiomatic class **[V]**. Placeholder arguments (S1) threw a
`NullPointerException`, and with another class body they silently registered the proxy globally and returned wrong
state. The author's proxy constructor (S2) and a companion opt-in (S3) must call the primary constructor in Scala, so the
body still runs, with stand-in values the author chose.

Consequences that hold whatever the owner decides **[V]**:

* **A `val` cannot be delegated per call** by a generated Scala proxy, neither in a trait nor in a class. Phase 5's JDK
  proxies did that; the phase-5 fixture relies on it (`UserRepo.version`, `UserRepo.origin`, `RemoteCatalog.region`,
  `Exotic.unit`). This contradicts row "`val`, `var` and parameterless `def` in traits" of 11.5 and the brief's "keep the
  11.6 contracts" (section 5).
* **Trait initialisers and trait parameters run when a generated trait proxy is created**; JDK proxies never ran them.
* `final` members, concrete `var`s and `private` members cannot be overridden. `sealed` classes, final classes, value
  classes, objects and classes with a private constructor cannot be extended.
* The proxy instance's `getClass` is the generated class, not the bean class.

The owner's decisions needed before milestone 2 are D1 to D5 in section 6, with recommendations. In short:

* **D1:** S4 for interception, with a hook for CDI to suppress self-invocation (RR-27).
* **D2:** S5 for class client proxies, with the trait as the alternative route.
* **D3:** a `val` member blocks a delegating proxy and gets a diagnostic.
* **D4:** a strict inertness rule with a small allowlist.
* **D5:** ABI 4.

No proxy code is built and nothing is measured yet.

## 2. Milestone 1: the class question

### 2.1 Setup

Everything was run on Windows 11 on 2026-12-03, from `docs/proxies/milestone1/`, with scala-cli 1.16.0 and the following
toolchains:

* Scala 3.9.0; the compiler rules also with 3.10.1.
* Oracle GraalVM 25.3.4.1, building with `-J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces` and no
  hand-written metadata.
* Scala.js 1.23.0 on Node.js 26.4.0, in development and release mode.
* Scala Native 0.5.13 with LLVM 23.1.6.

Linux was not run. The "generated" proxies are written by hand in the form the generator would emit: no lambdas, no string
interpolation, rule 8 of 13.1. A real generator emits the same Scala source, so the language rules apply to it unchanged
**[A]**. The scenarios use a minimal interceptor runtime (`run/shared/Runtime.scala`). In it a generated override calls
`Handler.invoke(this, index, args)`, and the terminal call is the generated method `$terminal(target, index, args)`.

The fixture (`run/shared/Fixture.scala`) covers what the brief lists:

* `UserService(repo, clock) extends Tracing`, the idiomatic case. Its body has `private val cache = buildCache(repo)`,
  `val createdAt = clock.now()`, `var hits`, `lazy val report` and a side-effecting statement. It has a self-invoking
  `describe()`, a `final def version()` and a `protected def secret()`. The trait `Tracing` has an initialiser that takes
  an id.
* `ReportService`, whose body never dereferences its parameters but registers `this` globally.
* `InertService`, whose body only stores its parameters.
* The generic `Store[T]`.
* `Greeter extends Named(n)`, a Scala 3 trait parameter.
* The case class `Point`.
* `Eager`, whose body calls an overridable method.
* `AuthoredService`, with a proxy constructor written by its author.
* A Java class `JavaService` with an injecting and a protected no-argument constructor, in Jakarta's style.

### 2.2 What a generated subclass can do: the compiler rules

Twenty cases, each compiled without options, with `-source:future`, and with `-feature -Werror`. Cases 1 to 16 were
compiled on Scala 3.9.0 and on 3.10.1, which give identical results. Cases 17 to 20 were compiled on 3.9.0 only **[V]**
(`m1-compiler-rules.txt`).

| Member or class | Overridden or extended by generated source? | Error or note |
|---|---|---|
| abstract `val` in a trait, concrete `val` in a trait or class | Only by a `val`, which is computed once at construction | `lazy val` → E164 "may not override a non-lazy value"; `@uncheckedStable def` → E164 "needs to be a stable, immutable value" (`m1-macro-stable.txt`) |
| `val` through a macro (`Symbol.newClass`, member flagged `StableRealizable`) | Runs, delegating per call | `-Xcheck-macros` rejects the flag as invalid for `newClass` members: not a contract (`m1-macro-stable.txt`) |
| abstract `var` | Yes, by a getter and setter pair delegating per call (case 2) | — |
| concrete `var` | No (case 3) | E164 "cannot override a mutable variable" |
| `final def` | No (case 4) | — |
| `private def` | No (case 17) | "overrides nothing" |
| `private[pkg] def` | Yes, from the same package (case 18) | The proxy must be generated in the class's package **[A]** for other packages |
| `protected def` | Interceptable through `super` (case 15); not delegable to another instance (case 14) | "cannot be accessed as a member of C from class CProxyProt" |
| `sealed` class | No (case 5) | "Cannot extend sealed class S in a different source file" |
| `final` class, value class | No (cases 7, 8) | "cannot extend final class" |
| `object` | No (case 9) | "is not a class type" |
| private constructor | No (case 10) | "cannot be accessed"; a `protected` constructor is fine (case 19) |
| case class, abstract class, generic class | Yes (cases 6, 16; the runs) | — |
| by-name, repeated and `using` constructor parameters | Yes (case 20) | — |
| class not declared `open` | Yes. The feature warning appears only with `-source:future` (case 11). `import scala.language.adhocExtensions` at the top of the generated file silences it there (case 12), so the author writes nothing | — |

### 2.3 What runs, per strategy: the runtime scenarios

The scenarios were run on the JVM, as a native image, on Scala.js in development and release mode, and on Scala Native.
All shared lines are identical on the four platforms **[V]** (`m1-run-jvm.txt`, `m1-run-native-image.txt`,
`m1-run-scalajs.txt`, `m1-run-scala-native.txt`). The one difference is the exception of a null dereference:
`NullPointerException` on the JVM, in the native image and on Scala Native; `UndefinedBehaviorError` with fastLinkJS;
`JavaScriptException` with fullLinkJS. The Java class ran on the JVM and in the native image only.

**S1, placeholder arguments**, a delegating subclass built with `null`, `0` or `false` for every constructor parameter
**[V]**:

* `UserService`: `new` threw `NullPointerException`, in `buildCache(repo)`, after the `Tracing` initialiser had already
  consumed a global id (`Tracing.<init> traceId=2`).
* `ReportService`: no exception, with silent corruption.
  * During `new`, the proxy registered *itself* globally (`registered globally during proxy construction: 1 (the proxy
    itself: true)`).
  * `render(3)` delegated correctly.
  * The `val title` read `Report null`, where the target says `Report sales`.
  * The `final def header()` returned `Report null (max 0)`, where the target says `Report sales (max 50)`.
* `Greeter`: the trait initialiser ran with `null`, and the trait parameter `name` read `null` on the proxy.
* `Point`: `x, y` were `0, 0`, and `point match { case Point(1, 2) => … }` was false for a proxy of `Point(1, 2)`.
* `InertService` and `Store[T]` worked, with no effects at construction; `Store` also worked with a target that switched
  between calls.

**S2, the author's proxy constructor** `def this(marker: ProxyConstruction) = this(NoRepository, EpochClock)` **[V]**:
Scala requires a secondary constructor to call the primary one first. So the body ran with the author's stand-ins
(`AuthoredService.<init> size=0`); delegation then worked. The failure moved from a crash to a silent run with stand-in
values.

**S3, a companion opt-in that supplies the arguments** (for example an `object UserService` member returning stand-ins)
was not run separately. It passes author-chosen values to the same primary constructor S2 reaches, so S2's result
applies **[A]**.

**S4, the proxy is the instance**, `UserService$Intercepted(h0, repo, clock) extends UserService(repo, clock)` **[V]**:

* The body ran once, with the real arguments (`Tracing.<init> traceId=3 | UserService.<init> cache=2`).
* `find`, `describe`, `revealed` and the protected `secret` were intercepted. The self-invocation of `find` inside
  `describe()` was intercepted too, because `this.find` reaches the override (`intercepted find | intercepted describe |
  intercepted find | …`).
* `final def version()` and the `val createdAt` were not intercepted and returned the instance's own correct values.
* `isInstanceOf[UserService]` was true.
* The generic `Store[Int]`, the trait-parameter class `Greeter` (`name Ann`) and the Java class through its injecting
  constructor worked.
* Case class `Point`: equality with `Point(1, 2)` held, and `copy()` returned a plain `Point`, not intercepted.

**Construction order in S4** **[V]** (second run, all four platforms):

* While `Eager`'s constructor runs, the generated subclass's *constructor parameter field* `h0` is already set, and a
  *body `val`* `h` is still `null` (`compute(5) sees parameter field h0 set, body val h null`).
* So the generated code decides whether calls made by the bean's own constructor are intercepted. The hand-written
  proxies test `h` and do not intercept them. After construction, calls are intercepted (`compute(1) … | intercepted
  compute`).
* That a body `val` is assigned after the superclass constructor is the language's initialisation order **[D]**. That a
  parameter field is assigned before it is the compiler's encoding, the same on all four back ends **[V]** but not a
  language guarantee **[A]**.
* Correction: the first run printed "constructor parameter field then: null". That line proved nothing, because the
  proxy's own `var seen = null` initialiser overwrote the recorded value after the superclass constructor. The experiment
  was corrected and rerun; the evidence files say so.

**Java class** **[V]** (JVM and native image):

* The delegating subclass built through the protected no-argument constructor skips the injecting constructor's body.
  Java's field initialisers still run (`JavaService field initialiser`).
* Delegation then works; the `final` method runs on the proxy with `null` state (`final null`).
* This is Jakarta CDI's rule (S §3.10). It works for Java classes only. A Scala class has no constructor that skips its
  body: a secondary constructor must call the primary one.

### 2.4 The inertness check (S5), prototype

`inspect/Inspect.scala` reads a module's TASTy with the TASTy Inspector. It decides whether constructing a class with
placeholders can have an effect **[V]** (`m1-inert-check.txt`):

* **Inert expressions:** a literal, `this`, a reference to a constructor parameter, and `compiletime.uninitialized`.
* **Inert statements:** a `def`, a type, a `lazy val`, a nested `object`, an abstract member, an `import`, and a `val` or
  `var` with an inert right-hand side.
* **Superclass-constructor arguments** must be inert expressions.
* **Every ancestor** is checked through its tree. A trait without a tree is accepted when the compiler marks it `NoInits`.
  `Object`, `Any`, `AnyRef`, `Matchable`, `Product`, `Equals` and `Serializable` are accepted as platform types.

The prototype also lists which members a delegating proxy can override and which it cannot: final members, `val`s, `var`s
and `lazy val`s.

Results on the fixture:

* **`UserService` is not inert.** The check names its three statements (`val cache = …buildCache(repo)`, `val createdAt =
  clock.now()`, the `World.record` statement) and the two of `Tracing`.
* **Not inert, each with the right reason:** `ReportService` (four statements), `Eager`, `DerivedArg` (a superclass
  argument `name.toUpperCase()`), `QuietChild` (an inherited noisy constructor), `Greeter` (the trait `Named`) and
  `AuthoredService`.
* **Inert:** `InertService`, `Store`, `StoresOnly`, `UsesPureTraits` and the case class `Point`. `Point` is inert but has
  the non-delegable `val`s `x` and `y`.
* **Not provably inert:** `new ConcurrentHashMap` (`Allocates`) and a read of an object's member (`ReadsObject`, which
  may run the object's initialiser). Both are harmless in practice; they are what D4 is about.

**Across modules** **[V]** (`m1-cross-module-trees.txt`): for superclasses and traits compiled in another module, both
the trees and the `NoInits` flag come from the class path's TASTy. So the check also covers ancestors from libraries that
ship TASTy. Java superclasses have no TASTy, so their constructors cannot be checked **[A]**.

The prototype is not a proof of soundness. An expression form it treats as inert by mistake brings S1's failure back
**[A]**. Milestone 3 would need a closed rule set with a negative test per form.

### 2.5 The strategies, as the brief asks

| | S1 placeholders | S2 author's constructor | S3 companion opt-in | S4 proxy is the instance | S5 verified inert + delegating |
|---|---|---|---|---|---|
| **The author writes** | Nothing | A secondary constructor with stand-in dependencies | A companion member with stand-in arguments | Nothing; the class must not be `final` or `sealed` | Nothing extra if the class is inert. Otherwise derived state as `lazy val` or `def`, no public `val`/`var`/`final`, or a trait |
| **At proxy creation** | Primary constructor, class body, superclass constructors and trait initialisers, with `null`/`0`/`false` | The same, with the author's stand-ins (Scala forces the primary constructor) | The same as S2 **[A]** | The bean's own construction, once, with the real arguments: the proxy *is* the bean instance | The same as S1, proven to only store the placeholders |
| **Fails silently** | Effects of the body: global registration, ids, metrics, threads. Wrong values in every member that cannot be delegated: `val`, `final`, `lazy val`, concrete `var`. Broken equality and pattern matching of case classes. Loud only where the body dereferences a placeholder | The same effects, with the author's values; stand-ins drift as the class changes | As S2 | Calls from the bean's constructor are not intercepted (the generated code's choice). `final` members and `val`s are not intercepted. `copy()` of a case class makes an unintercepted instance | Nothing, if the check is sound **[A]** |
| **Excludes** | Final, sealed and value classes, objects, private constructors | As S1, plus every class without the constructor | As S1, plus every class without the opt-in | As S1. It cannot be a client proxy, and it cannot wrap an instance it did not create (producers, `InterceptionFactory`) | As S1, plus every class that is not provably inert, which includes the idiomatic `UserService`, and every class with a public `val` (case classes) |
| **Idiomatic class** | NPE, or corruption (`ReportService`) | Body runs with stand-ins | Body runs with stand-ins | Works | Rejected with a precise diagnostic |

**Other routes considered:**

* **Proxies generated as Java source.** Java could implement a trait's `val` accessor per call. This is JVM and native
  image only, against the owner's "the same mechanism on every platform", and it relies on Scala's trait encoding. Not
  run **[A]**.
* **Bytecode or IR generation at build time.** Excluded by N5 and ADR-023, and per platform **[D]**.
* **The `StableRealizable` macro.** It works, but only with a flag the API declares invalid (2.2).
* **A compiler plugin that adds a body-skipping constructor to user classes.** Not explored. It changes the user's
  classes, which Reflection has never done. Whether a standard plugin can act before the TASTy is written, so that the
  generated Scala source can call the constructor, is unknown **[A]**.

### 2.6 The proxy model and what it means for CDI

The CDI draft (`scala-ee-cdi/docs/ARCHITECTURE.md`, read only) was revised for the owner's decision. It now asks for both
forms (RR-27) and for class proxies that "must not run the bean's primary constructor and class body with stand-in
arguments" (RR-26). It keeps Weld's semantics: self-invocation not intercepted (9.5, Q-C15) **[D]**.

* **Normal scopes: client proxies.** The proxy must delegate, because the target changes with the active context.
  * Trait route: a generated class over the bean's traits. This works for any bean class, final and case classes
    included. It runs trait initialisers and cannot delegate `val`s (section 3).
  * Class route: only S5. The class's construction is proven inert, so RR-26's intent holds: no effect, no observable
    stand-in state.
  * RR-26's letter cannot be met: generated Scala source always runs the primary constructor and the body **[V]**. This
    is a contradiction to report (section 5).
  * CDI's fallback, "a non-private no-argument constructor", does not avoid the body in Scala **[V]** (S2). It does for
    Java classes **[V]**.
* **Interceptors.** There are two forms.
  * *Delegating, fixed target:* ADR-C17 as designed, with a second hop per call through a client proxy. It needs a
    delegating proxy of the class (S5) or traits. Self-invocation is never intercepted, which is Weld's behaviour.
  * *The proxy is the instance (S4):* Weld's own structure, for every class that can be extended **[V]**. The container
    must construct the bean through the generated subclass's constructor: the bean's arguments plus the handler. The
    interceptor instances must exist before the bean; ADR-C17 already creates them first **[D]**. Self-invocation reaches
    the override **[V]**, so Weld's suppression needs a hook (D1).
  * Instances the container does not construct still need the delegating form: producer results and
    `InterceptionFactory`.
* **Decorators** (CDI's ADR-C09). The delegate is a target-less proxy over the delegate type; with generated proxies it
  is a generated class over the trait.
  * A concrete trait method can now run the trait's own implementation through `super`, instead of going to the
    `ProxyHandler`. Phase 5 marked that as not possible (11.5) **[A]**.
  * The decorator chain itself runs at the end of the interception chain, so S4 or a delegating interception proxy serve
    equally **[A]**.

## 3. Consequences for trait proxies (milestone 2)

* **`val` members.** An abstract or concrete `val` in a trait is implemented by a `val` in the generated class and
  computed once at creation **[V]**. Two options for the proxy:
  * Read the value from the target at creation: wrong for a client proxy, whose target changes.
  * Leave the placeholder.

  Phase 5 resolved such members on every call. The phase-5 fixture's `UserRepo.version`, `UserRepo.origin`,
  `RemoteCatalog.region` and `Exotic.unit` would lose that, and checks of milestone 2 would differ (D3). An abstract
  `var` stays delegable per call **[V]**.
* **Initialisers and parameters.** Creating a generated trait proxy runs every trait initialiser of the shape, with the
  placeholders for trait parameters **[V]** (`Tracing`, `Named`). Delegating trait proxies need the same inertness check
  as S5 classes (D4).
* **Target-less proxies** can call a trait's concrete implementation through `super` **[A]**. Abstract `val`s of a
  target-less shape have no value at all: the `ProxyHandler` could be asked once at creation, or the shape rejected (D3).
* **Checked exceptions.** No `UndeclaredThrowableException`: a generated Scala override rethrows whatever the target
  throws. R16 and R134 would be retired **[A]**, not run.
* **Generic overrides returning value classes** (NameBox, decision 2 of phase 5). The Scala compiler generates the bridge
  of the generated override, so the case that phase 5 left not proxyable should become proxyable **[A]**. The
  value-class representation rules of 11.2 disappear, because the generated override receives the Scala types and boxes
  them into `Array[Any]` in the descriptor representation **[A]**.
* **Keys.** The generated override passes its member index directly (`Handler.invoke(this, i, args)`) **[V]**. The key
  tables (`x b`), `Method` mapping and `ConcurrentHashMap[Method, KeyEntry]` go, and with them the per-call map lookup
  **[A]** (milestone 6 would measure it).
* **Identity.** `getClass` of a proxy is the generated class **[V]**. Lookups by class (`ClassRegistry`) must map a proxy
  to its bean class's descriptor **[A]**. `ObjectMethods` keeps its meaning for delegating proxies; an S4 instance has
  its class's own `equals`, `hashCode` and `toString` **[V]** (`Point`).

## 4. SPI and ABI outlook

* **What goes.** The dispatch contract at the proxy boundary changes completely. The `Method` key tables and
  `ProxyModule.newProxyInstance` with `InvocationHandler` go. Each module gets generated proxy classes and creation call
  sites: per delegating shape, `new X$Proxy(handler)`; per S4 class, `new X$Intercepted(handler, args…)` behind a
  constructor entry.
* **ABI.** By ADR-028 this is a new ABI version, ABI 4, one per release **[D]**.
* **API.** It stays as in 11.6 for delegating proxies, `TargetSource`, `InvocationContext`, `Interceptor`,
  `ProxyHandler` and `ObjectMethods`, apart from what D3 changes for `Property` members of `val`s.
* **Additions** **[A]**:
  * the creation of an intercepted instance (bean arguments plus interceptor function);
  * for RR-27, a way to call the terminal method without the rest of the chain, for example
    `InvocationContext.proceedToTarget()`, so that CDI can suppress self-invocation with its own state.
* **No `java.lang.reflect` left.** With the JDK proxies gone, the ADR-007 boundary allowance and the proxy entries of
  `reachability-metadata.json` can be removed. The forbidden-API scan can then forbid `java.lang.reflect` everywhere
  (milestone 4) **[A]**.

## 5. Deviations from and contradictions to the architecture, the CDI draft and the brief

| Where | States | Milestone 1 finds |
|---|---|---|
| 11.1, ADR-023, N5, the bets row, 11.5 row 1 | No generated proxy classes; JDK proxies only; a trait per proxied bean | Superseded by the owner's decision of 2026-12-03; to be rewritten when D1 to D5 are taken. Not edited here: the architecture is read-only for this work |
| 11.1, 13.7, N6 (revision 9, Q-P11) | Proxies are JVM-only | The owner's decision makes them all-platform; the hand-written forms run on all four platforms **[V]** |
| 11.5, row "`val`, `var` and parameterless `def` in traits" | Resolved on the current target on every call | Impossible for `val` in generated Scala source **[V]**; only the invalid-flag macro does it |
| Brief, milestone 2: "keep the 11.6 contracts" | — | The per-call `Property` read of trait `val`s cannot be kept (D3) |
| 11.5, row "Self-invocation" and R15 | Not intercepted | Not intercepted for delegating proxies; intercepted by S4 unless the chain suppresses it **[V]** |
| 11.5, row "Checked exceptions", R16 | Wrapped in `UndeclaredThrowableException` | Gone with JDK proxies **[A]** |
| 11.5, row "Target-less proxy, concrete trait method" | Not executed | Executable through `super` **[A]** |
| 11.3, 11.2 representation table | Key tables, value-class conversion at the boundary | Obsolete with generated overrides **[A]** |
| R14 | The trait requirement is a burden | Removed for interception (S4); for normal scopes only where S5 accepts the class |
| CDI RR-26 | The proxy "must not run the bean's primary constructor and class body with stand-in arguments" | Cannot be met literally in Scala source **[V]**; S5 meets its intent |
| CDI RR-26 and S §3.10 fallback | A non-private no-argument constructor | Avoids the body for Java classes only **[V]** |
| CDI ADR-C17 | An interception proxy per instance, a second hop | With S4 the instance is the interception proxy, as CDI's own revision anticipates **[D]** |

## 6. Decisions for the owner

**Decided on 2026-12-03: D1 to D5 as recommended, each option (a), (a), (a), (b) and yes** **[D]** (the owner, in the
session of this work: "Ja, wie empfohlen").

**D1, the interception model.**

* (a) **S4, the proxy is the instance**, for every class the container constructs and that can be extended. A delegating
  proxy with a fixed target for instances made elsewhere (producers, `InterceptionFactory`) and for final classes and
  case classes behind traits. Reflection routes self-invocation through the handler and offers a call of the terminal
  method without the rest of the chain, so that CDI suppresses it with its own state, as Weld does (RR-27). Reflection
  keeps no thread-bound state (11.5). Calls from the bean's own constructor are not intercepted, because the generated
  handler field is a body `val`, which rests on the language's initialisation order.
* (b) Delegation only (ADR-C17 as designed): classes only through S5 or traits; self-invocation never intercepted.

*Recommendation: (a).* It is the only form that intercepts the idiomatic constructor-injected class without placeholders
**[V]**, and it removes the second hop.

**D2, client proxies of classes (normal scopes).**

* (a) **S5**: a class is client-proxyable when its construction is proven inert and every member a caller can reach is
  delegable. Otherwise a diagnostic names the statements and members, and the bean needs a trait.
* (b) No class client proxies: normal scopes keep the trait requirement.
* (c) Unchecked placeholders (S1, S2 or S3): rejected by the evidence.

Java classes with a protected no-argument constructor can be added to (a) or (b) in Jakarta's form. *Recommendation:
(a) with the trait route kept.* The idiomatic `UserService` would become proxyable with three changes:

* `private lazy val cache`;
* `createdAt` exposed through a `def` over a private `lazy val`, which moves the moment the time is taken to the first
  read;
* `version()` no longer `final`.

`Tracing`'s initialiser would have to go too. That is the price of normal-scoped classes in Scala.

**D3, `val` members.**

* (a) A trait or class with a `val` that a caller can reach gets no delegating proxy. The diagnostic says "declare it as
  `def`". S4 does not intercept `val` reads. Property interception keeps abstract `var` pairs and parameterless `def`s.
* (b) Copy the value from the target at creation: wrong for normal scopes.
* (c) The `StableRealizable` macro: rejected (2.2).

*Recommendation: (a).* The phase-5 fixture and its checks change accordingly.

**D4, the strictness of the inertness rule**, for S5 classes and for delegating trait proxies:

* (a) Strictly syntactic, as prototyped.
* (b) (a) plus a fixed allowlist of allocations of standard collections and atomics (`new ConcurrentHashMap`,
  `Map.empty`, `AtomicLong`).
* (c) (b) plus an author's assertion annotation.

*Recommendation: (b)*, without an assertion, because an assertion is S2 again.

**D5, the ABI.** The new dispatch contract as ABI 4 (ADR-028). *Recommendation: yes.*

## 7. Open issues

* **Soundness of the inertness check.** It needs a closed rule set and a negative test per expression form. Ancestors
  without TASTy (Java superclasses other than `Object`) count as not inert **[A]**.
* **Placeholders for value-class, opaque-type and context parameters** of an S5 class: not run **[A]**.
* **`inline` members, extension methods and `given` members** of proxied classes: not tested.
* **Package-private members of a class from another module** whose proxy a `@proxiedResult` request generates elsewhere
  **[A]**.
* **RR-19**, the report of self-invocations: still needs method bodies. The inertness check reads constructor statements
  only.
* **Serialisation of proxies; `js.Object` subclasses on Scala.js:** not considered.
* **Linux:** not run.

## 8. Milestones 2 to 6: the estimates of milestone 1

These are estimates for after the decisions **[A]**:

* **2, trait proxies:** the generator emits a proxy class per shape and the call sites in the second pass, the handler
  takes the index, and the phase-5 checks are rewritten for D3. About 3 to 4 days.
* **3, class proxies:** S4 classes and constructor entries, the S5 check with its diagnostics, and the negative cases.
  About 4 to 6 days.
* **4, removal:** the JDK-proxy machinery, the key tables, the JSON proxy entries and the ADR-007 allowance; ABI 4; the
  scan without `java.lang.reflect`. About 1 to 2 days.
* **5, conformance on four platforms:** about 2 to 3 days.
* **6, measurements per 11.8 and 14.4:** about 1 day.

## 9. Reproduction and checks

The commands are in `docs/proxies/milestone1/README.md`. The experiments are not part of the sbt build, and no build input
changed: the branch differs from `master` only under `docs/proxies/`.

`scripts/verify-static.ps1` was run on the branch after milestone 1 **[V]** (`m1-verify-static.txt`). All 20 steps
passed, with "failed steps: none", in 20 minutes on Windows with Scala 3.9.0. The steps include the unit tests, the
golden test, the forbidden-API scans, the conformance on the JVM and in native images, the phase-5 checks with check 9,
the agent trace and the link check.

Not run, because nothing they read changed: the corpus run, the scripted tests, the incremental scripts, the CI-only
steps with Scala 3.10.1, and Linux.

## 10. Commits

* `9223884`: milestone 1, the experiments and their evidence.
* `e73b80e`: this report and `m1-verify-static.txt`.
* `0f68abf`: the owner's decisions D1 to D5.
* `666a4cd`, `ace136c`: milestone 2 (11.1).
* `165b979`: milestone 3 (11.2).
* `d403206`: milestone 4 (11.3).
* `eb355ba`: milestone 5 (11.4), with the measurement harness of milestone 6.
* `cbea661`: the merge of `master` at `04d60c4`, the Scala.js core (11.5).
* `a30b49c`: milestone 6 (11.6) and the closing report (11.7).
* `aeb6d49`: the checks of `a30b49c` (11.8).
* The commit that follows it: the merge of `master` at `abd3541`, architecture revision 10 (11.9).

## 11. Milestones 2 to 6

The owner decided D1 to D5 as recommended on 2026-12-03 (`0f68abf`). This section reports each milestone as it lands.

### 11.1 Milestone 2: generated trait proxies

Commits `666a4cd` (the milestone) and `ace136c` (follow-up).

* The generator writes one class per proxy shape, `Proxy$<n>`, into `Proxies.scala` of the module, and
  `Proxies extends spi.ProxyModule` creates them (`newProxy`). The module class returns it from
  `MetadataModule.proxies`. There is no service file, no reachability metadata and no `java.lang.reflect` on this path
  **[V]** (`m2-verify-static.txt`).
* The phase-5 suite runs through the generated classes on the JVM and in a native image built with
  `--exact-reachability-metadata` and no metadata at all, with identical result lines **[V]**.
* Decision D3 applies to traits: a `val`, `lazy val` or concrete `var` makes a trait not proxyable (R131); an abstract
  `var` is implemented by a getter and setter pair. Decision D4 applies to trait initialisers.

**Deviation, found by verify-static [V]** (`m2-link-check-before-fix.txt`). After `666a4cd` every step passed except the
link check. That check still assumed the JDK-proxy design: it expected no `Proxies.class` in the Scala.js and Scala
Native JARs. Generated proxies are ordinary classes on every platform, so the premise is obsolete. `ace136c` changes the
check to require no JDK proxy references and no native-image metadata, and lists the proxy classes it finds. The rerun
passed.

### 11.2 Milestone 3: class proxies

Two class forms, per decisions D1, D2 and D4. The experiment `docs/proxies/milestone3/forms/forms-class.scala` gave the
same output on the JVM, on Scala.js (fast and full link) and on Scala Native 0.5.13 **[V]** (`m3-class-forms.txt`).

* **S4, the intercepted subclass (D1).** The generated class is `Intercepted$<n>`. It is constructed with the class's
  own primary-constructor arguments, so the proxy is the instance. Its handle is a body `val`, which is `null` while
  the class's constructor runs. An override calls `super` directly then, so calls the constructor makes are not
  intercepted. Afterwards every override passes its call to the handle. The interceptor chain ends in
  `InterceptedProxy.$reflectionSuper`, a switch of `super` calls from an `Array[Any]` in descriptor representation.
  `equals`, `hashCode` and `toString` stay the class's own.
* **S5, the delegating class proxy (D2).** The class's own proxy shape, created like a trait shape's proxy (`newProxy`,
  `newTargetless`). Its parent call passes placeholders (`null.asInstanceOf[T]`; a repeated parameter left out). It is
  generated only when construction is inert (D4) and every member a caller can reach is a `def` that the proxy
  overrides.
* **API.** On `ProxyFactory`: `classShape(cls)`, `interceptable(cls)` and `newIntercepted(cls, arguments, interceptors)`.
  `newIntercepted` validates the arguments against the primary constructor's descriptor before the class runs. On
  `InvocationContext`: `proceedToTarget()` runs the terminal call and skips the rest of the chain. With its own state,
  an interceptor suppresses self-invocation with it, as RR-27 asks. The runtime keeps no thread state.
* **SPI and index.** `spi.InterceptedProxy`; `ProxyModule.newIntercepted(entry, h, args)`, a switch over the module's
  intercepted classes. The index gains new records:
  * `x i <class>` plus an `x t` member list per intercepted class;
  * `x u <reason>` per requesting class without S5;
  * `x v <reason>` per requesting class without S4.

  `classShape` and `interceptable` return those reasons at run time.
* **Diagnostics.**
  * R138 (info): a requesting class without trait shape has no S5, and why.
  * R139 (info): the same for S4.
  * R130 is now issued only when a class gets no proxy at all (no trait shape, no S5, no S4), and it names both reasons.
  * R133 also covers members that no class proxy overrides.

**What the generator decides [V]** (`m3-phase5-checks.txt`, negative check):

| | S4: intercepted subclass | S5: delegating class proxy |
|---|---|---|
| Class | public at a stable path; not final, sealed, abstract, a value class or an object; no unsatisfied self type, no higher-kinded type parameter; public primary constructor listed by its descriptor | the same, but abstract classes are allowed (the proxy implements the abstract members) |
| Construction | the class's own, with its arguments | inert (D4): the class body, the arguments to the superclass constructors and the trait initialisers hold only literals, constructor parameters and allocations of the fixed list. A Java superclass other than `Object` counts as not inert. A default argument getter that runs code blocks S5 |
| Members | overrides the public, non-final, non-inline methods and parameterless `def`s that the descriptors list. Not overridden: `val`, `var` accessors, `final`, `inline`, protected and private members, and a method whose terminal call cannot be written (a type parameter bounded by another one) | every public member must be a delegable `def`. A `val`, `lazy val`, concrete `var`, `final`, `inline`, package-private or undescribed public member blocks S5 (D3) |
| Members of ancestors | of this run's described classes and traits, and of other modules' proxyable traits as their manifests record them. A described ancestor class of another module blocks both forms | the same |

**Checks [V].**

* Phase-5 suite: 20 checks, identical on the JVM and in the native image (`m3-phase5-checks.txt`). Checks 17 to 20 are
  new:
  * 17: S4 with by-name, repeated, `using`, value-class and generic parameters, the constructor's own call, self-invocation, final and protected members;
  * 18: `proceedToTarget`;
  * 19: S5 over a contextual target, an abstract class target-less, a generic class with both forms;
  * 20: reasons and argument validation.
* Negative check: all expected diagnostics, now including the class cases. The generated code for the odd ones compiles:
  Java superclass, `inline`, package-private, `lazy val`, concrete `var`.
* Unit tests: 15 suites, 104 tests.
* Golden test: only the phase-5 goldens change.

**Decisions taken here [A], for the owner to confirm:**

* **R138 and R139 only for a class without trait shape.** A final bean with a trait shape would otherwise get two infos
  that change nothing. Its index entry records the reasons all the same.
* **Both forms for every requesting class that can have them.** The framework chooses. The cost in code size is
  measured in milestone 6.
* **Public primary constructor only.** A protected primary constructor would also work, because a generated subclass may
  call it. It is not supported, to keep one rule for S4 and S5.

**Open issues [A]:**

* **Private state reached through another instance.** S5 overrides every public member. A private member that the
  class's own code calls on another instance of the class (`other.secret`) would run on the proxy's placeholder state.
  The check does not read method bodies, as RR-19 noted.
* **Described ancestor classes of other modules.** A module records member lists for its proxyable traits only, so a
  class that extends another module's described class gets no class proxy. Recording members for classes too would
  lift this.
* **Index size.** Each requesting class's reasons are stored in full. In the phase-5 application module that adds
  264 bytes for two final classes (`ap0/phase5/app-metadata/model.txt`). Milestone 6 measures this. With ABI 4 the
  reasons could share the index's string table.

**Deviation, found by verify-static [V]** (`m3-verify-static.txt`). verify-static of `165b979` passed every step but
the forbidden-API scan, which found four `invokedynamic` constants in the phase-5 module's generated code:

* a closure in `Intercepted$0` for the by-name argument of the terminal `super` call (`Billing.lazily`);
* a closure in `Proxies` for the by-name constructor argument in `newIntercepted`;
* the `$deserializeLambda$` method that each of those classes gains.

ADR-006 forbids closures in generated code. The commit of milestone 3 had been checked with the phase-5 checks, the
negative check, the golden test and the unit tests, but not with the scan. Milestone 4 fixes it (11.3).

### 11.3 Milestone 4: no JDK-proxy machinery, ABI 4

**Removed.** Nothing of the JDK-proxy design is left in the API, the runtime, the generator or the build plugin.

* `UnmappedProxyMethodException` is gone from the API. A generated proxy overrides exactly the members of its shape, so
  there is no `Method` that a key table could fail to map. `ErrorModelSuite` now checks that the class no longer
  exists.
* The forbidden-API scan has no proxy boundary any more. Phase 5 allowed part of `java.lang.reflect` (`Proxy`,
  `InvocationHandler`, some `Method` accessors) in the runtime's proxy package and in the generated call sites, and it
  checked that every `Proxy.newProxyInstance` call received a constant interface array. Both allowances and that check
  (`ClassFileReferences.proxyCreations`) are removed. The scan now reports one number: `java.lang.reflect` references
  outside compile-time-only code, allowed none. It is 0 for the API, the runtime and every generated module **[V]**.
* The generator's options `--platform` and `--native-image-dir` are removed, and so is the plugin's code that passed
  them. The generated code is the same on every platform, and there is no native-image registration to place.

**ABI 4 (decision D5).** `spi.Abi.Version` is 4. Every generated module and proxy module declares 4, and the runtime
accepts exactly 4.

* All goldens changed only in the ABI lines: the file headers, `abiVersion`, the `m` line and the seal of the encoded
  index, and the header of `model.txt` **[V]**.
* `RegistryAssemblySuite` pins the rejection of ABI 1, 2, 3 and 5 ("supports ABI 4 to 4").
* `scripts/verify-abi-compat.ps1` has a new section D against `607d1e6`, the last ABI 3 commit after the rename. That
  build's runtime and this one must reject each other's modules, while the runtime of `607d1e6` still accepts its own
  modules as a control. CI runs the script, with the step's timeout raised to 55 minutes and the job's to 135. Run on
  `d403206` after verify-static: 0 failures **[V]** (`m4-abi-compat.txt`). This runtime accepts its own ABI 4 module
  and rejects the ABI 3 build's synthetic module. The ABI 3 runtime rejects this build's ext, phase-1 and domain
  modules. Sections A to C pass as before.
* `scripts/verify-sample.ps1` now expects `hello_hello (ABI 4)`. It has not been run here either, because it publishes
  into the local Ivy repository, which the brief rules out.

**Fix for milestone 3 (ADR-006).** By-name arguments of intercepted subclasses now go through the SPI's `ByNameCall`, as
the dispatchers' calls have since phase 1. The generator wraps the call in an anonymous `ByNameCall` whose `call` method
receives the argument as a by-name parameter, then forwards that parameter, which needs no closure:

* For the terminal `super` call, the call is made from inside the anonymous class, so it names the intercepted class:
  ``(new ByNameCall[Int, Any] { def call(byName0: => Int): Any = `Intercepted$0`.super.lazily(byName0) }).apply(a(0)…)``.
  The compiler reaches the outer class's `super` through a super accessor.
* For creation, `newIntercepted` wraps the constructor call in the same way.

The helper `Emitter.byNameCalls` now serves the dispatchers and the intercepted subclasses alike. After the fix:

* the scan finds 0 `invokedynamic` constants in the phase-5 module's generated code (46 class files);
* check 17 (by-name constructor argument and the by-name member `lazily`) gives the same lines on the JVM and in the
  native image **[V]**.

**Checks [V].**

* Unit tests: 15 suites, 105 tests, 0 failures.
* Golden test passes.
* Forbidden-API scan: PASS, with 0 violations and 0 `java.lang.reflect` references.
* Phase-5 negative check passes, and the generated negative code compiles.
* Phase-5 checks: 20 of 20, with JVM and native lines identical.
* Link check: JVM, Scala.js and Scala Native lines are identical, and every module reports ABI 4.
* verify-static of the commit, run from a snapshot of `d403206`: every step passes (`m4-verify-static.txt`).

**Contradictions to the architecture document [D].** It is read-only for this work, and it still describes the
JDK-proxy design in these places:

* 7.5 lists `UnmappedProxyMethodException` in the error model.
* 11.3 describes JVM keys and members without a key.
* ADR-007 allows `java.lang.reflect` at the proxy boundary.
* 5.4, 10.1 and ADR-028 state that every module declares ABI 3.

The document's next revision should replace these with this section and decision D5.

### 11.4 Milestone 5: one mechanism on four platforms

The phase-5 suite now runs from one set of sources on four platforms:

* on the JVM;
* in a native image built with `--exact-reachability-metadata` and no metadata;
* on Scala.js 1.23.0 under Node.js 26;
* on Scala Native 0.5.13.

On each platform the proxies are the same generated classes. There is no other mechanism on any platform, so the owner's
reason for class proxies, "the same mechanism on every platform", holds for the suite **[V]**
(`m5-phase5-platforms.txt`).

**Build.**

* Four `projectMatrix` builds have Scala.js and Scala Native rows: `ap0Phase5LibX`, `ap0Phase5X`, `ap0Phase5AppX` and
  `ap0Phase5ChecksX`. They compile the Scala sources of the JVM projects under the same module names. The module ids,
  shapes and generated `Proxy$<n>` and `Intercepted$<n>` classes are therefore those of the JVM, minus the one shape
  below.
* The checks reach the platform through a small seam, `p5.checks.Platform`, in `src/main/scalajvm`, `scalajs` and
  `scalanative` of `ap0/phase5/checks`. It gives the platform's name, whether it has threads, how to run a function on
  another thread, the Java-interface check (JVM only) and how to exit. Check 12's body moved into the JVM seam
  (`JavaInterfaces.scala`).
* `phase5Platforms` (root, `project/Phase5.scala`) does three things:
  * runs the suite on the JVM, from `main.js` of `fastLinkJS` under Node.js, and as the `nativeLink` executable;
  * compares every line with the JVM's;
  * fails on any difference that is not declared.
* verify-static has a new step, `phase5-platforms`. The CI job `link-check` runs the same task after the link check,
  and its timeout is raised to 60 minutes. That job has not run in CI yet, because nothing is pushed **[A]**.
* Since the merge of `master` (11.5), the Scala.js build is the one of the Scala.js core conformance: `ap0JsPhase5Checks`,
  a suite of `jsConformance`. The matrices keep only their Scala Native rows, and `phase5Platforms` runs that build.

**Result [V].**

| Platform | PASS | SKIP | FAIL |
|---|---|---|---|
| JVM | 20 | 0 | 0 |
| Native image | 20 | 0 | 0 |
| Scala.js (Node.js) | 19 | 1 | 0 |
| Scala Native | 19 | 1 | 0 |

The JVM and the native image give identical lines. Scala.js and Scala Native match the JVM except for these declared
differences, which are the only ones the task accepts:

1. **Check 09:** 13 shapes instead of 14, without `[Counter, JNamed]`.
2. **Check 12:** `SKIP`. Java sources compile for neither platform, so the Java interface `p5.lib.JNamed` and
   `Counter.scala`, which implements it, exist on the JVM only. A Java interface as a member of a shape is therefore a
   JVM and native-image case **[D]**.
3. **The RESULT line:** `19 passed, 0 failed, 1 skipped (12)`.
4. **Check 03, Scala.js only:** "proceed on another thread not tried: no threads on Scala.js (A-15)". Scala Native ran
   `proceed` on another thread, as the JVM does.

`CallOverhead.scala` is not compiled for the two platforms. It measures a JDK proxy as its baseline (11.6).

**Finding: the runtime did not link on Scala.js [V]** (`m5-phase5-platforms.txt`, the link error).

* `InvocationContext.attributes` was a `scala.collection.concurrent.TrieMap`. Its nodes (`BasicNode`, `MainNode`,
  `INodeBase`, `Gen`) are Java sources of the Scala standard library. The Scala.js library has no IR for them, so
  `fastLinkJS` failed with 123 linking errors as soon as an interceptor wrote an attribute.
* The link check of phase 3 and milestone 2 did not see this, because its program creates proxies but sets no
  attribute.
* The runtime now has its own `Attributes`, a `concurrent.Map` whose operations hold the map's lock. A lock costs
  nothing on Scala.js. Iteration runs over a copy, as `TrieMap`'s over a snapshot. The API type,
  `concurrent.Map[String, Any]`, is unchanged.
* A new unit test covers its operations: `putIfAbsent`, both `replace` forms, the conditional `remove`, `update`, `-=`
  and the contents as a `Map`.
* The first version extended `concurrent.Map` directly. The forbidden-API scan found the `toArray(ClassTag)` forwarder
  that such a class receives (13.1 rule 3). Based on `mutable.AbstractMap`, whose class already holds the forwarders,
  the scan passes again **[V]**.
* Whether `TrieMap` links on Scala Native was not tried. The fix came first **[A]**.

**Contradictions to the architecture document [D].** It still says the proxy runtime stays off Scala.js and Scala Native,
or that creating a proxy there fails with `UnsupportedOperationException`. This appears in:

* section 1: the status paragraph, and the row on N6;
* N6 in 2.2;
* the Scala.js row of 3.1;
* 11.1 and 11.6;
* 13.7: the support statement, and the link check's description;
* ADR-023.

With generated proxies, creation works on both platforms. The owner's decision of 2026-12-03 replaces those statements:
"Ja, Klassen-Proxies! damit wir auf jeder Plattform den gleichen Mechanismus haben". The next revision should say so.
It should also decide whether proxies join the Scala.js core's support promise before 1.0.

**Merge note: the Scala.js core branch [D], resolved by the merge in 11.5.** `claude/scalajs-core-882ad1` (Q-P11, based on `90d9d9c`; not merged when milestone 5 was committed) is
affected in two places:

* It passes the generator option `--platform js` to emit R112: on Scala.js, `@static` fields cannot be read. Milestone 4
  removed `--platform`, because generated proxies no longer depend on the platform. Whichever branch is merged second
  must bring the option back for R112 alone.
* That branch's plugin puts the runtime in compile scope on Scala.js and Scala Native. The matrices here name the
  runtime matrix as a dependency themselves. They should therefore build with either plugin, but that was not tried
  **[A]**.

**Checks [V].**

* Unit tests: the runtime's 5 suites pass, `ProxyRuntimeSuite` with 15 tests.
* Forbidden-API scan: PASS, with 0 violations and 0 `java.lang.reflect` references.
* Link check: 249 lines, identical on the JVM, Scala.js and Scala Native, ABI 4.
* Phase-5 checks: 20 of 20 on the JVM and in the native image, with identical lines.
* `phase5Platforms`: PASS.
* verify-static of the commit `eb355ba`: every step passes, `phase5-platforms` included (`m5-verify-static.txt`).

### 11.5 Merge of `master`: the Scala.js core

`master` moved from `607d1e6` to `04d60c4` while milestone 5 was being verified. It now holds the work package "Scala.js
core" (Q-P11, `433a6b2`, report `docs/platforms/scalajs-core.md`) and the architecture addendum E-47. As the brief asks,
the branch merged it before this report, in `cbea661`.

**Changes the merge needed.** Git merged the text without a conflict, but four changes were needed:

* **`--platform`.** The Scala.js core reports R112 when it validates a `@static` field, which cannot be read on Scala.js.
  To tell the platform, it uses the generator option `--platform`, which milestone 4 had removed. The option comes back
  for that check alone: `Options.platform`, parsed in `Main`, and passed by the plugin on Scala.js and Scala Native. It
  does not change the generated code. `--native-image-dir` stays removed.
* **`scripts/verify-sample-js.ps1`** expected `hello_hello (ABI 3)` and now expects ABI 4.
* **The phase-5 suite joins the Scala.js core conformance.** The parent session suggested building on that runner
  instead of a separate one.
  * `ap0JsPhase5Lib`, `ap0JsPhase5`, `ap0JsPhase5App` and the runner `ap0JsPhase5Checks` follow the pattern of the other
    suites (`jsFixture`, `jsRunner`). They omit `Counter.scala`, which implements a Java interface, and
    `CallOverhead.scala`.
  * `jsConformance` runs the suite under `fastLinkJS` and `fullLinkJS`, with its registry dump, against the JVM's.
  * Three differences are pinned: check 03 (no threads), check 09 (13 shapes) and the RESULT line (check 12 skipped).
  * `JNamed`, `Counter` and `NamedCounter` are listed as absent from the dump.
  * The milestone-5 matrices keep only their Scala Native rows, and `phase5Platforms` takes its Scala.js program from
    `ap0JsPhase5Checks`.
* **A comment** in the scripted test `reflection/scalajs` no longer calls proxies JVM-only.

**Checks of `cbea661` [V]** (`merge-checks.txt`):

* **verify-static:** every step passes.
* **`jsConformance`:** PASS. All 8 suites pass under `fastLinkJS` and `fullLinkJS`, with 10 pinned differences, every one
  of which occurs, and 2 absent-class entries. For the phase-5 suite:
  * result lines: 21 per link, 18 identical, 1 skipped, 3 pinned;
  * registry dump: 1,516 lines, all identical.
* **The plugin's scripted tests:** 10 of 10 pass, published into a scratch Ivy home. They include `reflection/scalajs`,
  whose library is compiled with `--platform js`.
* **The sample builds:** `samples/hello` on the JVM and `samples/hello-js` under `fastLinkJS`, `fullLinkJS` and `sbt run`
  all pass, and both report `hello_hello (ABI 4)`.
* The user's local Ivy repository was not written to.

**Contradictions [D].** Two read-only documents still describe proxies as JVM-only:

* The Scala.js core's report (`docs/platforms/scalajs-core.md`) says that creating a proxy on Scala.js fails with
  `UnsupportedOperationException`, in its support table, row "Proxies". It also lists the proxy checks of phase 5 as
  not run on Scala.js.
* The architecture document of `04d60c4` (11.6, 13.7) says the same.

On this branch the proxies are generated classes, and the phase-5 suite creates and calls them on Node.js in both links.
The next revision should change both documents, along with the statements listed in 11.4.

**Not run again:** `jsSize`, the Scala.js size measurement of the synthetic module. Its programs create no proxies, and
the runtime's proxy part is unreachable from them **[A]**.

### 11.6 Milestone 6: measurements

**Method [D].** The measures of 11.8 and 14.4, before and after, on the same machine on the same day:

* **before:** `master` at `04d60c4`, phase 5's JDK interface proxies, ABI 3;
* **after:** `cbea661`, this branch after the merge: generated proxies, ABI 4.

Each side was built from its own snapshot worktree. Each step was one `sbt --server -batch` process with a private,
empty action cache, and the steps ran one after the other with nothing else of this work building. Other sessions were
open on the machine, so the numbers are indicative, as 11.8 says of its own. The methods are 11.8's:

* JMH: 2 forks, 5 × 1 s warm-up and measurement, ± the 99.9 % error.
* The loop harness: 20 million calls per round, the median of five rounds after two warm-up rounds.

The evidence is in the files `m6-*.txt`; the driver's log is `m6-driver-summary.txt`. New on the "after" side:

* `ClassProxyCallBenchmark` measures `Tariff.price(Int): Long` directly, through S4 and through S5, each with 0, 1 and 3
  pass-through interceptors. The trait benchmark `ProxyCallBenchmark` is unchanged since phase 5.
* The loop harness `CallOverhead` measures the same class variants. To add them, milestone 5 (`eb355ba`) moved its round
  loop into a function that takes the loop as a parameter.
* The size modules of open classes, `ap0Phase5SizeClasses{1,10,100}` (below), are new in this commit. They were measured
  from the branch's worktree.

**Per call on HotSpot, Graal JIT [V]** (`m6-jmh-graal-before.txt`, `m6-jmh-graal-after.txt`). ns per call; the errors
of the proxy rows are between ± 0.023 and ± 0.090:

| Variant | Before | After |
|---|---|---|
| Direct call | 0.484 ± 0.005 | 0.484 ± 0.004 |
| JDK proxy, handler calls the target directly | 0.749 ± 0.012 | 0.749 ± 0.003 |
| JDK proxy, handler uses `Method.invoke` (the 14.4 baseline) | 3.061 ± 0.023 | 3.069 ± 0.018 |
| Trait proxy, fixed target, 0 / 1 / 3 interceptors | 5.966 / 6.384 / 7.014 | 4.654 / 4.580 / 5.636 |
| Trait proxy, contextual target, 0 / 1 / 3 interceptors | 6.222 / 6.594 / 7.298 | 4.441 / 4.605 / 5.724 |
| Class, direct call | — | 0.481 ± 0.003 |
| S4, intercepted subclass, 0 / 1 / 3 interceptors | — | 2.444 / 2.749 / 3.701 |
| S5, delegating class proxy, fixed target, 0 / 1 / 3 interceptors | — | 4.264 / 4.393 / 5.523 |

* The baselines agree to the third digit, so the two runs can be compared directly.
* Trait proxies are 20 to 30 % faster than phase 5's: 1.3 to 2.0 ns less per call.
* S4 is the fastest proxy. Without interceptors it takes 2.4 ns, below the 14.4 baseline of 3.07 ns. Trait proxies and S5
  stay above that baseline, at 1.4 to 1.5 times it.
* S4 ends the chain in a `super` call. S5 and trait proxies resolve their target and call it through its descriptor
  **[A]**; neither path was profiled.

**Per call on HotSpot, C2 [V]** (`m6-jmh-c2-before-pcores.txt`, `m6-jmh-c2-after-pcores.txt`). ns per call:

| Variant | Before | After |
|---|---|---|
| Direct call | 0.385 ± 0.026 | 0.372 ± 0.002 |
| JDK proxy, handler calls the target directly | 0.808 ± 0.004 | 0.804 ± 0.008 |
| JDK proxy, handler uses `Method.invoke` (the 14.4 baseline) | 2.388 ± 0.018 | 2.622 ± 0.506 |
| Trait proxy, fixed target, 0 / 1 / 3 interceptors | 8.271 / 8.473 / 22.522 | 6.966 / 7.116 / 22.420 |
| Trait proxy, contextual target, 0 / 1 / 3 interceptors | 8.299 / 8.536 / 22.452 | 7.224 / 7.706 / 24.364 |
| Class, direct call | — | 0.476 ± 0.034 |
| S4, 0 / 1 / 3 interceptors | — | 2.440 / 2.761 / 23.041 |
| S5, fixed target, 0 / 1 / 3 interceptors | — | 4.616 / 4.736 / 21.679 |

The proxy rows' errors are between ± 0.061 and ± 1.417 ns. Two rows are wider: the contextual target with three
interceptors (± 3.619) and S4 with three (± 3.557).

* **Without interceptors and with one,** trait proxies are 0.8 to 1.4 ns faster (10 to 16 %). S4 is as fast as on the
  Graal JIT: 2.4 ns, about the 14.4 baseline of 2.4 to 2.6 ns.
* **With three interceptors** every proxy takes 22 to 24 ns, as before, within the errors. The contexts escape, as
  under "Allocation" below.
* The "before" run reproduces phase 5's values: 8.25, 8.52 and 22.11 in 11.8.

**These two runs were made with the process affinity set to the logical processors 0 to 15** (`0xFFFF`), which sbt and
the JMH forks inherit (`m6-driver-summary.txt`). Before that, four C2 runs had been made without affinity:

* the first "before" run (`m6-jmh-c2-before.txt`), clean;
* "after" twice and "before" once more (`m6-jmh-c2-after.txt`, `m6-jmh-c2-after-2.txt`, `m6-jmh-c2-before-2.txt`). From
  about 10:13 on, every variant in every fork of these runs became 2 to 2.5 times slower in its third or fourth warm-up
  iteration, the direct call and the JDK proxy included **[V]**: "before" and "after" alike, with the same JVM options.

With the affinity the effect is gone on both sides **[V]**. The cause was not established; there are two candidates
**[A]**:

* **The scheduler.** The processor is an i7-14700KF, with P-cores and E-cores, and the scheduler may have moved the
  benchmark thread to an E-core.
* **Load from other sessions.** Other sessions were building on the machine during this work; at 11:01, for example,
  another session's sbt was running **[V]**. The driver's load check reads WMI's `LoadPercentage`, which has missed such
  load before.

The Graal runs and the loop harness ran before 10:13 and show no such step. That logical processors 0 to 15 are the
P-cores is Windows' usual numbering on this processor, not checked **[A]**. Phase 5's measurements ran without
affinity.

**Per call in a native image [V]** (`m6-call-overhead.txt`, loop harness). ns per call:

| Variant | Before | After |
|---|---|---|
| Direct call | 0.84 | 0.67 |
| JDK proxy, handler calls the target directly | 1.49 | 2.21 |
| Trait proxy, fixed target, 0 / 1 / 3 interceptors | 10.61 / 11.85 / 12.35 | 8.04 / 11.68 / 14.03 |
| Trait proxy, contextual target, 0 / 1 / 3 interceptors | 10.66 / 11.92 / 12.38 | 7.98 / 10.74 / 14.11 |
| Class, direct call | — | 0.37 |
| S4, 0 / 1 / 3 interceptors | — | 5.03 / 8.97 / 11.78 |
| S5, 0 / 1 / 3 interceptors | — | 9.79 / 12.03 / 14.38 |

* Compared with phase 5, a trait proxy call costs:
  * without interceptors, 2.6 ns less (−24 %);
  * with one interceptor, about the same;
  * **with three interceptors, 1.7 ns more (+14 %)**. Not profiled.

  11.8's phase-5 values were 10.35, 11.80 and 12.35 ns.
* S4 is again the fastest proxy, and S5 is close to the trait proxies.
* The harness changed between the two runs (see "Method"), and its baselines moved with it: the direct call from 0.84
  to 0.67 ns, the JDK proxy from 1.49 to 2.21 ns. Differences under about 0.7 ns are therefore not attributable to the
  proxies **[A]**.
* A JDK proxy in a native image needs a registration. Since milestone 4 no module supplies one, so the build supplies it
  to the harness's image (`project/Phase5.scala`). The phase-5 suite's own image has none.

**The loop harness on HotSpot [V]** (`m6-call-overhead.txt`) agrees with JMH in direction, in ns per call:

| Variant, 0 / 1 / 3 interceptors | Graal before | Graal after | C2 before | C2 after |
|---|---|---|---|---|
| Trait proxy, fixed target | 6.22 / 6.49 / 7.18 | 4.62 / 4.97 / 5.63 | 8.37 / 11.37 / 21.87 | 6.58 / 10.87 / 22.08 |
| S4 | — | 2.99 / 3.32 / 3.74 | — | 5.95 / 10.86 / 21.59 |
| S5 | — | 5.31 / 5.64 / 13.21 | — | 7.09 / 11.42 / 22.49 |

Two rows cannot be compared:

* **The JDK-proxy baseline.** It fell from 0.75 to 0.05 ns on the Graal JIT and from 4.99 to 0.55 ns on C2. The
  restructured harness apparently lets the JIT inline through the JDK proxy **[A]**.
* **S5 with three interceptors on the Graal JIT.** Its rounds are bimodal, between 6.24 and 13.34 ns, with a median of
  13.21. JMH gives 5.52 ± 0.04 ns over two forks. This was not analysed **[A]**.

**Allocation per call [V]** (JMH `gc.alloc.rate.norm`, B/op, from every C2 run; it does not depend on the slowdown
described above). On the Graal JIT it is about zero in every variant, before and after. On C2:

| Variant | Before | After |
|---|---|---|
| Trait proxy, 0 / 1 / 3 interceptors (fixed or contextual) | 56 / 56 / 176 | 56 / 56 / 200 |
| S4, 0 / 1 / 3 interceptors | — | ≈ 0 / ≈ 0 / 208 |
| S5, 0 / 1 / 3 interceptors | — | ≈ 0 / ≈ 0 / 208 |

* **Three interceptors: 24 bytes more per call.** An `InvocationContext` value now has a seventh reference
  field: the handle that `proceedToTarget` and the terminal call use. With compressed references that makes 48 bytes
  instead of 40 **[A]**, from the field layout, and three contexts are 24 bytes more. As in phase 5, C2 does not
  scalar-replace a chain of three contexts.
* **Trait proxies, 0 and 1 interceptor: 56 bytes, as before.** 11.8 counted them as the JDK proxy's own argument array
  and its two boxes. The criterion of section 19 allows exactly those: "beyond the JDK proxy's own argument array and
  boxing". There is no JDK proxy any more. The generated override builds the same `Array[Any](1)` and boxes the
  argument itself, and the result arrives boxed (`Proxies.scala`). The 56 bytes are therefore the framework's own now:
  * by the criterion's wording, trait proxies on C2 miss it by 56 bytes;
  * by its intent, nothing beyond one argument array and the boxes, they meet it as before.
* **Class proxies allocate nothing** without interceptors and with one, although their overrides build the same array. A
  likely reason, not checked **[A]**: C2 inlines the small dispatcher of `Tariff` (4 members) but not the large one of
  `Exotic` (A-13's forms), so the array escapes for `Exotic` only.

**Executable size per proxy shape [V]** (`m6-size-and-first-use.txt`). This is 11.8's program: per shape, a five-member
trait and a final class that requests it. For each size, two images are compared, both built with
`--exact-reachability-metadata`:

* the image that calls every member through a proxy;
* the image that calls the same members through descriptors.

Before, the descriptor-only image was built without the generated JSON, as in phase 5. After, there is no JSON to
remove. Sizes in bytes:

| Shapes | Before: proxies; descriptors only; difference | After: proxies; descriptors only; difference |
|---|---|---|
| 1 | 15,745,024; 15,491,072; 253,952 | 15,630,336; 15,499,264; 131,072 |
| 10 | 15,855,616; 15,527,936; 327,680 | 15,822,848; 15,544,320; 278,528 |
| 100 | 17,801,216; 15,884,288; 1,916,928 | 17,399,808; 15,904,768; 1,495,040 |
| Per shape, 1 to 100 shapes | 20,770; 3,972; **16,798 attributable to the proxy** | 17,873; 4,096; **13,777** |
| Fixed: the difference at one shape | **253,952** | **131,072** |

* A proxy shape costs 3,021 bytes less than before (−18 %), and the fixed part shrinks by 122,880 bytes (−48 %).
  Phase 5 measured 16,922 and 266,240 bytes (11.8), so the "before" run reproduces them within 1 % and 5 %. The fixed
  part was not analysed per class, as in 11.8.
* The descriptor-only image grows by 124 bytes more per shape than before. The index holds 242 more bytes per shape
  **[V]**, 24,195 in the 100-shape module (its generated `Module.scala`). They are:
  * each shape's member list, an `x t` record of 110 bytes;
  * per final requesting class, the two reasons why it has no class proxy, `x u` and `x v`, 66 bytes each.

  How much of that reaches the image was not analysed **[A]**.
* Every executable size is a multiple of 4,096 bytes. A per-shape figure over 99 shapes is therefore accurate to about
  ± 41 bytes **[V]**.

**Executable size of class proxies [V]** (`m6-size-classes.txt`). Milestone 3 left one cost to milestone 6: every
requesting class gets both class forms where it can have them (11.2). Measured with the same program, but with **open**
classes instead of final ones. Each class `C<i>` then has three proxies: its trait proxy, its delegating class proxy
(S5) and its intercepted subclass (S4). The proxy image creates and calls all three per class, and the descriptor-only
image calls the target three times. The generated `Shapes.scala` of the final-class modules is the measured snapshot's,
apart from line ends **[V]**. Sizes in bytes:

| Classes | Proxies | Descriptors only | Difference |
|---|---|---|---|
| 1 | 15,716,352 | 15,511,552 | 204,800 |
| 10 | 15,937,536 | 15,536,128 | 401,408 |
| 100 | 20,234,240 | 15,904,768 | 4,329,472 |
| Per class, 1 to 100 classes | 45,635 | 3,972 | **41,663** |

* **Per class, the two class forms add 27,886 bytes** to the trait proxy's 13,777. How the two forms divide that was not
  measured.
* **The fixed part grows by 73,728 bytes,** from 131,072 to 204,800. Presumably this is the runtime of class proxies
  **[A]**.
* **Reachability.** A module's `Proxies` creates proxies through two switches **[V]** (the generated code):
  * `newProxy` covers every trait shape and every S5 class shape;
  * `newIntercepted` covers every S4 class.

  A program that creates any delegating proxy of a module therefore carries every S5 class of that module, and one
  that creates any intercepted instance carries every S4 class **[A]**. A container that intercepts every bean through
  S4 and gives client proxies to only a few beans would still carry S5 for every requesting class.
* **Descriptor-only image.** It grows here by 3,972 bytes per class, as before the branch, against 4,096 bytes with
  final classes. Yet this module's index is the larger one **[V]**: its member lists alone take 34,485 bytes, and it
  has no reasons. The index size therefore does not explain the 124 bytes. They were not analysed **[A]**.

**Class files [V]** (`m6-classfiles.txt`). On the JVM a generated proxy is a class file of its own; a JDK proxy was a
class the JDK generated at run time. The size modules have the same sources before and after. Per shape, from 1 to 100
shapes, in bytes:

| Class files, per shape | Before | After |
|---|---|---|
| `Proxy$<n>` | — | 2,639 |
| `Proxies`, the module's proxy factory | 50 | 113 |
| `Module`, which holds the index | 226 | 468 |
| Descriptor classes | 5,563 | 5,459 |
| Total | 5,839 | 8,679 |

The same per class for the open classes, all three forms:

| Class files, per open class (trait proxy, S5, S4) | After |
|---|---|
| `Intercepted$<n>` (S4) | 3,342 |
| `Proxy$<n>`, trait shape and class shape (S5) | 5,316 |
| `Proxies` | 369 |
| `Module` | 595 |
| Descriptor classes | 5,471 |
| Total | 15,093 |

* The class files grow by 2.8 KB per shape, almost all of it the proxy class. The index grows by the records named
  above.
* An open class with both class forms adds 6.4 KB more: 15.1 KB per class against 8.7 KB for a final class.
* The descriptor classes shrink by 104 bytes per shape. A likely reason is that the JVM method keys of proxyable traits
  (`x b` records in the spec) went with the key tables **[A]**. They are gone from the synthetic module's specs **[V]**.
* The 14.4 budget "generated class file per class" is measured on the synthetic module, which has no proxy shapes. Its
  generated code changed only in the ABI lines and those keys **[V]** (its generated sources compared before and after),
  so the budget was not measured again.
* **The reasons, 11.2's open issue.** They take:
  * 264 bytes in the phase-5 application module (two final classes);
  * 1,100 bytes in the fixture module (6 `x u` and 6 `x v` records);
  * 13,200 bytes in the 100-shape module, where all 200 reasons have the same text, "it is final: no generated class
    can extend it".

  The index's string table would store each text once **[A]**.

**Programs without proxies [V]** (`m6-no-proxy-executables.txt`), executable sizes in bytes:

| Program | Before | After |
|---|---|---|
| Synthetic module, registry dump | 28,000,256 | 28,012,544 |
| Annotation checks | 15,634,432 | 15,634,432 |

* The synthetic program grows by 12,288 bytes (+0.04 %), the annotation checks not at all. The synthetic module's
  generated code changed only as stated above.
* The 12 KB lie within the variation between builds of the same code **[V]**. verify-static of the milestone-6 commit
  built the annotation checks at 15,646,720 bytes, 12,288 more than here (`m6-verify-static.txt`). That commit's
  runtime and generator are those of `cbea661`.
* For phase 5, 11.8 reported 8 KB for the synthetic module.

**First use of a shape [V]** (`m6-size-and-first-use.txt`). 100 shapes, in five fresh JVMs and one native run. The
values are medians over shapes 2 to 100; the HotSpot ranges span the five JVMs. Both sides ran after 10:13, when the C2
slowdown above began. Each JVM lives for well under the three seconds after which that slowdown set in, so it probably
did not affect these values **[A]**.

| | HotSpot before | HotSpot after | Native before | Native after |
|---|---|---|---|---|
| First proxy of a shape | 805 to 969 µs | 97 to 110 µs | 10.6 µs | 2.3 µs |
| Its first call | 44 to 54 µs | 216 to 263 µs | 4.2 µs | 8.5 µs |
| Its second call | 2.3 µs | 2.2 to 2.3 µs | 0.1 µs | 0.1 µs |
| A second proxy of the shape | 17 to 21 µs | 9.8 to 10.4 µs | 0.2 µs | 0.1 µs |
| The first shape: first proxy; its first call | 14.1 to 15.4 ms; 2.3 to 2.8 ms | 1.7 to 1.9 ms; 3.8 to 4.6 ms | 88 µs; 31 µs | 5.4 µs; 50 µs |
| All 100 shapes: proxy and first call | 109 to 126 ms | 40 to 48 ms | 1.64 ms | 1.20 ms |

* On HotSpot, the JDK generated a proxy class at the first proxy of each shape, which took about 0.8 ms. That step is
  gone: the generated class loads in about 0.1 ms.
* The first call now costs more: about 0.24 ms instead of 0.05 ms. This was not profiled **[A]**. Candidates are the
  initialisation of the shape's runtime and of its member table on the first dispatch.
* Proxy and first call together take about a third of the time per shape: 0.33 ms instead of 0.89 ms.
* Registry, factory and descriptors take about as long as before. On HotSpot it was 120 to 129 ms before and 113 to
  127 ms after. In the native image it was 1.76 ms before and 1.60 ms after, one run each.

**Not measured:**

* an AOT cache (13.6), as in 11.8;
* per-call cost or size on Scala.js and Scala Native, which 14.4 does not ask for;
* the 14.4 budgets of the synthetic and the realistic module, which have no proxy shapes;
* where the handler's time goes: nothing was profiled.

**Contradictions to the architecture document [D].** The following describe JDK proxies and should take this section's
numbers in the next revision:

* 11.8, its tables and its allocation paragraph;
* the allocation criterion of section 19 (above);
* 14.4's rows "Proxy overhead" and "Proxy shapes".

The JDK proxy whose handler uses `Method.invoke` can stay the baseline. The benchmarks build it themselves, and it is
no part of the framework.

### 11.7 Closing summary

**What the branch delivers [V].**

* **Generated proxies.** Proxies for traits (milestone 2) and for classes, as S4 and S5 (milestone 3). They run on the
  JVM, in a native image without reachability metadata, on Scala.js and on Scala Native, from the same generated
  sources (milestone 5, 11.5).
* **No JDK proxies.** None, no `java.lang.reflect`, and no reachability metadata, in the API, the runtime or the
  generated code. ABI 4 (milestone 4).
* **Faster and smaller than phase 5's JDK proxies (11.6),** with one exception: three interceptors in a native image.
  With three interceptors on C2 they are as fast as before.
* **The checks pass.**
  * On `cbea661`: verify-static, `jsConformance`, the plugin's scripted tests and both sample builds (11.5).
  * On `a30b49c`, the commit of milestone 6: verify-static and the corpus run (11.8). That commit adds only measurement
    projects that root does not aggregate.

**Against the brief.** The brief's milestones 1 to 6 are done. As the brief demands:

* **No excluded technique.** The branch uses no run-time bytecode generation, Byte Buddy, CGLIB, Javassist, GraalVM
  run-time class loading, `sun.misc.Unsafe` or `java.lang.reflect` invocation, and it proposes no explicit
  `Context[T]`. The forbidden-API scan confirms there is no `java.lang.reflect` **[V]**.
* **Read-only material untouched.** The architecture document, the earlier reports and evidence, `spikes/**` and the
  CDI repository are as they were.
* **Nothing published.** No push and no merge into `master`. `publishLocal` went only into a scratch Ivy home.

Where results contradict the architecture document, the sections above say so rather than working around it:

* 11.3: 7.5, 11.3, ADR-007, and 5.4, 10.1 and ADR-028 on ABI 3;
* 11.4: section 1, N6, 3.1, 11.1, 11.6, 13.7 and ADR-023 on JVM-only proxies;
* 11.5: the Scala.js core's report;
* 11.6: 11.8, section 19 and 14.4;
* section 5, from milestone 1: 11.1, 11.2, 11.3, 11.5, R14 to R16, ADR-023, and RR-26 and ADR-C17 of the CDI draft.

**Decisions for the owner.**

1. **Three decisions taken in milestone 3** (11.2):
   * R138 and R139 are reported only for a class without a trait shape.
   * Every requesting class gets both class forms where it can have them. Their cost is in 11.6: 27.9 KB per class in a
     native image and 6.4 KB per class in class files. A program that creates any delegating proxy of a module
     carries every S5 class of it, used or not. The alternative is to let the request say which form a class needs
     (for CDI, S5 only for normal scopes) **[A]**. That would change the annotation model.
   * Only a public primary constructor is supported.
2. **The reasons in the index.** They currently cost 132 bytes per final requesting class, the same text every time.
   ABI 4 is not released yet, so the index could still store each text once in its string table without another ABI
   version **[A]**.
3. **The allocation criterion of section 19** speaks of "the JDK proxy's own argument array and boxing", and no JDK
   proxy is left. The proposed restatement: nothing beyond the generated override's argument array and boxes. Under it,
   phase 5's verdicts stay as they were (11.6).
4. **Section 19's overhead criterion,** "does not exceed the values of 11.8", is missed in one place: three interceptors
   in a native image (14.0 ns against 12.4 ns). On C2 with three interceptors and a contextual target, 24.4 ± 3.6 ns
   against 22.0 is within the error. Either 11.8 takes the new values, or that path is profiled first.
5. **Proxies and the Scala.js core.** Do proxies join the Scala.js core's support promise before 1.0? They run there now
   (11.4).
6. **The architecture document's next revision** should take over the statements listed above. Until then it describes
   JDK proxies.

**Open issues.**

* **Not profiled:**
  * three interceptors in a native image;
  * the first call of a shape on HotSpot, about 0.24 ms;
  * the 56 bytes per call that trait proxies over `Exotic` still allocate on C2, while class proxies allocate nothing.
* **S5:**
  * private state reached through another instance of the class;
  * described ancestor classes from other modules;
  * placeholders for value-class, opaque-type and `using` parameters. The fixture's S5 classes have none.
* **The inertness check.** The negative check has twelve classes, one per rule of 11.2. A closed rule set, with a
  negative test for each expression form, is not written (section 7).
* **`TrieMap` on Scala Native:** not tried (11.4).
* **Still open from section 7:**
  * RR-19, the report of self-invocations;
  * serialisation of proxies;
  * `js.Object` subclasses;
  * extension methods and `given` members of proxied classes.
* **Not run:**
  * Linux;
  * CI, because nothing is pushed;
  * the CI-only steps with Scala 3.10.1.

### 11.8 Checks of the milestone-6 commit

`a30b49c` was checked from a snapshot worktree at that commit **[V]**:

* **verify-static** (`m6-verify-static.txt`): all 21 steps pass, "failed steps: none". These include the unit tests,
  the golden test, the forbidden-API scan, the conformance in native images, the phase-5 checks with the negative
  check, the link check and `phase5-platforms`.
* **The corpus run** (`m6-corpus-run.txt`), `ap0Corpus/corpusRun`, which verify-static does not include. It was run on
  the commit and, for comparison, on `master` at `04d60c4`. All three JARs give the same diagnostics, code by code, as
  on `master`, and their generated code compiles with 0 errors: PASS. Only the encoded index shrinks, because the JVM
  method keys are gone:

  | JAR | `master` | This branch |
  |---|---|---|
  | scala-library | 2,076,696 bytes | 2,045,978 bytes (−1.5 %) |
  | scala3-compiler | 3,650,290 bytes | 3,597,077 bytes (−1.5 %) |
  | scalatest-core | 1,563,543 bytes | 1,532,351 bytes (−2.0 %) |

  Milestones 2 to 5 had not run the corpus. Their changes to extraction and emission (the shapes' member lists, the
  reasons, the inertness check, the removed keys) are covered by this run.

Not run again, because milestone 6 changed nothing they read: `jsConformance`, the plugin's scripted tests, the sample
builds and the ABI compatibility script (11.3, 11.5).

### 11.9 Second merge of `master`: architecture revision 10

`master` moved again after `aeb6d49`, to `abd3541`: architecture draft 0.9, revision 10 (`9ed18a4`). The commit changes
only `docs/ARCHITECTURE.md` and `docs/architecture-0.9-decisions.md`. Git merged it without a conflict, and no code,
build or script changed, so no check was run again **[V]**.

Revision 10 notes the owner's decision on generated proxies, with D1 to D5, in its status, 11.1, 13.7, N6 and 18. It
says that section 11 describes the JDK proxies as built until this work reports, and that the ADR waits for it. The
contradictions listed in 11.3 to 11.6 therefore still stand, and revision 10 expects them. For example:

* 11.1 still states ADR-023, which allows only `java.lang.reflect.Proxy`;
* the link-check paragraph of 13.7 still says that creating a proxy on Scala.js or Scala Native fails with
  `UnsupportedOperationException`.
