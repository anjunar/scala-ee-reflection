# Phase 6b: performance and native optimisation

| | |
|---|---|
| Date | 2026-12-04 |
| Scope | Session 6b of phase 6 (row "6b" of 18, criteria of 19): every benchmark of 14.4, megamorphic call sites, the JVM registry bootstrap on a quiet machine (open point 7 of 6a-T), the type-document decode on the first `typeInfo` (11.3 point 4 of the phase-4 report); the proxy handler (11.8, decision (4) of 11.7, 8(b) of phase 5); the alternatives of 10.8 and a recommendation for 16.5; build-time initialisation (13.4, CDI RR-14); the native-image notes of 13.2; Q-2, CDI RR-5 and Q-39 |
| Environment | Windows 11 Pro, Intel i7-14700KF (28 logical CPUs), 32 GiB, shared with other sessions; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the static set) |
| Branch | `claude/phase6b-performance-d8816b`, cut from `master` at `a5ecf08` (ABI 4); commits in section 13 |
| Status | **TBD** |

Marks: **[V]** verified in this work, with the evidence file named; **[D]** taken from documentation or an earlier report
of this repository (named); **[A]** assumed. Evidence is in [`evidence/performance/`](evidence/performance/) as `.txt`
files. `docs/ARCHITECTURE.md`, every earlier report and its evidence, `spikes/**` and the other repositories were not
changed. Nothing was merged into `master`; only this branch was pushed. `publishLocal` ran only into a scratch Ivy home.
Every decision below was taken as recommended, by the owner's instruction of 2026-12-03 ("nimm bei jeder Entscheidung
deine eigene Empfehlung und frag nicht nach"); each names the alternative it rejects.

**ABI.** No ABI version changed, no format changed, the SPI is unchanged. The runtime's invocation context (section 3.1)
is internal; the generated code is unchanged.

## 6. The native-image notes of 13.2

Both notes come from GraalVM 25.3.4.1 on Windows itself, not from the framework, the generated code or the Scala
library **[V]** (`native-image-notes.txt`).

**"Binary includes Java deserialization."** The security report of a native image of a Java hello world
(`System.out.println`, no option at all) says it, as do the same program under each option set the repository's builds
use (`--exact-reachability-metadata`, `-H:+ReportExceptionStackTraces`, both, `--verbose`) and a Scala hello world with
the Scala library. The JDK's own reachable code makes it; nothing in the framework serialises. Nothing to change.

**"The build process encountered 2 warnings."** Every build of this GraalVM ends with it, including the Java hello world
without options, and no output shows a warning, neither redirected to files nor on an interactive console. The builder
reports the sum of its own warnings, each printed when it occurs, and a count the driver hands it as the builder option
`-H:DriverWarningsCount` (`ProgressReporter.printWarningsCount` in `lib/svm/builder/svm.jar`). The driver
(`lib/svm/bin/native-image.exe`, `--dry-run --verbose`) passes `-H:DriverWarningsCount=2` for every program and option
set, and still 2 when it really warns: with `NATIVE_IMAGE_DEPRECATED_BUILDER_SANITATION=true` it prints "Warning: The
NATIVE_IMAGE_DEPRECATED_BUILDER_SANITATION environment variable is deprecated …" and passes 2. The two are a constant
of this driver, not warnings of the build; there is no text to show. Nothing to change in the framework.

Proposed correction to 13.2 in section 11.

## 3. The proxy handler

### 3.1 A context form C2 can scalar-replace (decision 8(b) of phase 5)

**Cause.** Before 6b every position of a chain had one context class, `Invocation`, with seven fields; the contexts
after the first referred to the first, which held the attributes. Phase 5 and milestone 6 measured that C2 allocates
these contexts on every call with three interceptors (11.8: 200 bytes per call for a trait proxy over `Exotic`), while
the Graal JIT removes them. The replica `p5.jmh.ContextFormBenchmark` (forms A to D, the runtime's chain outside the
runtime, so that the forms run in one build) shows why **[V]** (`context-forms.txt`): two limits of C2 stop the inlining
of the chain, and a context passed to a call that is not inlined escapes.

* C2 inlines a method at most twice into one inline chain (`MaxRecursiveInlineLevel` = 1). With one context class, each
  interceptor's `proceed` and the shared `next` are the same methods at every position, so the third position is never
  inlined.
* An inline chain is at most 15 calls deep (`MaxInlineLevel`). Each interceptor added three levels (`aroundInvoke`,
  `proceed`, `next`) below the generated override, the handle's `invoke`, `run` and the chain's first call.

Smaller contexts alone (form B, a shared attribute cell; form C, one shared state object and three-field contexts) do
not help: C2 still allocates 72 to 104 bytes per call with two or three interceptors. Raising `MaxInlineLevel` to 40 or
`MaxRecursiveInlineLevel` to 3 did not help forms A to C either.

**Form D, built.** Positions 0, 1 and 2 have context classes of their own, `Invocation0` to `Invocation2`, whose
`proceed` calls the next position's interceptor itself and creates the next position's context; from position 3 on the
generic `InvocationN`. The call's member, target, chain, handle and attributes (created on first use) are one
`InvocationState`; a context holds the state and the arguments. An interceptor now adds two levels and no method of the
runtime occurs twice in the chain of a call (`ProxyRuntime.scala`, the scaladoc of `Invocation`). C2 then
scalar-replaces every context and the state for chains of up to three interceptors of different classes. Three
interceptors of one class still allocate: that class's `aroundInvoke` occurs three times in one inline chain, which
C2's recursion limit forbids whatever the context looks like; CDI's chains are of different classes (its gate, the
interceptors' own classes, decorators).

The API is unchanged: `InvocationContext` is the same trait, `proceed` works from any thread and any number of times,
the attributes are shared by every context of a call (A-15); the phase-5 checks and the runtime's proxy tests pass
unchanged **[V]**.

### 3.2 Three interceptors in a native image (decision (4) of 11.7)

**Profiled [V]** (`call-overhead-closed-worlds.txt`, `native-inlining-traces.txt`). The loop harness of 11.8
(`p5.checks.CallOverhead`) was run the same day on a snapshot of `master` and on this branch, each with two versions
of the harness: the milestone-6 harness, whose only interceptor class is `Pass` (three interceptors are three instances
of it), and this branch's, which adds three more classes `PassA` to `PassC` and the variants "3 distinct". A native
image is a closed world: what the static analysis sees decides which calls are direct and which are inlined, so the
second harness changes the first harness's variants too. Trait proxy over `Exotic`, fixed target, ns per call, median
of five rounds (trial runs without the processor affinity; the final values are in section 2):

| Three interceptors | One interceptor class in the program: `master` | … this branch | Four interceptor classes: `master` | … this branch |
|---|---|---|---|---|
| Native image | 14.04 | 15.04 | 16.78 (3 distinct: 16.03) | 15.92 (15.74 to 16.19) |
| HotSpot, Graal JIT | 5.43 | 5.23 | 12.65 (12.59) | 6.13 (5.88) |
| HotSpot, C2 | 22.43 | 11.01 | 22.29 (22.65) | 12.29 (9.21) |
| S4, native image | 11.79 | 12.88 | 14.60 (14.33) | 14.00 (14.29) |

**What the native image does.** The builder's inlining trace (`-H:+TraceInlining`, one compiler thread) shows the
difference in the program with one interceptor class. With `master`'s single context class, `Pass.aroundInvoke`,
`Invocation.proceed` and one level of the recursive `Invocation.next` are inlined into one another, so two of the
three positions are compiled into one method and the inner position's context is scalar-replaced: two calls out of
line and two contexts of 48 bytes per invocation. With form D, each position's `proceed` inlines the interceptor but
calls the next position's `proceed` out of line ("the reason for not inlining is unspecified"; the analysis does know
the receiver, so the call is direct): three calls out of line and four objects (the state and three contexts), about
1 ns more. With four interceptor classes in the program `aroundInvoke` is a virtual call in both forms, and the two
are equal within the spread. The generated override's call into the handle is inlined in both (section 3.5).

**Decision [D]: no further change; 11.8 takes the new values**, decided as recommended (decision (4) of 11.7). A
program with interceptors of several classes is CDI's case (its gate, the application's interceptors, decorators);
there form D is as fast as before in a native image and two to three times faster on both JITs, and with a single
interceptor class it costs 1 ns in a native image and gains 11 ns on C2. Phase 5's 12.35 ns were measured with JDK
proxies in the one-class program; no form reaches them in the four-class program **[A]** (phase 5's code was not
measured again). Rejected: a context form for the native image alone, which a shared runtime can only select at run
time, so that both forms are in every image and the analysis sees both, for 1 ns in a program with one interceptor
class.

### 3.3 The first use of a shape on HotSpot

**Profiled [V]** (`first-use-split.txt`). `FirstCallMain` of the size harness (100 shapes, medians over shapes 2 to
100) now times the first call in three parts, the trait's metadata class loaded by name first (JVM only), then the
trait descriptor's methods, then the call through the proxy, and runs the program also with JDK 25's AOT cache
(13.6): three cold runs on C2, a training run, three runs that read the cache.

| First use of a shape, µs | HotSpot, Graal JIT (five JVMs) | HotSpot, C2 | C2 with the AOT cache | Native image |
|---|---|---|---|---|
| First proxy | 97 to 100 | 97 to 98 | 7 | 2.1 |
| First call | 224 to 249 | 229 to 232 | 79 to 83 | 8.3 |
| … the trait's metadata class loaded | 66 to 68 | 65 to 67 | 3 | — |
| … its specification decoded, its member descriptors built | 139 to 157 | 141 to 145 | 62 to 63 | 5.9 |
| … the first call through the proxy (member resolved, chain built, call) | 24 | 24 | 13 to 15 | 2.4 |
| All 100 shapes, proxy and first call, ms | 40 to 43 | 41 to 42 | 14.7 to 16.5 | 1.2 |
| Registry, factory and descriptors at start, ms | 116 to 121 | 117 to 124 | 37 to 38 | 1.6 |

The first call pays for the first use of the trait's descriptor (9.3): one generated class loaded, verified and
initialised, its specification decoded and its descriptors built by a decoder that is still being compiled; the call
through the proxy itself is 24 µs. A proxy's first call needs the member's descriptor whatever the program does, since
the interceptor selection receives it (`interceptorsOf(member)`). Phase 5's first call took 44 to 54 µs because its
proxy creation had decoded the trait already (805 to 969 µs per first proxy); first proxy and first call together fell
from 850 to 1,020 µs to about 330 µs. **Decision [D]: no change**, decided as recommended: the cost is the descriptor's
own first use, which an application that uses the descriptor pays anyway, and the AOT cache of 13.6 takes 65 % of it
off. Rejected: decoding a trait's specification when its proxy class is created, which moves the cost to the first
proxy and makes every proxy creation decode, used or not.

### 3.4 The 56 bytes per call of a trait proxy over `Exotic` on C2

A trait proxy over `Exotic` allocates 56 bytes per call on C2 with any number of interceptors, and 0 bytes on the
Graal JIT. The 56 bytes are the generated override's argument array (24 bytes for one element) and two boxes of 16
bytes, the argument's and the result's (`++(x: Int): Int`). They escape because C2 does not inline the generated
dispatcher: `Exotic$$Reflection.invoke` is 457 bytes of bytecode, a `tableswitch` over the trait's 20 members
(`exotic-dispatcher.txt`), and C2 inlines a hot method only up to `FreqInlineSize` (325 bytes on x86-64); a context
handed to it, or an array, escapes. A trait with fewer members has a dispatcher under the limit. Decided as recommended:
**accepted**, the allocation is what criterion (3) of 11.7 allows, "nothing beyond the generated override's argument
array and boxes". Rejected: splitting large dispatchers into methods of a few cases each, which would add a method per
group to every large class's class file against the class-file budget's margin of 102 bytes, for an allocation the
criterion accepts.

### 3.5 The native size of a proxy (open issue 8 of the 6a-P report)

**Cause [V]** (`native-inlining-traces.txt`). The native image's compiler inlines the handle's `invoke` into every
generated override (`RuntimeHandle.invoke`: "worth inlining according to the cost-benefit analysis") whenever the
override's handle field only ever holds one handle class, which the closed-world analysis sees per field. With it, it
inlined everything `invoke` reaches that is not a call of its own: the member's first resolution (`MemberTable.member`
with the `VarHandle` compare-and-set, the registry lookup and the error messages' string building) and the message
building of `ProxyMember.checkTarget`. Every override of every proxy class carried that code, used once per member or
never. Which change of the runtime tips such inlining explains why 6a-P saw the per-class size move by a factor of three
with identical generated code **[D]** (`docs/phase6/proxies-index.md`, section 4).

**Built: the cold paths out of line** (`ProxyRuntime.scala`): the first resolution of a member (`resolve`), the first
evaluation of a chain (`evaluate`), the call with interceptors (`around`), the target-less call (`withoutTarget`) and the
failure of `checkTarget` (`wrongTarget`) are private methods of their own; what stays inline is a field read, a null
check, the target's class check and the call. Behaviour, messages, API, SPI, ABI and generated code are unchanged. Trial
before the 6a-P merge, bytes per proxy in a native image (difference to the descriptor-only image) **[V]**
(`cold-split-trial.txt`, `never-inline-probe.txt`):

| Native size | Before | Cold paths out of line (built) | Handle `invoke` never inlined (probe) |
|---|---|---|---|
| Per trait shape (`Phase5Size`, 1 to 100 shapes) | 14,067 | 8,813 | 4,220 |
| Per class with all three forms (`Phase5SizeClasses`) | 46,214 | 39,388 | 17,170 |
| Fixed part, trait shapes; classes | 163,840; 208,896 | 172,032; 212,992 | 172,032; 188,416 |

Call overhead with the split, ns per call (`p5.checks.CallOverhead`, five rounds): equal on the Graal JIT within the
spread, equal or lower on C2 and in the native image (trait proxy with three interceptors natively 16.43 → 15.58).

**Probe: the handle's `invoke` never inlined.** `-H:NeverInline=…RuntimeHandle.invoke,…InterceptedHandle.invoke`
(through `SCALA_EE_NATIVE_PROBE_OPTIONS`, section 12) gives "one call per override, a stable size" as 6a-P proposed it:
half the size again, for 0.2 to 0.6 ns more per call of a trait proxy and 1.0 to 1.8 ns more for S4, 1.2 ns less for
S5. **Decision [D]: not shipped**, decided as recommended. The option is experimental in GraalVM 25.3 (the builder lists
it under "experimental option(s) unlocked" and needs `-H:+UnlockExperimentalVMOptions`), and the runtime would have to
carry it in a `META-INF/native-image/…/native-image.properties`, which no framework JAR has by design (13.2; phase-5
check 9 verifies that the class path holds no such file). An application may add the option line to its own build; the
guides of 6c can name it with the numbers above and the restriction "experimental, GraalVM-version dependent"
(section 9). Rejected: shipping the option. A generated-code change cannot hide the handle's class from the analysis:
every proxy class declares its own field `$h`, already typed by the SPI interface `ProxyHandle` (`Emitter.scala`), and
the analysis follows the objects stored in each field.

## 4. The alternatives of 10.8, and the experimental features of 16.5

Each alternative was measured by what it would call, without building it (`perf.jmh.AlternativesBenchmark`, and
`classUnchecked` in `perf.jmh.MegamorphicBenchmark`): its gain over the descriptor is the most it can bring **[V]**
(`jmh-alternatives-*.txt`). An unchecked call is the generated dispatcher called with the member's index and a fresh
argument array, once directly and once through a small handle object (`UncheckedHandle`), as an unchecked entry point
of a descriptor would be compiled; the two agree within 0.1 ns. Figures are ns per call and bytes per call
(`gc.alloc.rate.norm`), JMH on HotSpot with the Graal JIT and with C2.

### 4.1 What a descriptor call costs, and the change built

Two things separated `Method.invoke` from the bare dispatcher call: its checks (the target's class, the arity, each
argument's class or null), and the argument array. The checks read the array in a loop at a variable index, and escape
analysis replaces no array that is read at a variable index, so the caller's fresh array was allocated on every call
even where the JIT inlined the descriptor; on C2, whose inlining stops at the descriptor's `invoke` ("already compiled
into a big method", `-XX:+PrintInlining`), also the varargs `ArraySeq` around it. Raising C2's `InlineSmallCode` to
20,000 removed the `ArraySeq` (48 → 32 bytes) but not the array **[V]**.

**Built: `ArgumentChecks.firstFailure` checks up to four arguments without a loop** (`Descriptors.scala`), every index
a constant, the loop kept for five and more. Same checks, same order, same results; `Constructor.newInstance` and
`Method.invoke` share it. No API, SPI, ABI or generated-code change.

| Trial, ns (bytes) per call | Graal JIT, before | Graal JIT, after | C2, before | C2, after | Unchecked, Graal; C2 |
|---|---|---|---|---|---|
| `invoke`, 1 argument | 2.66 (24) | 2.04 (0) | 4.17 (24) | 3.72 (24) | 0.74 (0); 2.10 (24) |
| `invoke`, 4 arguments | 5.54 (32) | 4.43 (0) | 8.28 (48) | 5.78 (32) | 1.67 (0); 3.60 (32) |

What remains between the descriptor and the unchecked call is the checks themselves, 1.3 to 2.8 ns.

### 4.2 The four alternatives

**1. Primitive-specialised entry points (`getInt`, `setLong`, …).** Not built. A `Long` outside the box cache read
through `get` costs 1.12 ns and allocates nothing on both JITs, against 0.33 to 0.41 ns for the direct read: the JIT
inlines `get` and the dispatcher and removes the box the caller unboxes (`getLongBoxed_descriptor`, 0 bytes). A
primitive property costs what a reference property costs (`getInt_descriptor` 1.15 ns, `getRef_descriptor` 1.17 ns in
`BaselineBenchmark`); the difference to the direct read is the descriptor's checks and the dispatcher's `tableswitch`,
which a `getLong` would keep. A specialised entry point can remove only the box, and there is none to remove; it would
cost a second dispatcher per kind in the class file of every class with primitive properties, against the class-file
budget's margin of 102 bytes (14.4). Rejected: specialised entry points in the SPI and the generated code.

**2. Call-site handles derived by macro (7.6).** Not built for 1.0. Their speed is bounded by the direct call and a
constant `MethodHandle`, which are equal (`BaselineBenchmark`: `get` 0.40 against 1.03 to 1.17 ns through the
descriptor, `invoke` with four arguments 0.37 to 0.39 against 4.4 to 5.8 ns). The gain is real for `invoke`, but a
call-site handle needs the static type at the call site, where the caller can call the member itself; a framework that
receives a handle from user code calls `get` or `invoke` on it and gains under 1 ns per `get`. What the macro would add
is a typed, compile-time-checked reference to a member (`Reflection.property[User](_.name)`), an API question, not a
performance one. It needs no ABI or SPI change (the macro returns the registry's descriptor and expands the direct
access at the call site), so it can follow after 1.0 without breaking anything. Rejected: building it in 6b.

**3. Function views (`property.getter: T => V`).** Not built. `property.get` eta-expands to a function of type
`T => V` (`p.get`), and that of a typed view (`typed[W]`, 7.6) to `T => W`; a view allocated on demand is that function,
and calling it costs what `get` costs plus the function's own call (`getter_function` 1.29 to 1.42 ns against
`getRef_descriptor` 1.03 to 1.17 ns). An API method would add a name for what the language already gives. Rejected: a
`getter` member on `Property`.

**4. `invokeUnchecked`.** Not built for 1.0. After 4.1 it would save 1.3 ns (Graal JIT) to 1.6 ns (C2) with one
argument, 2.2 to 2.8 ns with four, 0.5 to 0.6 ns per `get`, and about 3 ns per call at a megamorphic call site (C2,
1 to 64 receiver classes: `classDescriptor` 5.3 to 7.7 ns, `classUnchecked` 2.5 to 4.0 ns). The saving is the
validation itself, and what it validates is what a caller that "validated once" cannot have validated: the target of
each call. Without it a wrong target or argument is a `ClassCastException` from generated code on the JVM and in a
native image, a missing primitive argument silently becomes 0 on every platform (`null.asInstanceOf[Int]`), and on
Scala.js in `fullLinkJS` a wrong argument is not detected at all (13.7). The framework's own hot path already skips the
descriptor: a proxy's terminal call goes straight to the dispatcher (`ProxyMember.call`). An unchecked entry point needs
no ABI or SPI change (it calls the existing dispatcher), so it can be added after 1.0 if a measured caller needs it.
Rejected: building it in 6b.

### 4.3 Recommendation to 6c for 16.5

| Experimental feature (16.5) | Recommendation |
|---|---|
| Registry initialisation at image build time | Keep it in 16.5 as an experimental opt-in: the options of `Ap0.BuildTimeInit`, verified in CI (section 5). It stays experimental because it initialises the Scala library at build time and depends on GraalVM's class-initialisation rules; the guides of 6c document the option line and its restriction (no `scala.util.Random`, thread or open resource reachable from an object initialised at build time) |
| Call-site typed handles derived by macro | Not in 1.0; take it out of 16.5 and out of "planned for phase 6" in 7.6, and list it as a candidate after 1.0 (additive, no ABI change); measured bound in 4.2 |
| `invokeUnchecked` | Not in 1.0; take it out of 16.5 and list it as a candidate after 1.0 (additive, no ABI change); measured gain in 4.2 |
| One registry per class loader on the JVM; opt-in accessors for qualified-private members | No measurement of 6b concerns them; no recommendation |

## 7. Q-2, CDI RR-5 and Q-39

### 7.1 Q-2: the default discovery scope

**Measurement [V]** (`q2-scope.txt`). The realistic module as the budgets measure it (`ap0Realistic`, scope `All`) and
the same sources under `reflectionScope := Annotated` (`ap0RealisticAnnotated`, `GenerateRealistic --annotated`), in
which the framework marks its two root concepts once, as 9.1 expects of a framework: `@reflect` on the annotation class
`Entity` (so `Customer` and `Order` of every package are roots) and on the trait `Repository[T]` (so every
`CustomerRepository` is one, by inheritance, 8.7). The same `real.Main` runs on both.

| Realistic module, 90 packages | `All` | `Annotated` (`@Entity`, `Repository`) |
|---|---|---|
| Described classes | 1,088 | 542 (546 left out, one R122 info) |
| Encoded specifications | 1,508,475 bytes | 941,911 bytes |
| Native executable with metadata | 44,204,032 bytes | 33,820,672 bytes |
| Native executable without metadata | 15,872,000 bytes | 15,867,904 bytes |
| Growth by metadata | 28,332,032 bytes (26,040 per class) | 17,952,768 bytes (33,123 per class) |
| Native registry bootstrap, median of five | 1.91 ms | 1.46 ms |
| JVM registry bootstrap, median of five (loaded machine) | 126 ms | 105 ms |

`Annotated` takes 37 % off the growth (10.4 MB) on this module. What it leaves out is what no entity or repository
signature names: the services, the ledgers with private state (`derives PrivateAccess`), the event hierarchies, the
companions and `Audited`. Its growth per class is higher because the roots are the module's largest classes. `real.Main`
shows the cost to a caller: "Event children None", the sealed `Event` has no descriptor under `Annotated`, while
`Customer` and `Order` work as before.

**Decision [D]: `All` stays the default** (ADR-018), decided as recommended. `Annotated` is the size option for a
framework that knows its roots and marks its annotations once; CDI sets it in its own build already
(`scala-ee-cdi/build.sbt`), and RR-5 (7.2) makes its discovery follow CDI's. Reasons: under `Annotated` a class that no
root reaches has no descriptor, and the caller learns it at run time (`UnknownTypeException`, R122 only as a build
info), which contradicts "the user must not register anything" for the libraries that work on any user class:
scala-ee-property documents `@reflect` on a domain class as needed "only when a module narrows" the scope, and
validation and serialisation libraries have no roots of their own. The saving depends entirely on what the frameworks
mark (37 % here, with two root concepts that reach half the module). Rejected: `Annotated` as the default, which would
make every such library ask its users for annotations; and a third, size-driven default (for example `Annotated` only
for native builds), which would make the JVM and the native image describe different classes.

### 7.2 CDI RR-5: a root-driven scope that follows CDI's discovery

**Built [V]** (`bbfb0e6`, merged as `aa712f4`). Under `reflectionScope := Annotated` the extractor (`Selection`,
`Extractor.select`) now also takes as roots:

1. classes that carry an annotation whose class reaches `@reflect` through a chain of meta-annotations (a user
   stereotype that carries a scope that carries `@reflect`): breadth first, each annotation class visited once, at most
   16 links, written or inherited (8.7) as before;
2. classes that inherit `@reflect` from a base class or trait of any module (a framework's `@reflect trait Extension`
   makes every application `Extension` a root);
3. annotation classes that carry a meta-annotation (CDI's `@Qualifier`, `@InterceptorBinding`, `@Stereotype`, a scope),
   whose members CDI compares structurally; the compiler's own annotations and the directives `@notInherited` and
   `@arrays` do not count (`Selection.ignoredMetaAnnotation`);
4. the admitted classes and traits that make up the proxy shapes a selected class requests (`@proxied`,
   `@proxiedResult`, `@proxiedParameter`, as `proxies` computes them), with their signature closure, so that
   `registry.proxies` finds them described.

Event classes are reached, as before, through the signatures of the roots' observer methods. Scope `All` is unchanged
(its golden files byte-identical). The scripted test `scope-annotated` covers rules 1 to 4 and the negative cases (an
annotation class without meta-annotations, one with only the compiler's own, a class whose annotation's chain ends
without `@reflect`, and one whose chain is a cycle), and checks the registered proxy shapes; a unit test covers the exclusion list. That is RR-5 as the
CDI draft states it (its section 14, E-C1): the stereotyped `OrderService`, the bean types, and the qualifier `Premium`
of its `scoped` run are the cases of rules 1, 4 and 3. What CDI marks with `@reflect` (its scopes, `Extension`) is
CDI's part.

### 7.3 Q-39: a parallel first read of the generated sources

**Built and always on [V]** (`49a708f`). After the generator has written the module's sources and resources, the sbt
plugin reads every file modified since the generator started in parallel and discards the bytes
(`FirstRead.warm`); `managedSources`, which stamps every generated file by content one after the other, then reads
files that the scanner has already seen. An edit that rewrites one file reads one file. On a machine without on-access
scanning the read hits the page cache and costs next to nothing, so it needs no setting. TBD: clean-build figures of the
final measurement (section 8).

**Decision [D]: always on**, decided as recommended. Rejected: a setting to switch it off, which would only add an
option for a read that costs milliseconds where the scan is absent; and leaving it out, which leaves about 4 s of a
clean build of 1,000 classes on Windows machines with on-access scanning, as the question measured.

## 5. Build-time initialisation (13.4, CDI RR-14)

**Limited to the framework and the generated classes: not possible [V]** (`build-time-init.txt`). With
`--initialize-at-build-time=com.anjunar.scalaee.reflection` (the API, the runtime and the generated `Module` classes,
which live in `com.anjunar.scalaee.reflection.generated`), the image builder runs `ProviderHolder`'s initialiser, so the
registry is assembled while the image is built, and then rejects the image: "An object of type
'scala.collection.immutable.Vector1' was found in the image heap … marked for initialization at image run time", reached
from the registry's module list. The registry is made of Scala collections, and GraalVM keeps the Scala library's
classes for run-time initialisation unless told otherwise; no option limited to the framework's packages can change
that.

**With the Scala library: it works [V].** `--initialize-at-build-time=com.anjunar.scalaee.reflection,scala` builds and
runs every program tried, with its lines unchanged: the start-up harness at 100 and 1,000 classes and the realistic
module, whose main reads private state through `derives PrivateAccess`, sealed children and annotation values. The
registry is then assembled once, in the image builder, from the modules on the image's class path, as `Discovery`
would find them at run time (dynamic class loading is unsupported anyway, 16.6).

| Native image, median of five cold processes | 100 classes | 1,000 classes | Realistic module (1,088) |
|---|---|---|---|
| Registry bootstrap, run-time initialisation | 0.97 ms | 1.49 ms | 1.93 ms |
| … initialised at build time | 0 | 0 | 0 |
| First descriptor, run-time initialisation | 1.05 ms | 1.56 ms | 2.17 ms |
| … initialised at build time | 0.14 ms | 0.14 ms | 0.32 ms |
| Executable, run-time initialisation | 15,745,024 bytes | 18,124,800 bytes | 44,187,648 bytes |
| … initialised at build time | 15,286,272 bytes (−459 KB) | 18,264,064 bytes (+139 KB) | 43,106,304 bytes (−1,081 KB) |

The first descriptor still decodes its class specification on first use (9.3); only the bootstrap moves into the
build. The executable loses the bootstrap's code (discovery, the index decoder: −0.3 MiB of code area at 100 classes)
and gains the decoded registry in the image heap instead of the encoded index, about 660 bytes per class on the
start-up harness, whose classes have few members; on the realistic module the loss outweighs the gain.

**Decision [D]: an opt-in of the application, verified in CI; not the default**, decided as recommended. Built:
`Ap0.BuildTimeInit`, the option line, and `ap0Native/nativeCompareBuildTimeInit`, the conformance main in an image
built with it, its lines compared with the JVM's, a step of CI's `checks` job **[V]** (`build-time-init-conformance.txt`);
the start-up harness and the realistic measurement build a fourth image with the options given in
`SCALA_EE_STARTUP_BUILD_TIME_INIT` and `SCALA_EE_MEASURE_BUILD_TIME_INIT`. No runtime change was needed. Reasons: the gain
is the bootstrap, 1 to 2 ms of a native start of about 30 ms at these sizes, and the image is not larger; but the
options initialise the whole Scala library at build time, which is the application's decision, not the framework's:
GraalVM rejects an image in which a build-time-initialised object holds a `java.util.Random` (`scala.util.Random`), a
thread or an open resource, and an application object reached from them would need its own run-time initialisation.
CDI's container bootstrap at build time (RR-14, CDI phase C5) builds on exactly this: its own state is Scala collections
too, and it needs the registry in the image heap first. Rejected: the default, through a `native-image.properties` in
the runtime JAR, which would impose build-time initialisation of the Scala library on every image; a list of the
individual Scala classes the registry holds, which depends on the module (`Vector1` to `Vector6`, the map sizes) and
breaks silently with a new Scala library; and removal, which would leave RR-14 without its foundation for no saving.
