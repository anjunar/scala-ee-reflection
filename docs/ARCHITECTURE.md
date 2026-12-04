# Scala EE Reflection — Architecture Document

| | |
|---|---|
| Status | Draft 0.9, revision 11: the design with the generated proxies (ADR-029, superseding ADR-023) and phase 4 in milestones 1 to 4, on the evidence of the phase-1, phase-1b, phase-2, phase-3, phase-4, phase-5, generated-proxies, Scala.js-core and AP0-R reports (E-24 to E-31, E-34, E-37, E-40, E-42, E-45, E-48, E-50, E-51) and the CI runs (E-32, E-33, E-35, E-36, E-38, E-41, E-43, E-44, E-46, E-47, E-49, E-52), with the owner's decisions of 2026-12-02 on Q-14 and Q-21 to Q-34 applied (ADR-028; 14.4; phase 1b; 16.4), the final names of Q-1 with the decision on Q-35 that followed from them (E-39), the decisions on P1 to P8 of phase 2 and on Q-3, Q-13, Q-17 and Q-18, the nine decisions of 2026-12-03 on phase 5, the decision on Q-P11 of the Scala EE Property Framework (N6) and on P1 to P7 of the Scala.js core, the owner's decision of 2026-12-03 on generated proxies for traits and classes with D1 to D5, and the decisions taken on 2026-12-03 under the owner's standing instruction on the open points of the generated proxies, P1 to P7 of phase 4 with Q-7 and Q-8, Q-44, Q-45 and the cut of phase 6 (16.4, 18). The first CI run with the generated proxies and phase 4, run 47146317219 on `master` at `5345ed4`, is green in all eleven jobs (E-52, addendum). The first green CI run with the job `scalajs-core` is on `04d60c4` (E-49). The decisions are listed in `docs/architecture-0.9-decisions.md` (changes: Appendix C) |
| Project | Scala EE Reflection; directory and build name `scala-ee-reflection`, root package `com.anjunar.scalaee.reflection`. It was called Anjunar Reflection until 2026-12-01: the brief, the AP0 reports and the spikes use that name. |
| Date | 2026-12-03 |
| Responds to | *Anjunar Reflection – Architecture & Implementation Specification* (the brief) |
| Scope | Architecture, AP0 proof of concept, state of the work (18.1), phased roadmap with acceptance criteria |
| Not in scope | CDI, ORM, REST or any other downstream framework |

## How to read this document

Every non-trivial statement carries one of the following markers. Sections 16.2 to 16.6 collect them in registers.

| Marker | Meaning |
|---|---|
| **[V]** | Verified capability. Evidence is listed in Appendix A: `E-x (exp)` is a local experiment run on 2026-12-01, `E-x (src)` is a reading of primary source code, `E-x (doc)` is official documentation or release notes, `E-x (poc)` is a proof-of-concept, spike or phase report in `docs/`, `E-x (rec)` is a recorded decision of the project owner, `E-x (ci)` is a run of the project's CI workflow. Experiments and reports ran on Windows; only the CI runs also cover Linux (E-32, E-33). |
| **[D]** | Architectural decision, recorded as an ADR in section 15. |
| **[A]** | Assumption: plausible and designed for, but not yet verified. Each one names the phase that must verify it. |
| **[Q-n]** | Open question n of 16.4: it needs a decision or more information. |
| **[E]** | Experimental feature: may ship behind a setting and may be removed. |
| **[U]** | Explicitly unsupported. The build or the API reports it; it never yields silent wrong behaviour. |

Organisation `com.anjunar`, root package `com.anjunar.scalaee.reflection`, artifacts `scala-ee-reflection-api`, `scala-ee-reflection-runtime` and `scala-ee-reflection-compiler`; the sbt plugin `sbt-scala-ee-reflection`, its own module since phase 3 (Q-1, decided 2026-12-02; rename: `docs/rename-q1.md`). Until that rename the packages were `anjunar.reflection` and the artifacts `reflection-api`, `reflection-runtime` and `reflection-compiler`: the reports, evidence directories and spikes of earlier days use those names.

## Contents

1. [Executive summary](#1-executive-summary)
2. [Architectural goals and non-goals](#2-architectural-goals-and-non-goals)
3. [Technology evaluation](#3-technology-evaluation)
4. [Recommended technical approach](#4-recommended-technical-approach)
5. [Module architecture](#5-module-architecture)
6. [Canonical type system](#6-canonical-type-system)
7. [Public API design](#7-public-api-design)
8. [Annotation model](#8-annotation-model)
9. [Discovery and registry architecture](#9-discovery-and-registry-architecture)
10. [Invocation infrastructure](#10-invocation-infrastructure)
11. [Proxy and interception architecture](#11-proxy-and-interception-architecture)
12. [Build integration](#12-build-integration)
13. [Native Image and platform compatibility](#13-native-image-and-platform-compatibility)
14. [Testing and benchmarking strategy](#14-testing-and-benchmarking-strategy)
15. [Architectural decision records](#15-architectural-decision-records)
16. [Technical risks and limitations](#16-technical-risks-and-limitations)
17. [AP0 — proof-of-concept specification](#17-ap0--proof-of-concept-specification)
18. [Phased implementation roadmap](#18-phased-implementation-roadmap), with the state of the work (18.1) and the cut of phase 6
19. [Acceptance criteria per phase](#19-acceptance-criteria-per-phase)

Appendices: [A — Evidence](#appendix-a--evidence), [B — Sources](#appendix-b--sources), [C — Change log](#appendix-c--change-log)

---

## 1. Executive summary

Scala EE Reflection replaces run-time reflection for Scala 3 with metadata and accessors that are produced during the build and linked statically. At run time an application sees an immutable `ClassRegistry` and descriptors whose operations are ordinary method calls into generated code. The same artifacts run unchanged on HotSpot and in a GraalVM native image: application code is never invoked reflectively, nothing is scanned, and the framework generates no code at run time.

**Status.** The proof of concept AP0 and the proxy proof of concept AP0-P are complete (17.10). Phase 1 is complete on the JVM and in a native image, on Windows and in CI on Linux (18.1, E-34, E-36): ABI 2 with encoded specifications (ADR-024), the SPI settled for every platform and frozen (E-29, ADR-028), one execution backend (ADR-026), effective annotations (ADR-025), opt-in private access (ADR-027), the member categories of 7.4, and a corpus run over three large libraries. Phase 1b is done on Windows (18.1, E-37): the API members phase 1 left out, a realistic second measuring module, and the static checks with Scala 3.10.1 after one fix in the generator. With the class-file and clean-build budgets re-based and the native budget stated per described member on the metadata alone (decisions on Q-21, Q-22, Q-34), every budget of 14.4 is met; the metadata costs 385 bytes per member on the synthetic module and 408 on the realistic one, against 450. The final names of Q-1 put the class file per generated class 5 bytes over its budget, and compiling generated code without generic signatures brought it to 4,398 bytes, 102 under (Q-35, E-39). Phase 2 is done on Windows, with Scala 3.9.0 and 3.10.1 (18.1, E-40): the annotation model of section 8, with sites, targets, every argument form of 8.6, known defaults, meta-annotations, `metaAnnotatedWith`, annotations of type parameters and the `@reflect` checks, and Java classes, interfaces, enums and records as described types (7.4), without a change to the generated-code SPI, the ABI or the format version; its size and bootstrap budgets are met, its edit cycle could not be judged on a loaded machine (14.4). CI passes on Linux and Windows with every check and scenario of phase 1 and phase 1b, and with the static checks on Scala 3.10.1 on Linux (E-36, E-38). The first CI run of the phase-2 workflow, on `master` at `7a682cf`, did not pass: its checks, scenarios and `scala-next` job passed on Linux and Windows, phase-2 steps included, but the corpus run failed, because twelve generated sources of the Scala standard library no longer compiled (14.2). A fix of phase 2 generates a typed instance only where the generated call selects the constructor the occurrence calls (8.2); with it every CI job passes on `master` at `e1b6f6c`, the corpus run included (14.2, E-41). Phase 3 is done on Windows (18.1, E-42): the published plugin `sbt-scala-ee-reflection` with eight scripted tests and a sample build; the generated output stored as one archive instead of sbt's synchronous cache write; build manifests with hashes of copied annotations; the module list of linked programs and a link check on Scala.js and Scala Native; every scenario of 14.3, scenario 9 with a defined behaviour; adoption, three levels, scopes and `reflectionReport`; `exportJars := false`, publishing, a second cache store and BSP. A follow-up of phase 3 built the run-time duplicate rules of 9.6 and the decisions on Q-17 (an unreadable TASTy file of the module fails `compile`) and Q-18 (no `$$Reflection` TASTy in the JAR, 37 % less for the synthetic module) (E-42, section 16). The first CI run with the jobs of phase 3, on `master` at `72d36b5`, passed every job and step but the sample step of `plugin`, which failed in its script on both systems and was fixed in the follow-up: every check and scenario, the corpus, the plugin's scripted tests, the link check, and generated sources and resources identical on Linux and Windows (14.2, E-43). With the follow-up every job passes on `master` at `cf90778`, the sample step and the duplicate checks of 9.6 included (E-44). Phase 5 is done on Windows (E-45): the proxy runtime and interception API on ABI 3, with JDK proxies and their call sites in a JVM-only `ProxyModule` class, since superseded (below); generated key tables, shape requests, call sites and native-image registration; AP0-P's checks and four new ones on the JVM and in native images built with exact reachability metadata only; R130 to R135; the proxy runtime kept off Scala.js and Scala Native. The owner's nine decisions on it of 2026-12-03 are applied: its follow-up built `@proxiedResult`, `@proxiedParameter` and `@proxied(optional = true)`, and decision 2 was re-decided, so a value-class result under a shared generic key stays not proxyable (11.3). On 2026-12-03 the owner also decided that Scala EE Reflection supports Scala.js for its core before 1.0, then with proxies JVM-only, and Scala Native published without a support promise (N6, 13.7); the work package "Scala.js core" did it before phase 4 (13.7, 18, E-48): the Scala.js and Scala Native rows published, the plugin on Scala.js projects with `samples/hello-js`, seven conformance suites on Node.js identical to the JVM but for seven pinned lines, property-shaped members, 4,507 bytes per class with `fullLinkJS` (237 with gzip), and a CI job; `@static` fields are not readable on Scala.js, because of a Scala 3 defect. The owner also decided on 2026-12-03 that generated proxies for traits and classes, on every platform, replace the JDK proxies (ADR-029, superseding ADR-023). They are done on Windows (section 11, E-50): trait proxies, intercepted subclasses (S4) and delegating class proxies after a build-time inertness check (S5), written as Scala source with a `ProxyModule` per module; no `java.lang.reflect`, key table or reachability metadata; ABI 4; the phase-5 suite on the JVM, in a native image, on Node.js and natively; trait proxies 20 to 30 % faster than the JDK proxies on the Graal JIT, three interceptors in a native image 1.7 ns slower (11.8). Phase 4 is done on Windows in milestones 1 to 4 (E-51): the conformance algebra, without disagreement against the compiler on 52,900 type pairs; `TypeToken` for every form of 6.3; the module's type document; `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates` and `unify`; signature skeletons behind an option; every budget of 14.4 met after a fix of the runtime's collection types. Its milestone 6 moved into phase 6, its milestone 5 after 1.0 as library descriptors. Both are merged into `master`, and the first CI run with them, on `master` at `5345ed4`, is green in all eleven jobs on Linux and Windows, their new steps and Scala 3.10.1 included (14.2, E-52). Under the owner's standing instruction of 2026-12-03 the open points of both were decided and phase 6 was cut into 6a-T, 6a-P, 6a-X, 6b and 6c (16.4, 18). The first CI run with the job `scalajs-core`, on `master` at `04d60c4`, is green in all eleven jobs (14.2, E-49). The first CI run with the follow-up of phase 5, on `master` at `90d9d9c`, is green in all ten jobs (14.2, E-47). The first CI run with phase 5's steps, on `master` at `f40e476`, passed all ten jobs, the proxy checks and native images on Linux and Windows and with Scala 3.10.1 included (14.2, E-46). Decisions the reports propose and the owner has not yet taken are open questions (16.4).

**Architecture: a generator-centric hybrid.**

1. **Analyse after compilation, with the compiler's own TASTy Inspector.** A build-time generator reads the module's `.tasty` files through `scala3-tasty-inspector` and the stable `scala.quoted.Quotes` API, on the Scala version of the module it processes. This gives the real compiler's view of types, base types, members and annotations, with no dependency on compiler internals and no lag behind new Scala releases. `Quotes` supplied everything AP0 needed **[V]** (E-1 to E-6, E-21).
2. **One canonical model, one codec.** The generator and the runtime share one immutable specification model and one text codec for it; the `TypeToken` macro shares the type conversion **[D]**.
3. **Generate little code, compile it in a second incremental pass.** For each described class the generator emits one small Scala class: indexed dispatch methods as code, the specification as encoded string constants. The normal compiler type-checks the dispatch code, so language accessibility is enforced by the compiler rather than re-implemented **[D]** ADR-003, ADR-024.
4. **Application code never references generated code.** Generated modules are found through `java.util.ServiceLoader` behind an internal seam that can use a generated module list on platforms without it; lookups go through the registry. This removes the cyclic compilation problem by construction **[D]**. It works for generated Scala modules in a native image built with exact reachability metadata and no configuration files **[V]** (E-21).
5. **Indexed dispatch instead of one lambda per member.** Each described class gets one generated class with `construct`, `get`, `set`, `invoke` and the other entry points of 10.1, on `AnyRef` targets, that switch on a member index; the shape is frozen, one ABI version per generator release **[D]** ADR-028. Generated code contains no `invokedynamic` at all **[D]**; a bytecode scan enforces it **[V]** (E-21). Through the public API a call costs a few nanoseconds above the direct call (14.4).
6. **Macros only where call-site knowledge is needed.** `TypeToken[T]` is derived by an inline macro so that `Reflection.of[User]` and `registry.subtypesOf[Repository[?]]` capture full static types **[D]**.
7. **Generated proxies, one mechanism on every platform.** Contextual references and interception use proxy classes the generator writes as Scala source: trait proxies over a bean's traits, an intercepted subclass that is the bean instance (S4), and a delegating class proxy for classes whose construction is proven inert (S5). Application methods are called through the generated dispatcher or the class's own `super` implementation; no `java.lang.reflect`, no reachability metadata **[D]** ADR-029, built on the JVM, in a native image, on Scala.js and on Scala Native **[V]** (E-50). It superseded the JDK interface proxies of ADR-023 on 2026-12-03.
8. **Scala annotations only.** Framework annotations are Scala classes extending `StaticAnnotation`, read completely from TASTy. Java annotations are not part of the model **[D]** ADR-022. Annotations are inherited across classes, traits, override chains and parameters, with provenance **[D]** ADR-025.
9. **Private state only by the class author's opt-in.** `derives PrivateAccess` expands an accessor in the companion object, which the generated class delegates to; no reflection is involved **[D]** ADR-027, **[V]** (E-30, E-31).
10. **One execution backend.** Generated dispatchers are the only way application code is executed; Java reflection is not offered as an alternative **[D]** ADR-026.

**Rejected as the backbone:** a compiler plugin (unstable internal API, per-compiler-version artifacts, hand-built typed trees), macro-only derivation (no whole-module discovery, expansion at every use site), and pure bytecode analysis (Scala types are lost after erasure). Bytecode analysis is not used at all: its only purpose would have been details of Java annotations that the Scala front-end skips (E-8), and Java annotations are not part of the model (ADR-022).

**The bets and their outcome**

| Bet | Outcome |
|---|---|
| TASTy Inspector exposes everything the model needs for Scala classes | **[V]** (E-21): the generated metadata was byte-identical to a hand-written oracle. Three properties of typed trees had to be handled (6.6, 8.6). |
| `ServiceLoader` bootstrap works in a native image without metadata files | **[V]** for generated Scala modules (E-19, E-21). A runtime without any module needs an anchor provider (13.2). |
| Generated Scala compiles and runs identically on JVM and native image | **[V]** (E-21): ten checks, identical result lines |
| A second sbt configuration integrates with sbt 2.x caching and packaging | **[V]** (E-20, E-21), with one correction: the class directory entry carries its Zinc analysis (12.1). Published as the plugin `sbt-scala-ee-reflection`, with its output stored as one archive, `exportJars := false`, publishing, a second cache store and BSP tested (E-42) |
| Incremental builds stay correct without custom dependency tracking | **[V]** for 23 of 24 scenario steps (E-21). The exception is a gap in Zinc's tracking of annotation classes (R20). |
| Proxies combined with the generated dispatcher behave identically on every platform, without hand-written metadata | **[V]** first for JDK proxies on the JVM and in a native image (E-22: eleven checks; E-45: 14 checks with generated key tables, call sites and registrations on ABI 3). Since ADR-029 for generated proxies on ABI 4 (E-50): 20 checks identical on the JVM and in a native image without any metadata, 19 with check 12 skipped on Scala.js and Scala Native |
| Generated code is cheap enough to build and to ship | **Not met by the AP0 layout** (E-21): the second pass cost about seven times plain compilation, and metadata added about 41 KB of native executable per described class. **Met by ABI 2** (E-24, E-34): the second pass costs about 1.3 times plain compilation, and the metadata alone adds 385 bytes of native executable per described member on the synthetic module and 408 on the realistic one (E-37); every budget of 14.4 is met with the class-file budget re-based on 4.5 KB, the clean-build budget on the generator's own time and the native budget on the metadata per member; after the rename of Q-1 the class file is kept under its budget by compiling generated code without generic signatures (Q-35, E-39). The application code the dispatchers make reachable is the larger part of native growth and is left to scope (Q-2). |
| The generator handles real libraries | **[V]** (E-34): scala-library, scala3-compiler and scalatest-core, 4,710 classes, generated code compiles; members outside the subset are reported |
| The design does not preclude Scala.js and Scala Native (N6) | **[V]** (E-26, E-29, E-42, E-45, E-48, E-50): the generated code runs unchanged on both; the discovery seam, the module list and a link check exist; since the generated proxies, proxies run on both too. Since 2026-12-03 the Scala.js core, proxies included, is supported before 1.0 (N6, 18) |

**Largest risks:** native executable size with scope `All`, three quarters of it application code the dispatchers make reachable on the realistic module, which only scope reduces (R7, Q-2); the 102-byte margin of the class-file budget (14.4, Q-35); build time of the second pass and of sbt's caching (R1); stale TASTy after changes to annotation classes (R20); the breadth of Scala signatures the source renderer must handle (R2); the soundness of the inertness rule behind delegating class proxies and the limits of generated proxies (`val` members, R14, R15, R26); the strategic position of GraalVM Native Image (R6).

**Next step:** 6a-T, 6a-P and 6a-X in parallel, then 6b, then 6c and 1.0 (18, 19), each phase report measuring the native budget per member on both measuring modules with the processor affinity of 14.4. What remains of phase 1 is distributed over them: the Scala Next release for the incremental scenarios and the ABI run (6a-X), the `null` check for value-class parameters (6a-T), megamorphic call sites (6b).

---

## 2. Architectural goals and non-goals

### 2.1 Goals

| Id | Goal |
|---|---|
| G1 | **Scala-first API**: `Option`, immutable collections, enums, contextual abstractions, no nulls, no checked-exception wrappers. |
| G2 | **Closed world**: every type the runtime can resolve was registered at build time. |
| G3 | **No reflective invocation, no custom code generation at run time**: application code is reached through generated dispatchers; `java.lang.reflect` is not used at all outside compile-time-only code (since ABI 4, ADR-029; until then only at the JDK proxy boundary); no class path is scanned. Precise definition in ADR-007. |
| G4 | **One canonical type model** shared by build time, run time and all downstream frameworks. |
| G5 | **Zero configuration for application developers**: enabling the build plugin is sufficient. |
| G6 | **Identical behaviour on JVM and native image**, demonstrated by one executable conformance suite that runs on both. |
| G7 | **Deterministic, incremental, multi-module builds.** |
| G8 | **Honest capability reporting**: anything unsupported produces a build diagnostic or an explicit capability flag, never silently wrong metadata. |
| G9 | **Domain neutrality**: no CDI, persistence, transaction or web semantics. |
| G10 | **Minimal dependencies**: the runtime depends on the Scala standard library only. |
| G11 | **Use the platform, build only what is missing**: mechanisms the Java platform provides (`ServiceLoader`) are used as they are; Reflection builds only what they lack (metadata, dispatchers, proxies). JDK interface proxies were such a mechanism until 2026-12-03; they exist on two of the four platforms, so Reflection generates its proxies instead (ADR-029). Where a simple, explicit Scala abstraction replaces a complex mechanism without giving up established Jakarta EE ergonomics, it is preferred. |

### 2.2 Non-goals

| Id | Non-goal |
|---|---|
| N1 | A run-time Scala type checker (implicit resolution, match-type reduction, static overload resolution, GADT reasoning). |
| N2 | Reflection over classes unknown at build time, dynamic class loading, hot redeployment. |
| N3 | Access to private state without an opt-in by the class author. |
| N4 | Local classes, anonymous classes and lambdas. |
| N5 | Bytecode generation at build or run time: Byte Buddy, CGLIB, Javassist, GraalVM's experimental run-time class loading, `sun.misc.Unsafe`, and proxy classes generated at run time (ADR-029). Revised on 2026-12-03; it read before: "Custom proxy or bytecode generation at build or run time: generated subclass or delegation proxies, Byte Buddy, CGLIB, Javassist, GraalVM's experimental run-time class loading (ADR-023)." Generated Scala proxy classes are no longer a non-goal; they are the proxy mechanism (11.1). |
| N6 | Scala 2 and Scala 3.3 LTS. A support promise for Scala Native before 1.0: its artifacts are published and linked in CI, without such a promise. Not a non-goal any more: Scala.js for the core, which is supported before 1.0: the registry, descriptors, members, annotations, the plugin for Scala.js projects and the module list (decided by the owner on 2026-12-03, Q-P11 of the Scala EE Property Framework; done, E-48; 13.7, 18), and since the decision of 2026-12-03 on point 5 of E-50 the generated proxies (11.1; a Java interface in a shape stays JVM and native image only). Revised twice on 2026-12-03: revision 10 still kept "JDK proxies on Scala.js and Scala Native: proxies stay JVM-only until the generated proxies being built replace them" as a non-goal, which the generated proxies retired (E-50); before revision 9 it read: "Scala.js and Scala Native in version 1.0: they are goals after 1.0 (decided 2026-12-01), for the core of the API without JDK proxies." The design rule stands: no JVM-only API in `scala-ee-reflection-api`, the runtime core or generated code without a platform seam (`docs/platforms/spike.md`, E-26; 13.7). |
| N7 | Build tools other than sbt in version 1.0. The generator itself is build-tool neutral. |
| N8 | Replacing `scala.deriving.Mirror` or type-class derivation. They remain the better tool for statically known product and sum types. |
| N9 | Mutation of metadata at run time. |
| N10 | Jakarta EE API compatibility. The platform adopts Jakarta EE concepts and ergonomics, not its API or all of its mechanisms. |
| N11 | Java annotations as a metadata source. Only Scala annotations are part of the model; classes written in Java cannot carry framework annotations (ADR-022). |

### 2.3 The brief's assumptions, challenged

| Assumption in the brief | Assessment | Consequence |
|---|---|---|
| "Zero Runtime Reflection" | Too absolute. A literal reading would forbid `getClass`, class literals and `ServiceLoader` (and, until ADR-029, the JDK proxies). What matters is that application code is never invoked reflectively and nothing is scanned. | Replaced by precise guarantees: G3 and ADR-007. |
| "Zero Runtime Code Generation" | Holds for the framework itself. On HotSpot the JDK spins classes for lambdas in framework code; the JDK proxies of phase 5 were spun the same way (E-18), and the generated proxies of ADR-029 are ordinary classes of the module (E-50). | Scoped to "no custom code generation". Generated code contains no `invokedynamic`, so it causes no class spinning either (ADR-006). |
| Generated accessors are faster than reflection (implied by section 12 of the brief) | Not assumed. Core reflection has been implemented on method handles since JDK 18 (JEP 416) and is fast once warm. Measured since: through the public API generated dispatchers are 2.3 to 3.0 times as fast as cached core reflection with the same validation on HotSpot, and 1.8 to 2.0 times in a native image (E-29). | The case for this design rests on native-image compatibility, start-up, portability and Scala type fidelity. Invocation speed is measured (14.4), not promised. |
| "Automatic discovery" of all application classes | Every described class and member becomes reachable for the native-image analysis, which defeats dead-code elimination for those classes. | Discovery scope is a policy (9.1). A described class costs 12.0 KB of native executable on the synthetic module and 26.3 KB on the realistic module, two thirds to three quarters of it application code made reachable; the metadata alone costs about 400 bytes per member (14.4, E-24, E-37); the default is decided in phase 6 **[Q-2]**. |
| "Native First" | A strategic dependency on GraalVM, whose relationship to the Java SE product line changed in 2025 (E-16). | The properties this design needs (closed world, no reflection, no run-time class generation) help HotSpot with an AOT cache equally. Both targets are tested (13.6). |
| "One Shared Type System" covering the full list in section 5 of the brief | Achievable for *representation*. Not achievable for full *semantics* without re-implementing the compiler. | Structure is always complete. The type algebra is a documented subset with three-valued answers (6.8). |
| API "inspired by Java Reflection" | The concepts transfer. Several mechanisms should not: `setAccessible`, `InvocationTargetException`, `Class.forName`, `null` results, arrays in signatures. | Section 7. |
| Proxies for CDI contextual references (brief, section 10) | Kept transparent, through generated proxies: over a bean's traits, which also serves final classes and case classes, or over the class itself where its construction is proven inert (S5). A class whose body uses its dependencies needs a trait to be client-proxied. | ADR-029, superseding ADR-023, which had superseded ADR-021; section 11. |
| Proxies for ORM lazy loading (brief, section 10) | Not a Reflection case: entities rarely expose traits, and the async-first persistence layer plans explicit references. | Section 11.1. |
| Proxies generated at build time | Confirmed, as Scala source on every platform: trait proxies, intercepted subclasses (S4) and delegating class proxies (S5). From 2026-12-01 to 2026-12-03 the design replaced them with JDK proxies (ADR-023); the owner reversed that for one mechanism on every platform. | ADR-029; support matrix 11.5. |
| Scala and Java annotations handled uniformly | Costly and unnecessary. The compiler front-end does not expose Java annotation default values or Java parameter annotations **[V]** (E-4, E-8), so Java annotations would need a class-file reader and generated annotation-interface implementations. With no Jakarta API compatibility (N10) nothing requires them. | Scala annotations only (ADR-022). |
| The proposed pipeline (brief, section 11) | Confirmed, with one added rule: application code never references generated code. | Sections 4 and 12. |
| The proposed module structure (brief, section 4) | Confirmed. The api/runtime split is kept; the runtime is bound through a provider interface. | Section 5. |
| tasty-query as the TASTy front-end | Viable and well maintained (E-14), not chosen as primary. | 3.3, ADR-002. |
| Compiler plugin | Rejected as backbone. | 3.2, ADR-001. |
| "Java 25 or newer" | Accepted as platform baseline. The reflection runtime itself uses nothing newer than Java 17 APIs. | ADR-015. |

---

## 3. Technology evaluation

### 3.1 Toolchain baseline

Versions were researched on 2026-12-01 (E-11 to E-14, E-17).

| Component | Version | Role in this project | Marker |
|---|---|---|---|
| Scala 3 LTS | 3.9.0 (2026-09-03), maintained for at least three years | Minimum supported version. `scala-ee-reflection-api` and `scala-ee-reflection-runtime` are compiled with it, so that 3.9.x and every later Scala Next release can consume them. | **[D]** ADR-015 |
| Scala 3 Next | 3.10.1 (2026-11-11) | Second CI axis. | **[D]** |
| Scala 3.3 LTS | 3.3.9, maintained until about September 2027 | Not supported: artifacts built with 3.9 cannot be consumed by 3.3 projects, and 3.3 predates the Scala-3-compiled standard library. | **[U]** |
| JDK | 25 LTS (local: 25.0.4.1). Scala supports JDK 25 from 3.7.1 and 3.3.6. | Platform baseline. Scala 3.8 and later require JDK 17 or newer in any case. | **[D]** ADR-015 |
| GraalVM | 25.x: 25.0 is the LTS line; from 25.1 on, monthly "innovation" releases, all based on JDK 25. Local: Oracle GraalVM 25.3.4.1. | Native target. CI builds against the LTS line and the newest innovation release. | **[D]** |
| sbt | 2.1.x (newest and local launcher 2.1.2). Build definitions and plugins are Scala 3; 2.1 uses Scala 3.9 LTS in the metabuild; minimum JDK 17. | Primary build tool and plugin target. | **[D]** ADR-015 |
| sbt 1.x | 1.13.1 | Optional later, by cross-building the plugin with `sbt2-compat`. | **[Q-3]** |
| `scala3-tasty-inspector` | Same version as the project's `scalaVersion` | TASTy front-end of the generator. Public methods are neither experimental nor deprecated **[V]** (E-9). Using the module's own version is required, not optional: the 3.9.0 inspector rejects TASTy written by 3.10.1 **[V]** (E-20). | **[D]** ADR-002 |
| tasty-query | 1.10.0, reads TASTy up to Scala 3.10 | Documented alternative front-end. | ADR-002 |
| JDK Class-File API | `java.lang.classfile`, final since JDK 24 (JEP 484) | Not used by the generator (ADR-016, superseded by ADR-022). Used by build-time test tooling, the forbidden-API scan (13.5). Such code is written in Java: calling the API from Scala 3.9.0 crashed the compiler (E-19). | n/a |
| Test and benchmark libraries | MUnit, sbt scripted tests, JMH 1.37 through sbt-jmh 0.4.8 | Versions pinned in the build. | n/a |
| Scala.js | 1.22.0 or later for Scala 3.9.0; 1.23.0 in the platforms spike; sbt plugin for sbt 2 | Core supported before 1.0: registry, descriptors, members, annotations, the plugin for Scala.js projects and the module list, and the generated proxies (N6, 11.1, 13.7) | **[V]** (E-26, E-48, E-50) |
| Scala Native | 0.5.12 or later for Scala 3.9.0; 0.5.13 with LLVM 23.1.6 in the platforms spike; sbt plugin for sbt 2 | Artifacts published and linked in CI, without a support promise before 1.0; the generated proxies run there too (N6, 13.7) | **[V]** (E-26, E-50) |

Local machine (E-17): Oracle GraalVM 25.3.4.1 with `native-image`, sbt launcher 2.1.2 (2.1.1 during most AP0 runs), scala-cli 1.16.0 and Visual Studio 2022 (the MSVC toolchain `native-image` needs on Windows); since the platforms spike also LLVM 23.1.6 and Node.js 26.4.0. AP0, AP0-P, AP0-R and the phase-1 reports ran here, on a machine that other projects' builds shared, which is why their timings are given as medians with ranges. CI runs on GitHub's `ubuntu-latest` and `windows-latest` runners (E-32).

### 3.2 Implementation strategies compared

| Criterion | 1. Post-compilation TASTy analysis + source generation | 2. Compiler plugin | 3. Macro derivation | 4. Bytecode analysis |
|---|---|---|---|---|
| API stability | Public: `TastyInspector`, `Quotes` **[V]** | Internal `dotty.tools.dotc.*`, no guarantees across minors | Public: `Quotes` | Stable (class-file format) |
| Scala type fidelity | Full (compiler's own view) | Full | Full | Lost after erasure; unions, opaque types, aliases, variance are not in bytecode |
| Whole-module discovery | Yes, all `.tasty` files are visible | Only files compiled in the current run; needs external aggregation | No. A macro sees its call site, not the module | Yes |
| Correctness of generated code | Type-checked as ordinary source | Hand-built typed trees, checked late | Type-checked trees | Verified only by the JVM |
| Accessibility | Enforced by the compiler | Must be re-implemented | Private access only when expanded inside the companion | Can bypass the language |
| Compilation performance | Second, incremental pass | Single pass | Expansion cost at every use site | n/a |
| Incremental compilation | Text is a pure function of the model; Zinc recompiles what changed | Sees only recompiled sources | Depends on Zinc's tracking of macro-inspected types, improved in 3.9 **[V]** (E-7, E-11) but not a contract | n/a |
| Build-tool coupling | Needs a build integration | None (`-Xplugin`) | None | Needs a build integration |
| Maintainability | Ordinary Scala; generated output is readable and diffable | Compiler-internals expertise; one artifact per compiler version | Macro expertise; opaque failures | Bytecode expertise |
| Native Image | Plain classes, no metadata | Same | Same | Same |

Assessment of each strategy:

* **Strategy 1 (recommended backbone).** The only strategy that gives whole-module discovery, full Scala types and compiler-checked output through public APIs. Its costs are the second compilation pass and the need to render types as source text. AP0 measured the first cost and found it too high when specifications are generated as code; ADR-024 reduces the generated code to dispatchers, and the second pass now costs about 1.2 times plain compilation (14.4, E-24).
* **Strategy 2 (rejected).** A standard plugin runs after the type checker and would have to synthesise symbols and typed trees with internal APIs. Those APIs change between minor releases, so the plugin would need one artifact per compiler version, as compiler plugins already do. Research plugins are limited to nightly compilers. The registry index would still need an aggregation step outside the compiler. Revisit only if the second compilation pass proves unacceptable (ADR-001).
* **Strategy 3 (complement, not backbone).** Macros cannot enumerate a module. Since Scala 3.9 `Symbol.newClass` and `ClassDef.apply` are no longer experimental **[V]** (E-10), so macros could synthesise classes; the architecture does not need that: proxies are generated as source (ADR-029). Macros are used for `TypeToken[T]`.
* **Strategy 4 (not used).** It would only be needed where the Scala front-end has gaps for Java-defined classes: annotation default values and parameter annotations are not read by the compiler's class-file parser **[V]** (E-8). Since Java annotations are not part of the model (ADR-022), the gap does not matter.
* **Strategy 5 (hybrid, recommended).** Strategy 1 as backbone, strategy 3 for call-site types and for the private accessor that a class author opts into (ADR-027).

**Execution through Java reflection** is not a generation strategy but an alternative to generated dispatchers: keep the TASTy analysis and the model, ship the metadata as resources, execute through cached `java.lang.reflect` members. AP0-R built it: TASTy alone cannot name every JVM member, so each reference must be checked against the class file; with that check and one registration per member it works on the JVM and in a native image (E-25), and as a second implementation of the SPI it reached parity with generated dispatchers (E-27). Through the public API it is 2.3 to 3.0 times slower on HotSpot and 1.8 to 2.0 times in a native image, its native executable is 13 % larger, it needs a registration for every executed member, and it cannot run on Scala.js or Scala Native; it shortens the edit cycle by 16 to 21 % (E-27, E-29). Method handles cost 379 to 2,025 ns per call in a native image (E-25). Not offered: ADR-026.

### 3.3 TASTy front-end: TASTy Inspector versus tasty-query

| Aspect | TASTy Inspector (`scala3-tasty-inspector`) | tasty-query 1.10 |
|---|---|---|
| Semantics | The compiler itself: subtyping, `baseType`, `memberType`, dealiasing | Independent re-implementation of semantic queries |
| API | `scala.quoted.Quotes`, shared with macros | Own API, not usable from macros |
| New Scala minor releases | No lag: the inspector artifact of the project's own compiler version is used | Each Scala minor needed a new release (1.7 for 3.8, 1.9 for 3.9, 1.10 for 3.10); the lag has been days to weeks (E-14) |
| Runtime requirement | The compiler JARs, already in the build's cache | One small library; compiled with Scala 3.10 |
| Java classes | Compiler's class-file reader; its gaps concern only Java annotations (E-8), which ADR-022 excludes | Reads Java classes |
| Thread safety | Single compiler run, not thread-safe | Thread-safe API since 1.2.1 |
| Production users | scaladoc is built on it | TASTy-MiMa |
| Source positions for diagnostics | Yes **[V]** (E-5) | Yes |

**Decision [D] ADR-002:** TASTy Inspector is the primary front-end. The decisive points are compiler-identical semantics, zero version lag and one extraction API shared with the `TypeToken` macro. Extraction is isolated behind the canonical model, so a tasty-query front-end can replace it without touching emitters or runtime. Triggers for revisiting: unacceptable inspector start-up or memory cost on large modules, or information that `Quotes` cannot provide.

### 3.4 Generation target

| Target | Pro | Contra | Use |
|---|---|---|---|
| Scala source text | Readable, diffable, deterministic, type-checked, no extra tooling | Types must be rendered as source; second compilation pass, whose cost grows with the volume of code (E-21) | Everything that executes: dispatchers, class-token tables, annotation instances, proxy classes and their creation switches **[D]** ADR-003, ADR-029 |
| Encoded text in string constants of that source | Compact; costs the compiler one constant; decoded by shared runtime code | Not checked by the compiler: the codec is the only writer and reader and needs round-trip tests | Everything that is data: class specifications, the proxies' member lists, module index **[D]** ADR-024 |
| Typed trees via macros (`Symbol.newClass`) | No type rendering; exact compiler types | Expansion inside the user's compiler; API stable only since 3.9; failures are hard to diagnose. A macro could delegate a `val` per call only with a flag `-Xcheck-macros` rejects (E-50) | Not used (ADR-029) |
| Bytecode (JDK Class-File API) | Independent of Scala source-level restrictions, for example forwarding `val` accessors | Errors surface at class-load or image-build time; no compiler check; one generator per platform | Not used; excluded by N5 and ADR-029. |

### 3.5 Prior art

The design borrows deliberately instead of inventing:

* **Micronaut** — compile-time bean introspection and AOP, with one generated class per bean that dispatches by index. This is the model for ADR-006.
* **Quarkus (Jandex, ArC)** and **Weld** — a build-time class index with queries by annotation and subtype, and interception through generated subclasses that are the bean instance; the model for S4 (ADR-029).
* **Spring AOP with JDK proxies** — interface-based proxies with the same limits (trait requirement, no interception of self-invocation); the model for ADR-023, superseded.
* **Dagger, Avaje Inject** — both generate code into the package of the described class; Avaje Inject registers its generated modules through `ServiceLoader`.
* **airframe-surface, izumi-reflect** — Scala prior art for macro-derived type descriptions and light-weight run-time type tags. Neither offers discovery or a registry; both confirm that a restricted run-time type algebra is sufficient for dependency injection.
* **SemanticDB** — an existing, documented format for stable Scala symbol identities, reused for `SymbolId` (ADR-010).
* **Kotlin** — bit masks for default arguments (10.3).

---

## 4. Recommended technical approach

### 4.1 Pipeline

```text
 module sources ── scalac / javac ──▶ classes + .tasty                      (Compile)
                                          │
                 ┌────────────────────────▼─────────────────────────┐
                 │ scala-ee-reflection-compiler  (build-time JVM)   │
                 │  1 discover   owned types, adopted types         │
                 │  2 extract    TASTy Inspector → Quotes           │
                 │  3 model      canonical specs (same as runtime)  │
                 │  4 validate   supported subset, diagnostics      │
                 │  5 emit       Scala sources + resources          │
                 └────────────────────────┬─────────────────────────┘
                                          ▼
              src_managed/reflect/**.scala, META-INF/**              (deterministic text)
                                          │  scalac, incremental (Zinc)
                                          ▼
                              reflection classes                     (Reflect configuration)
                                          │
        packaged in the same JAR as the module ──▶ run time: ServiceLoader ──▶ ClassRegistry
```

### 4.2 Key mechanisms

1. **Discovery is file enumeration plus tree traversal.** Every `.tasty` file in the module's class directory is passed to the inspector. A tree traversal collects class definitions and never enters method or value bodies, so local classes are not seen **[V]** (E-1, E-21). Types from dependencies are loaded by name with `Symbol.requiredClass` **[V]** (E-4).
2. **Extraction is written once against `Quotes`.** The conversion from `TypeRepr` to the canonical `Type` lives in `scala-ee-reflection-api` and is used by both the generator and the `TypeToken` macro. A property type and a `TypeToken` for the same type are therefore equal by construction.
3. **The generator's model is the runtime's model.** The generator builds the specification model of `com.anjunar.scalaee.reflection.spi` in memory and writes it with the shared codec; the runtime reads it with the same codec (10.9). There is no parallel model hierarchy and no second implementation of the format.
4. **Generated code lives in the package of the described class**, in a class named `<simple binary name>$$Reflection`, which cannot be written in ordinary source without backticks. Its naming and location are not part of any contract (ADR-004).
5. **Bootstrap through `ServiceLoader`**, behind an internal discovery seam per platform (9.3). Each module contributes one `MetadataModule`. The registry merges module indexes and loads individual descriptors lazily.
6. **Validation before emission.** Members whose signatures fall outside the renderable subset are kept as metadata, marked non-invocable with a reason, and reported as build diagnostics with source positions.

### 4.3 Why this is the simplest viable approach

* It uses two public compiler entry points (`TastyInspector`, `Quotes`) and ordinary compilation. No compiler internals, no bytecode generation, no macro expansion in the main path.
* Cyclic compilation cannot occur: generated code depends on application classes, never the reverse.
* Incremental behaviour needs no custom dependency tracker: deterministic output plus Zinc, with the base configuration's analysis attached to the class directory, was correct in every tested scenario but one (12.3, R20).
* Every failure of the generator is either a diagnostic it emits itself or a type error in readable generated source.

### 4.4 Shape of the generated code

For the class `User` of the AP0 fixture (17.3)

```scala
package com.acme.domain

@Entity(table = "users")
class User(val id: UUID, var name: String, val tags: Map[String, Option[List[String]]]):
  def greet(prefix: String): String = s"$prefix $name"
  def greet(times: Int): String = name * times
```

the generator emits one file with one class. It contains three kinds of content: the encoded specification, the table of run-time class tokens the specification refers to, and the dispatch methods. The SPI is defined in 10.1, the encoding in 10.9. The listing is the golden file `ap0/domain-metadata/src/main/scala/com/acme/domain/User$$Reflection.scala`, shortened where marked:

```scala
// GENERATED by scala-ee-reflection, ABI 2. Do not edit.
// Source: com/acme/domain/User.tasty
package com.acme.domain

final class `User$$Reflection` extends _root_.com.anjunar.scalaee.reflection.spi.ClassMetadata:

  override def encoded: _root_.scala.Array[_root_.java.lang.String] =
    _root_.scala.Array[_root_.java.lang.String]("anjunar-spec 2\nc com/acme/domain/User# ...\nz 25C414B2\n")

  override def classes: _root_.scala.Array[_root_.java.lang.Class[?]] =
    _root_.scala.Array[_root_.java.lang.Class[?]](_root_.scala.Predef.classOf[_root_.com.acme.domain.User], _root_.scala.Predef.classOf[_root_.java.util.UUID], ...)

  override def construct(index: _root_.scala.Int, args: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
    (index: @_root_.scala.annotation.switch) match
      case 0 => new _root_.com.acme.domain.User(args(0).asInstanceOf[_root_.java.util.UUID], args(1).asInstanceOf[_root_.java.lang.String], args(2).asInstanceOf[...])
      case _ => noSuchMember(index)

  override def get(index: _root_.scala.Int, target: _root_.scala.AnyRef): _root_.scala.Any =
    val t = target.asInstanceOf[_root_.com.acme.domain.User]
    ((index: @_root_.scala.annotation.switch) match
      case 0 => t.id
      case 1 => t.name
      case 2 => t.tags
      case _ => noSuchMember(index)
    ): _root_.scala.Any

  override def set(index: _root_.scala.Int, target: _root_.scala.AnyRef, value: _root_.scala.Any): _root_.scala.Unit =
    val t = target.asInstanceOf[_root_.com.acme.domain.User]
    ((index: @_root_.scala.annotation.switch) match
      case 1 => t.name = value.asInstanceOf[_root_.java.lang.String]
      case _ => noSuchMember(index)
    ): _root_.scala.Unit

  override def invoke(index: _root_.scala.Int, target: _root_.scala.AnyRef, args: _root_.scala.Array[_root_.scala.Any]): _root_.scala.Any =
    val t = target.asInstanceOf[_root_.com.acme.domain.User]
    ((index: @_root_.scala.annotation.switch) match
      case 0 => t.greet(args(0).asInstanceOf[_root_.java.lang.String])
      case 1 => t.greet(args(0).asInstanceOf[_root_.scala.Int])
      case _ => noSuchMember(index)
    ): _root_.scala.Any

  override def annotationInstance(index: _root_.scala.Int): _root_.scala.Any =
    (index: @_root_.scala.annotation.switch) match
      case 0 => new _root_.com.acme.domain.Entity(table = "users")
      case _ => noSuchMember(index)
```

The encoded specification of `User`, 579 bytes, one record per line; its grammar is the Scaladoc of the codec `SpecCodec` (10.9):

```text
anjunar-spec 2
c com/acme/domain/User# com.acme.domain.User com.acme.domain.User Class 0
C java/lang/Object#
C ~
C scala/Matchable#
C scala/Any#
C java/util/UUID#
C java/lang/String#
C scala/collection/immutable/Map#
C scala/Option#
C scala/collection/immutable/List#
A 8 5
A 7 9
A 6 5 10
C scala/Int#
p 0
b 1 0 2 3
a com/acme/domain/Entity# 0 table s users
k ~`<init>`(). 0 1
l p
q id 4 1
q name 5 2
q tags 11 3
v ~id. id Val 4 1 0 -
v ~name. name Var 5 2 1 1
v ~tags. tags Val 11 3 2 -
m ~greet(). greet 0 5
l p
q prefix 5 2
m ~greet(+1). greet 1 5
l p
q times 12 4
z 25C414B2
```

The first record is the class; records such as `C` (class type) and `A` (applied type) form the type table, numbered from 0 and referring only to earlier entries; `~` stands for the class's own symbol; `p` and `b` list parents and base types by number, `a` is an annotation with its arguments, `k`, `v` and `m` are a constructor, a property and a method with their dispatch indices, `l` and `q` a parameter clause and its parameters. The end record `z` carries a checksum of everything before it.

Properties of this shape:

* Every type reference in code is rooted (`_root_.`), so a user package named `java` or `scala` cannot shadow it. There are no imports.
* Arrays are typed array literals; no run-time `ClassTag` is involved (13.1).
* There is no lambda, no string concatenation and therefore no `invokedynamic` (13.1).
* The specification costs one string constant and one line of source, whatever the size of the class. In the AP0 layout it was about 250 lines of constructor calls per class (E-21).
* Class tokens are class literals, so referring to a class does not load or initialise it. Position 0 is always the described class; the others follow in order of first use.
* Each dispatch method casts its target once and ascribes the `match` to its result type. Without the ascription the typer widens the paths `t.member` to their declared types while it types the block, type aliases end up in the generated TASTy, and an incremental build no longer equals a clean one (scenario s5a of 14.3); a cast in every case avoids that too, but costs about 180 bytes of machine code per class in a native image **[V]** (E-29).

### 4.5 Fallback paths

| If this bet fails | Fallback |
|---|---|
| TASTy Inspector is too slow or lacks information | tasty-query front-end behind the same model (ADR-002) |
| The encoded specifications do not reach the budgets of 14.4 | Describe less: scope `Annotated` (9.1). If the clean-build budget is still missed by more than a factor of two, revisit ADR-001 (kill criterion 4 of 17.6). Measured: two budgets missed at first, none by a factor of two; with the budgets as decided on Q-21 and Q-22 all are met (14.4); the longer package name of Q-1 put the class file 5 bytes over, and the decision on Q-35 brought it back under. |
| `ServiceLoader` is missing or restricted on a platform (Scala.js, Scala Native) | A generated module list per linked program behind the discovery seam (9.3) |
| The source renderer cannot express a signature | The member is reported and marked non-invocable; a trait containing it is not proxyable |
| A generated proxy class cannot express a Scala form (a member, a constructor, an ancestor) | The trait or class is reported and gets no proxy of that form; the framework uses another form or a trait (11.4). Historical row, retired with ADR-029: "GraalVM stops recognising the constant proxy call sites", answered by the generated `reachability-metadata.json` |

---

## 5. Module architecture

### 5.1 Modules

| Module | Compiled with | Depends on | Contains | Must not contain |
|---|---|---|---|---|
| `scala-ee-reflection-api` | Scala 3.9 LTS | Scala library | Public API (`Reflection`, `ClassRegistry`, descriptors, `Type`, `TypeToken`, `PrivateAccess`, annotation model, interception contracts, exceptions); the SPI that generated code links against, with the specification model and its codec; the macros (`TypeToken`, `PrivateAccess`) and the shared `TypeRepr → Type` conversion; the platform's discovery seam (in `src/main/scalajvm` for the JVM) | Registry implementation, any I/O, any use of forbidden APIs (ADR-007) |
| `scala-ee-reflection-runtime` | Scala 3.9 LTS | `scala-ee-reflection-api` | Registry bootstrap and indexes, type algebra, descriptor implementations, proxy handler and interceptor chain, run-time diagnostics | Compiler or TASTy classes, build logic |
| `scala-ee-reflection-compiler` | Scala 3.9 LTS | `scala-ee-reflection-api`; `scala3-tasty-inspector` (provided, resolved at the project's Scala version) | Extraction, validation, emitters, diagnostics, command-line entry point | sbt types |
| `sbt-scala-ee-reflection` | Scala 3.9.0, the Scala of sbt 2.1's metabuild, whatever the build's Scala version | sbt 2 | AutoPlugin `ScalaEeReflectionPlugin`: resolves the generator, wires tasks and configurations; published as `com.anjunar:sbt-scala-ee-reflection` (artifact `sbt-scala-ee-reflection_sbt2_3`) | Extraction or emission logic |
| `scala-ee-reflection-tests` | project Scala versions | all of the above | Fixtures, JVM tests, generator golden tests, sbt scripted tests | n/a |
| `scala-ee-reflection-native-tests` | project Scala versions | fixtures, runtime | The conformance suite built as a native executable | n/a |
| `scala-ee-reflection-benchmarks` | project Scala versions | fixtures, runtime, JMH | Benchmarks of section 14.4 | n/a |

State on 2026-12-02: `scala-ee-reflection-api`, `scala-ee-reflection-runtime` and `scala-ee-reflection-compiler` exist and implement phases 1 to 3 (E-24, E-29, E-31, E-34, E-37, E-40, E-42), with ABI 3 for every module (ADR-028, 5.4). Their directories carry the artifact names, their sbt project ids are `scalaEeReflectionApi`, `scalaEeReflectionRuntime` and `scalaEeReflectionCompiler` (Q-1). Since phase 3 `scala-ee-reflection-api` and `scala-ee-reflection-runtime` are `projectMatrix` builds for the JVM, Scala.js and Scala Native, with the JVM rows keeping their project ids, and the api holds the Scala.js and Scala Native variants of the discovery seam (`src/main/scalajs`, `src/main/scalanative`; 9.3, 13.7). The sbt plugin is its own module, `sbt-scala-ee-reflection/` (project `sbtScalaEeReflection`), moved out of `project/ReflectionPlugin.scala` with its history; the repository's metabuild compiles its sources, so every fixture build runs the plugin as it is developed; eight scripted tests and the sample build `samples/hello` test it as published **[V]** (E-42). Fixtures, golden oracles, conformance programs, registry dumps and measurement programs live under `ap0/`. Since phase 5 the proxy runtime is part of `scala-ee-reflection-runtime` and its fixture lives in `ap0/phase5/`; since the generated proxies every module declares ABI 4, and the proxy runtime and the phase-5 suite run on all four platforms (E-50); the AP0-P spike in `spikes/ap0-proxy/` stays on ABI 1, unchanged (E-45). Phase 4 added the conformance algebra, `TypeInfo` and the type document to api and runtime (6.8, 9.4, E-51). The dynamic backend of AP0-R (`reflection-backend-dynamic`) was removed by ADR-026 (E-31).

### 5.2 Dependency directions

```text
       application code ─────────▶ scala-ee-reflection-api ◀──────────────────── generated code
                                       ▲              ▲                               │ (also depends on
                                       │              │                               ▼  application classes)
           scala-ee-reflection-runtime ┘              └ scala-ee-reflection-compiler ◀── sbt-scala-ee-reflection
            (bound via ServiceLoader)                        (build time only)              (build time only)
```

Rules:

* Application and downstream-framework code compiles against `scala-ee-reflection-api` only. `scala-ee-reflection-runtime` is a run-time dependency that the plugin adds.
* Generated code compiles against `scala-ee-reflection-api` (package `spi`) and the classes it describes. Nothing else.
* `scala-ee-reflection-runtime` never appears on a compile classpath of user code. It provides a `ReflectionProvider`, which the discovery seam finds (9.3); `Reflection` in the api module is a thin facade over it. This avoids split packages and keeps the runtime free to change.
* `scala-ee-reflection-compiler` and `sbt-scala-ee-reflection` never appear on an application's run-time classpath.

### 5.3 Packages

```text
com.anjunar.scalaee.reflection                   Reflection, ClassRegistry, descriptors, Type, TypeToken, PrivateAccess, exceptions
com.anjunar.scalaee.reflection.annotation        directives read by the generator: @reflect, @unreflected, @proxied, @notInherited
com.anjunar.scalaee.reflection.intercept         Interceptor, InvocationContext, TargetSource, ProxyHandler, ProxyShape, ObjectMethods,
                                                 ProxyFactory
com.anjunar.scalaee.reflection.spi               generated-code ABI: MetadataModule, ClassMetadata, ModuleList, ByNameCall (phase 1),
                                                 ReflectionProvider, ReflectivelyInstantiable; specification model and codec;
                                                 ProxyModule, ProxyHandle, GeneratedProxy, InterceptedProxy (10.1, 11.3)
com.anjunar.scalaee.reflection.internal          Discovery, one implementation per platform (9.3)
com.anjunar.scalaee.reflection.internal.quoted   TypeToken and PrivateAccess macros, PrivateLayout, TypeRepr → Type conversion
                                                 (compile time only)
com.anjunar.scalaee.reflection.runtime           registry, type algebra, descriptor implementations, proxy runtime (not public)
com.anjunar.scalaee.reflection.compiler          extract, validate, emit, cli
com.anjunar.scalaee.reflection.sbt               plugin
com.anjunar.scalaee.reflection.generated         one subpackage per module (9.2), and the fixed `Modules` list of 9.3
```

Sibling frameworks of the family follow the same scheme, for example `com.anjunar.scalaee.cdi` (decision on Q-1).

### 5.4 Contracts

Three contracts are versioned separately.

| Contract | Consumers | Compatibility policy |
|---|---|---|
| Public API (`com.anjunar.scalaee.reflection`, `.intercept`, `.annotation`) | Applications, downstream frameworks | Semantic versioning; checked with MiMa and TASTy-MiMa from 1.0 on |
| Generated-code ABI (`com.anjunar.scalaee.reflection.spi`): the dispatch contracts of `MetadataModule`, `ClassMetadata` and `ProxyModule`, and the format of the encoded specifications | Generated code inside published JARs | Integer `abiVersion` in every `MetadataModule`. A runtime supports a documented range and rejects others at start-up with a message that names the module, its class, its version and the range **[V]** (E-24). The SPI types are abstract classes, so that members can be added with defaults. **[D]** ADR-028: one version per generator release, not per module content; every module of the current generator declares ABI 4, and the runtime accepts exactly 4 until 1.0 (ABI 4 since the generated proxies, decision D5 of ADR-029; before, ABI 3). The SPI shape is frozen: it changes only additively, by members with defaults; a change to the dispatch contract needs a new version, also before 1.0. Built in phase 1's second round: a module of another version is rejected at start-up with a message that names it and the supported range ("supports ABI 3 to 3") **[V]** (E-34). History: ABI 1 was the AP0 layout (specifications as code); ABI 2 the encoded layout (ADR-024), with dispatch on `AnyRef` (E-29); E-31 and the first round of E-34 made the version depend on content, 3 for a module with a private accessor and 4 with a by-name case. The format version of the encoded text (10.9) is separate and still 2. The SPI's package is part of the contract: a runtime finds modules only under the service name of its own `MetadataModule` class (9.3), so since the rename of Q-1 a runtime and a module from different sides of it do not see each other at all, and the version check never meets them. The rename therefore kept ABI 3 **[V]** (E-39). The generated proxies changed the dispatch contract at the proxy boundary, so ABI 4: the runtime rejects ABI 1, 2, 3 and 5 ("supports ABI 4 to 4"), and this build and the last ABI 3 build (`607d1e6`) reject each other's modules **[V]** (E-50). Phase 4's type document is an additive member with a default under ABI 4 (10.1, E-51). |
| Build manifest (`META-INF/com/anjunar/scalaee/reflection/*.manifest`) | Generators of downstream modules | Versioned text format, read at build time only |

### 5.5 Extension points

| Extension point | Purpose | Phase |
|---|---|---|
| `@reflect` on an annotation class | Downstream frameworks mark their annotations as discovery roots | 3, built (9.1, E-42) |
| `@proxied` on an annotation class | Marks an annotation as a request for a proxy shape (11.4) | 5 |
| `TargetSource`, `Interceptor`, `ProxyHandler` | Contextual resolution, interception and target-less proxies, supplied by downstream frameworks | 5 |
| `ClassRegistry.load(classLoader)` | A registry per class loader on the JVM, for container-style isolation **[E]** | 6 |
| Generator command line | Integration with build tools other than sbt, sbt 1 included; **[D]** no sbt 1 plugin in 1.0, a thin one only on demand (decision on Q-3) | exists (12.4); wrappers after 1.0 |
| Front-end seam (`Extractor` producing specs) | Alternative TASTy front-end | on demand |

Deliberately not an extension point: the generator has no user-supplied plug-ins in 1.0. Downstream frameworks consume the registry at run time or run their own build step that reads the manifest **[Q-6]**.

---

## 6. Canonical type system

### 6.1 Principles

1. **Declarations and applied types are different things.** A `ClassDescriptor` describes a declaration (`trait Repository[T]`). A `Type` describes a use (`Repository[User]`).
2. **Types are symbolic.** A `Type` refers to declarations by `SymbolId`, never by object reference. Recursive definitions (`class Node(next: Option[Node])`, `T <: Comparable[T]`) and cross-module references therefore need no special handling.
3. **Complete structure, partial semantics.** Every type the compiler reports is represented without loss, or as an explicit `Unsupported` node. Operations on types are a documented subset (6.8).
4. **One implementation of normalisation.** The same code converts compiler types into `Type` values in the generator and in the `TypeToken` macro.
5. **Immutable, structurally comparable, interned.**

### 6.2 Symbols and identities

`SymbolId` is an opaque type over `String` that uses the SemanticDB symbol syntax **[D]** ADR-010.

| Declaration | `SymbolId` |
|---|---|
| class `com.acme.User` | `com/acme/User#` |
| object `com.acme.User` | `com/acme/User.` |
| class `Nested` inside object `com.acme.Registry` | `com/acme/Registry.Nested#` |
| `var name` in `User` | `com/acme/User#name.` |
| `def greet(prefix: String)`, first overload | `com/acme/User#greet().` |
| `def greet(times: Int)`, second overload | `com/acme/User#greet(+1).` |
| type parameter `T` of `Repository` | `com/acme/Repository#[T]` |
| `scala.Int`, `java.lang.String` | `scala/Int#`, `java/lang/String#` |

Every class descriptor additionally exposes `fullName` (`com.acme.Registry.Nested`), `binaryName` (`com.acme.Registry$Nested`) and `name`.

Overload disambiguators follow declaration order. A `SymbolId` is stable for unchanged source and is suitable as a key within one build. It is not a persistent identity across source edits; downstream frameworks that persist member references should store name plus parameter types.

### 6.3 The `Type` model

```scala
enum Type:
  case Class(symbol: SymbolId)                               // class, trait, enum, primitive; also an unapplied type constructor
  case Applied(constructor: Type, arguments: Seq[Type])      // Map[String, Option[List[User]]]
  case Param(owner: SymbolId, index: Int)                    // type parameter of a class or method
  case Wildcard(lower: Type, upper: Type)                    // ? >: L <: U, only as a type argument
  case Union(members: Seq[Type])                             // flattened, deduplicated, canonical order
  case Intersection(members: Seq[Type])                      // flattened, deduplicated, canonical order
  case Singleton(path: SymbolId)                             // Foo.type for objects and stable values
  case Constant(value: Boolean | Byte | Short | Char | Int | Long | Float | Double | String, kind: ConstantKind)
  case Opaque(symbol: SymbolId, arguments: Seq[Type])        // nominal reference to an opaque type alias
  case Member(prefix: Type, name: String)                    // path-dependent type or type projection
  case Lambda(parameters: Seq[TypeParameterInfo], body: Type)// higher-kinded type
  case Bound(level: Int, index: Int)                         // parameter of an enclosing Lambda; level 0 is the innermost
  case ByName(underlying: Type)                              // only at the top of a parameter type
  case Repeated(element: Type)                               // only at the top of a parameter type
  case Annotated(underlying: Type, annotations: Seq[AnnotationData])
  case Unsupported(description: String)                      // match types, refinements, recursive types
```

Notes:

* Functions, context functions, tuples and arrays are ordinary applied types (`scala/Function1#`, `scala/Array#`). Extractor objects provide convenient pattern matching.
* Primitive types are `Class("scala/Int#")` and so on, for Scala and Java sources alike.
* Sequences are array-backed and hash codes are cached. Plain arrays are not used inside `Type`, because arrays have reference equality.
* The parameters of a `Lambda` are referenced by `Bound(level, index)`, not by `Param`: a lambda has no `SymbolId` that could own them. Parameter names are not part of equality, so alpha-equivalent lambdas are equal.
* `AnnotationData(annotationType, names, values)` is the structural part of an annotation (8.1). A `Type` never holds a typed annotation instance; otherwise it could not compare structurally.
* A constant type carries its kind (`enum ConstantKind { Boolean, Byte, Short, Char, Int, Long, Float, Double, String }`). Equality, interning, `show`, `toString` (since the Scala.js core; decision P7 of it), the canonical order of 6.6 and the codec decide by the kind, not by the run-time class of the boxed value: on Scala.js `1`, `1.toByte`, `1.0` and `1.0f` are one value, so constant types of different kinds became equal there **[V]** (E-26). `Type.constant(v)` is overloaded per kind, so the kind comes from the static type of its argument **[V]** on the JVM (E-29) and on Scala.js, where constant types of all seven kinds and the six numeric `Type.constant` of the number 1 are distinct types (E-48, former A-20). A `final val` of type `Byte` or `Short` has its declared type, not a constant type, on every platform, because the compiler keeps no folded `Byte` or `Short` constant **[V]** (E-48).
* The codec carries every case of `Type`. Since phase 4 the shared conversion produces every case, `Lambda`, `Bound`, `Annotated` and `Member` included, and `TypeToken[T]` gives the generator's `Type` for all 16 forms **[V]** (E-51). A specification that holds a `Bound` is written in format 3, every other stays format 2 (10.9, P5 of phase 4). The structural `AnnotationData` of `Annotated` and the annotation data of declarations are converted by two implementations of 8.6's subset (D6 of phase 4; one code path later). Rendering and invoking members with higher-kinded or F-bounded parameters is 6a-T (6.10).

### 6.4 Declarations and applied types

```scala
trait Repository[T]
class UserRepository extends Repository[User]

val repo = Reflection.of[UserRepository]
repo.superTypes                          // Seq(Applied(Class(Repository), Seq(Class(User))))
repo.typeArgumentsOf[Repository[?]]      // Some(Seq(Class(User)))
```

The compiler computes the base type of every described class for each of its base classes at build time **[V]** (E-3). The runtime stores these and only substitutes type arguments; it does not re-implement linearisation. The same mechanism gives member types as seen from a subclass: `UserRepository`'s inherited `findById` returns `Option[User]`.

### 6.5 Three levels of knowledge about a class

| Level | Content | Produced for | Used by |
|---|---|---|---|
| Reference | `SymbolId`, arity and variance of type parameters | Every class mentioned anywhere in a described signature | Structural equality, variance-aware argument comparison |
| Skeleton | Kind, type parameters with bounds, parents as applied types | Every base class of a described class, transitively, even when it comes from a JAR without metadata | `baseType`, conformance |
| Full | Members, annotations, dispatcher | Classes selected by the discovery scope (9.1) | Descriptor queries, invocation |

Descriptor queries return only full descriptors. Skeleton information is visible through `registry.typeInfo(symbol)`, from the module's type document (`MetadataModule.types`, 10.1) since phase 4 **[V]** (E-51). The level "Reference" is implicit: it is not recorded on its own, the `SymbolId`s inside types carry it (D7 of phase 4).

**Signature skeletons.** Skeletons for classes that occur only in member signatures (the collection hierarchy behind a `List[User]` property) widen what conformance can decide: without them `ArrayBuffer[String] <: Seq[String]` is `Unknown (no type information)`, never a wrong `No`. Phase 4 built them behind the generator option `--signature-skeletons`; they cost 2 to 5 % of the encoded specifications in the corpus and about 14 KB of the realistic module's native image **[V]** (E-51). **[D]** On by default (decision on Q-7, P1 of phase 4, 2026-12-03); the default changes in 6a-T. CDI's RR-8 needs them.

**Terms (D11 of phase 4).** "Skeleton" means type level only, as in the table above: kind, type parameters, parents, used by `baseType` and conformance. A full descriptor of a library ancestor, with members, that the first module with a described subclass would generate instead of flattening its members into every subclass (7.4) is a **library descriptor**: after 1.0, an opt-in build setting (decision P3 of 2026-12-03; 18). Revision 10 called both "skeleton types" (Q-31, ADR-012).

### 6.6 Normalisation

Applied at extraction, by the shared conversion:

1. Transparent type aliases are dealiased. This must be done explicitly: the compiler reports `String` as the alias `scala.Predef.String` **[V]** (E-6).
2. Opaque type aliases are never dealiased. Their identity is nominal. The underlying type is available on the declaration (`OpaqueTypeInfo.underlying`), flagged as representation detail.
3. Unions and intersections are flattened, deduplicated and ordered by a canonical rendering of their members that uses full `SymbolId`s.
4. Applications of type lambdas are reduced. An unapplied type constructor used as an argument arrives eta-expanded (`[A] =>> List[A]`) and is reduced to the constructor **[V]** (E-19).
5. `ByName` and `Repeated` appear only at the top of a parameter type. In typed trees a repeated parameter is `Seq[T]` annotated with `scala.annotation.internal.Repeated`; the conversion turns exactly this into `Repeated(T)` **[V]** (E-21).
6. Other compiler-internal annotations (`scala.annotation.internal.*`, `uncheckedVariance`) are dropped from annotated types.
7. Type parameters are referenced as `(owner, index)`, never by name. A primary constructor declares its own copies of the class's type parameters; the conversion maps them to the class's parameters by position **[V]** (E-21).

### 6.7 Equality and interning

Two types are equal if their normalised structures are equal. The registry interns types while it decodes specifications (10.9), so equal types within one registry are the same instance and equality usually succeeds on the reference check.

### 6.8 Operations and the semantic subset

```scala
extension (t: Type)
  def =:=(other: Type): Boolean                    // structural equality after normalisation
  def conformsTo(other: Type)(using ClassRegistry): Conformance
  def <:<(other: Type)(using ClassRegistry): Boolean   // conformsTo(other) == Conformance.Yes
  def substitute(bindings: Map[Type.Param, Type]): Type
  def baseType(base: SymbolId)(using ClassRegistry): Option[Type]
  def classSymbol: Option[SymbolId]
  def typeArguments: Seq[Type]
  def show: String

enum Conformance:
  case Yes, No
  case Unknown(reason: String)
```

**Rule [D] ADR-009:** `Yes` and `No` are never wrong. When the subset cannot decide, the answer is `Unknown` with a reason. Completeness is not a goal.

| Situation | Rule | Answer |
|---|---|---|
| Equal normalised types | Reflexivity | Yes |
| Left is `Nothing`; right is `Any` | Lattice ends | Yes |
| Class or applied type on both sides | Nominal: take the left side's base type for the right side's class, then compare arguments by declared variance and wildcard bounds | Yes or No; Unknown if the left class has no skeleton |
| Union on the left | Every member must conform | Yes, No or Unknown |
| Union on the right | Yes if some member accepts; No only if every member answers No | Yes, No or Unknown |
| Intersection | Dual of union | Yes, No or Unknown |
| Type parameter | Conforms to itself and to its upper bound | Yes or Unknown |
| Singleton or constant type | Conforms to its widened type | Yes, No |
| Opaque type | Conforms to itself, to its declared upper bound and to `Any` | Yes, No |
| Type lambda, path-dependent type | Equality only | Yes or Unknown |
| `Unsupported`, refinement, match type | Not decided | Unknown |

Not part of the algebra **[U]**: implicit or given resolution, match-type reduction, inference, static overload resolution, capture checking.

**As built in phase 4 [V]** (E-51). `Conformance` (with three-valued `&&` and `||`), `TypeInfo`, `TypeLookup` and `TypeAlgebra` are shared code in `scala-ee-reflection-api`, on every platform. A reason of `Unknown` starts with a fixed cause and a colon (`"type constructor: scala/collection/immutable/List#: equality only"`), so causes can be counted. The rules follow the compiler's `TypeComparer` in a fixed order, documented on `TypeAlgebra`; beyond the table: `No` for a union or intersection only where the compiler's check is exactly the disjunction, `Null` against reference classes, `*:` against `TupleN` `Unknown`. The built-in classes (`Any`, `Matchable`, `AnyVal`, `Object`, `Null`, the primitive value classes) carry their own type information. Conformance needs the skeleton of 6.5 for every class that is not described, and answers `Unknown` with the cause `no type information` without one (D1 of phase 4), which is what signature skeletons (6.5) remove. Against the compiler as oracle, 52,900 ordered pairs over 230 types gave no disagreement; `Unknown` was 3.6 % with the type information of every corpus class and 35.6 % with described classes only, the largest causes type constructors and lambdas compared by equality (799 and 440 of 1,904) and refinements (458). The type conversion follows an F-bound's `LazyRef` by dealiasing, so `<T extends Comparable<T>>` converts to `Comparable[T]` instead of `Unsupported` (D2 of phase 4); such members stay not invocable until 6a-T (6.10).

### 6.9 Erasure and run-time classes

`Type` is purely symbolic and carries no `java.lang.Class`. Run-time class tokens are attached where a value flows: `ClassDescriptor.runtimeClass`, `Parameter.runtimeClass`, `Property.runtimeClass`. They are class literals in generated code. They serve instance checks, argument validation and the mapping from a value to its descriptor (`getClass`).

The token of a parameter or property is the erased JVM class of its type as the compiler computes it (`Symbol.signature`), with two exceptions: for a value class it is the value class itself, because arguments travel boxed through `Any`, and for a by-name parameter it is `scala.Function0` (10.3). Observed erasures **[V]** (E-22, E-25): a union erases to the first common Java class or interface of its members (`String | StringBuilder` to `CharSequence`, `ArrayList | LinkedList` to `Serializable`, `Int | String` to `Object`), an intersection to its first member, an opaque type to the erasure of its underlying type, `Array[A]` with an unbounded `A` to `Object`, a value class over a type parameter to the box of its argument (`GenericVC[Int]` to `java.lang.Integer`). `Symbol.signature` gives `[D` for `Array[V]` of a value class `V` over `Double`, where the back end emits `[L…V;`, and carries no result type for parameterless members **[V]** (E-25); where a JVM descriptor was needed (the proxy keys of phase 5, gone since ABI 4) the generator erased such types itself. Primitive tokens such as `int` are validated through their box classes, because `int.class.isInstance` is false for every value **[V]** (E-19).

### 6.10 Coverage of the brief's type list

| Feature | Representation | Algebra | Full descriptor and invocation | Phase |
|---|---|---|---|---|
| Classes, traits, objects | `Class`, `Singleton` | Nominal | Yes | AP0, 1 |
| Case classes | `Class` + modifiers | Nominal | Yes, including `copy`-based update | 1 |
| Enums | `Class`, cases as `Singleton` or `Class` | Nominal | Yes, `cases`, `valueOf` | 1 |
| Primitive types | `Class` | Exact | Boxing rules (10.3) | AP0 |
| Parameterized types | `Applied` | Variance-aware | n/a | AP0 |
| Generic type parameters, bounds, variance | `Param`, `TypeParameter` | Bounds used | Erased instantiation (10.5) | 1 |
| Inheritance hierarchies | Stored base types | `baseType` | Inherited members | 1 |
| Java types | Same model, origin flag | Nominal | Public members; statics | 2 |
| Type aliases | Dealiased | n/a | n/a | 1 |
| Union, intersection types | `Union`, `Intersection` | Sound subset | Parameters accepted | 4, done (E-51) |
| Wildcard types | `Wildcard` | Bounds | n/a | 4, done (E-51) |
| Opaque types | `Opaque` | Nominal | Values pass through; a result or property of an opaque type is readable, a parameter of one not invocable until 6a-T (RR-20) | 4 (E-51); parameters 6a-T |
| Singleton types | `Singleton`, `Constant` | Widening | n/a | 4, done (E-51) |
| Higher-kinded types | `Lambda` with `Bound`, higher-kinded `TypeParameter` | Equality only | Methods with higher-kinded bounds not invocable **[U]** until 6a-T | 4 (E-51); invocation 6a-T |
| Path-dependent types | `Member` | Equality only | Inner classes of class instances not described **[U]** | 4, done (E-51) |
| Match types, refinements, recursive types | `Unsupported` | Unknown | Member not invocable if in its signature | **[U]** |
| F-bounded type parameters | `Param` with a bound that mentions it; converted since phase 4 (`<T extends Comparable<T>>` to `Comparable[T]`) | Bounds used | Members not invocable **[U]** until 6a-T (D2 of phase 4) | 4 (E-51); invocation 6a-T |

---

## 7. Public API design

### 7.1 Entry points

```scala
package com.anjunar.scalaee.reflection

object Reflection:
  def registry: ClassRegistry
  def of[T](using TypeToken[T]): ClassDescriptor[T]            // UnknownTypeException if not registered
  def find[T](using TypeToken[T]): Option[ClassDescriptor[T]]
  def ofInstance(value: AnyRef): Option[ClassDescriptor[?]]     // by value.getClass; for a singleton enum case, its enum
  def typeOf[T](using token: TypeToken[T]): Type

final class TypeToken[T](val tpe: Type)
object TypeToken:
  inline given derived[T]: TypeToken[T] = ${ internal.quoted.TypeTokenMacro.derive[T] }
```

`TypeToken` derivation rules: a concrete type is converted completely. For an abstract type parameter the macro summons a `TypeToken` from scope and composes it (`def load[T: TypeToken] = Reflection.of[T]`). If none is in scope, compilation fails; the macro never erases silently. Wildcards are supported (`TypeToken[Repository[?]]`).

### 7.2 Descriptors

```scala
trait AnnotatedElement:
  def declaredAnnotations: Seq[Annotation]                      // written on this element (8.4)
  def annotations: Seq[Annotation]                              // effective: declared, then inherited (8.7)
  def annotation[A: TypeToken]: Option[A]                       // nearest occurrence in the effective view
  def annotationsOf[A: TypeToken]: Seq[A]                       // every occurrence, nearest first
  def findAnnotation[A: TypeToken]: Option[Annotation]          // structural view of annotation[A]
  def isAnnotated[A: TypeToken]: Boolean

trait ClassDescriptor[T] extends AnnotatedElement:
  def id: SymbolId
  def name: String
  def fullName: String
  def binaryName: String
  def packageName: String
  def kind: ClassKind                    // Class, Trait, Object, Enum, EnumCase, JavaClass, JavaInterface, JavaEnum, JavaRecord
  def modifiers: Modifiers               // isAbstract, isFinal, isSealed, isCase, isOpen, isValueClass
  def visibility: Visibility
  def runtimeClass: Class[T]

  def typeParameters: Seq[TypeParameter]
  def tpe: Type                          // applied to its own type parameters
  def superTypes: Seq[Type]              // declared parents
  def baseTypes: Seq[Type]               // the class itself, then its base classes in linearisation order, ending in Object, Matchable, Any
  def baseType(base: ClassDescriptor[?]): Option[Type]
  def typeArgumentsOf[B: TypeToken]: Option[Seq[Type]]
  def isSubclassOf(other: ClassDescriptor[?]): Boolean

  def constructors: Seq[Constructor[T]]
  def primaryConstructor: Option[Constructor[T]]
  def properties: Seq[Property[T, ?]]
  def property(name: String): Option[Property[T, ?]]
  def methods: Seq[Method[T]]
  def methodsNamed(name: String): Seq[Method[T]]
  def method(name: String, parameterTypes: Type*): Option[Method[T]]   // static selection of an overload
  def resolveMethod(name: String, arguments: Seq[Any]): Method[T]      // dynamic selection (10.4)
  def fields: Seq[Field[T, ?]]           // declared, then the non-private fields of described base classes (below)
  def declared: DeclaredMembers[T]       // the same queries, restricted to members declared here

  def companion: Option[ObjectDescriptor[?]]
  def enclosing: Option[ClassDescriptor[?]]
  def nested: Seq[ClassDescriptor[?]]
  def sealedChildren: Seq[ClassDescriptor[?]]   // described direct children, in the compiler's order (below)

  def isInstance(value: Any): Boolean
  def newArray(length: Int): Array[T]    // statically typed array creation in generated code, where generated (below)
  def proxyShape: Option[ProxyShape]     // section 11

trait TraitDescriptor[T]  extends ClassDescriptor[T]
trait ObjectDescriptor[T] extends ClassDescriptor[T]:
  def instance: T
  def companionClass: Option[ClassDescriptor[?]]
trait EnumDescriptor[T]   extends ClassDescriptor[T]:
  def cases: Seq[EnumCase[T]]
  def valueOf(name: String): Option[T]   // None for a case with parameters
trait EnumCase[T]:
  def name: String
  def ordinal: Int
  def value: Option[T]                   // a singleton case
  def caseClass: Option[ClassDescriptor[?]]   // a case with parameters, a class of kind EnumCase
```

**Array creation [D]** (decision on E-34's option a): `newArray` is generated only for a class that occurs as the element type of an array in a described signature of its own module (a property, parameter or result type, nested arrays included), and for a class that carries the directive `@com.anjunar.scalaee.reflection.annotation.arrays`. For any other class `newArray` raises `NotInvocableException` naming the directive. Generated for every class, it made every array class reachable in a native image and broke the size budget (14.4) **[V]** (E-34). Limit: a class that occurs as an array element only in another module's signatures needs the directive, because its array creation lives in its own module's metadata. **[D]** That stays so; a build setting comes only on demand, in phase 3 (decision on Q-32).

**State** (E-34, E-37, E-40): phase 1 built, among others, `modifiers`, `companion`, `companionClass`, `enclosing`, `nested`, `declared`, `baseType`, `resolveMethod`, `newArray` and the enum descriptors; phase 1b `fields` (also on `declared`), `sealedChildren` and `TraitDescriptor`, a descriptor of that type for every class of kind `Trait`; phase 2 the descriptors of Java classes, of kinds `JavaClass`, `JavaInterface`, `JavaEnum` and `JavaRecord` (7.4). `ClassKind` in the code also has `JavaAnnotation`, which is never produced, because Java annotation interfaces are not described (ADR-022) **[V]** (E-40); whether to remove it is open **[Q-36]**. `proxyShape` came with phase 5 (decision on Q-33; 11.6, E-45).

**Fields and sealed children [V]** (E-37):

* `fields` lists the class's own fields, then the non-private fields of described base classes in linearisation order, each once, with types as seen from the class. An overriding `val` does not hide the field of the `val` it overrides: both are storage. Private fields of a base class are not inherited.
* `sealedChildren` lists the described direct children in the compiler's order (`Symbol.children`, also the order of `Mirror`), an object as its object descriptor. Children that are not described, such as a local class, are left out, and so is the compiler's entry of the sealed class itself among its children when it has a local child. For an enum it lists only the cases with parameters; singleton cases are values (`cases`).

### 7.3 Members

```scala
trait Member extends AnnotatedElement:
  def id: SymbolId
  def name: String
  def declaringClass: ClassDescriptor[?] // for a member flattened from an ancestor without descriptor: the first described subclass
  def visibility: Visibility             // Public, Protected, Private
  def isInherited: Boolean               // true also for a flattened member

trait Property[T, V] extends Member:
  def tpe: Type                          // as seen from the owning descriptor (below)
  def runtimeClass: Class[?]
  def kind: PropertyKind                 // Val, Var, LazyVal, Def, JavaBean, JavaRecordComponent, JavaField
  def isWritable: Boolean
  def get(target: T): V
  def set(target: T, value: V): Unit     // ReadOnlyPropertyException if not writable
  def setAny(target: T, value: Any): Unit // dynamic variant: validates the value's run-time class first
  def isUpdatable: Boolean               // immutable update through copy
  def updated(target: T, value: V): T
  def updatedAny(target: T, value: Any): T
  def constructorParameter: Option[Parameter]
  def typed[W: TypeToken]: Option[Property[T, W]]

trait Field[T, V] extends Member:        // declared storage: metadata only, read and written through its property
  def tpe: Type
  def isMutable: Boolean
  def isLazy: Boolean
  def isStatic: Boolean

trait Executable extends Member:
  def typeParameters: Seq[TypeParameter]
  def parameterLists: Seq[ParameterList]
  def parameters: Seq[Parameter]         // flattened
  def invocability: Invocability         // Invocable | NotInvocable(reason)

trait Constructor[T] extends Executable:
  def isPrimary: Boolean
  def newInstance(args: Any*): T
  def newInstanceWith(args: Arguments): T

trait Method[T] extends Executable:
  def returnType: Type
  def modifiers: MethodModifiers         // isAbstract, isFinal, isOverride, isInline, isExtension, isInfix
  def overridden: Seq[Method[?]]
  def invoke(target: T, args: Any*): Any
  def invokeWith(target: T, args: Arguments): Any

final case class ParameterList(kind: ParameterListKind, parameters: Seq[Parameter])   // Regular, Using, Implicit

trait Parameter extends AnnotatedElement:
  def name: String
  def index: Int                         // position in the flattened parameter sequence
  def tpe: Type
  def runtimeClass: Class[?]
  def hasDefault: Boolean
  def isByName: Boolean                  // the argument is a scala.Function0 (10.3)
  def isRepeated: Boolean

trait TypeParameter extends AnnotatedElement:
  def name: String
  def index: Int
  def variance: Variance
  def lowerBound: Type
  def upperBound: Type
  def typeParameters: Seq[TypeParameter] // non-empty for higher-kinded parameters
  def ref: Type.Param
```

`Arguments` carries positional or named arguments; `Arguments.Omitted` marks an argument to be filled by the generated default getter (10.3).

**Argument arrays [D]** (decision on Q-25): a varargs call such as `invoke(target, a, b)` hands its argument array to the dispatcher without a copy. A caller that passes its own array with `arr*` must not change it during the call (10.3).

**No `isAccessible` [D]** (decision on Q-26): non-public members are described only through the class author's accessor (10.6), so every described member can be operated on; `Member` has no `isAccessible`.

**Fields and constructor parameters [V]** (E-37): a constructor `val` or `var` and a body `val`, `var` or `lazy val` have a field; a plain constructor parameter, a `def`, an abstract `val` and an `inline val` have none. A field has the visibility of its property, so private fields exist exactly where `derives PrivateAccess` describes private members (ADR-027); `@scala.annotation.static` makes it static. Its annotations are the occurrences whose site is `Field` (8.4): an annotation on a constructor `val` stays on the parameter, unless it targets the field (`@(Column @field)`), and one that targets the getter (`@(Tag @getter) val`) is not the field's, as it was in phase 1b **[V]** (E-40). Fields have no override relation, so their effective annotations are the declared ones (8.7). `Property.constructorParameter` is the primary constructor's parameter of the property's name, in any clause; none for a body `val` or where the primary constructor is not described; an inherited property's is its declaring class's.

**Types as seen from the descriptor [V]** (E-34): the property, parameter and result types of an inherited member are substituted with the base type's arguments; the bounds of a method's own type parameters are not, and the run-time class checked is the erasure in the declaring class.

Usage, as in the brief:

```scala
val descriptor = Reflection.of[User]
val property   = descriptor.property("name").get
val name       = property.get(user)
property.set(user, "Alice")
```

Without a statically known value type the property has type `Property[User, ?]`; `get` then returns `Any` and `set` needs `typed[String]` or the dynamic variant `setAny`, which validates the value's run-time class.

### 7.4 Semantics of the brief's member categories

| Topic | Semantics | Marker |
|---|---|---|
| Read-only and writable properties | A property is a named member read without arguments: `val`, `var`, `lazy val`, parameterless `def`, constructor `val`/`var`, Java bean accessors, record components, public Java fields. It is writable for `var`, for a getter with a matching `name_=` setter, and for Java setters or non-final fields. `kind` tells stored from computed. | **[D]** |
| Immutable objects | Case-class properties are updatable: `updated` calls the public `copy` when the class's one parameter clause has a default for every parameter; otherwise the property is not updatable (R110) **[V]** (E-34). | **[D]** |
| Public, protected, private | Only public members are described by default. Private and protected members that a class declares are described and invocable when its author opts in with `derives PrivateAccess` (10.6); `Member.visibility` tells them apart. Without the opt-in they are not described **[V]** (E-31). Private members of a described base class are not inherited; protected ones are, and operate through the base class's accessor **[V]** (E-34). | **[D]** ADR-008, ADR-027 |
| Inherited members | `properties` and `methods` include inherited members with types as seen from the descriptor's class (7.3). Descriptors store declared members only; those of described base classes are resolved at run time from their descriptors, in linearisation order with the base type's arguments substituted, and cached, so every caller sees the same member objects. Members of ancestors that have no full descriptor are flattened into the first described subclass by the generator; a member overridden in an intermediate ancestor is flattened once. Members of `Any`, `AnyRef`, `Object` and `Product` are excluded by default. **[V]** (E-34). Fields are inherited in the same way, but an overriding `val` does not hide the field it overrides (7.2, E-37). Limits of flattened members: a generic one is described with its own type parameters but not invocable, its defaults are not filled (R109), and one overloaded with a method of another owner with as many parameters in its first clause is not invocable, because the dispatch call could be ambiguous. **[D]** This rule stays as built, with these limits (decision on Q-31); in 1.0 it is final. Phase 4 was to replace the copies of large library ancestors by skeleton types; it found the term "skeleton" used for three things and stopped before building them (E-51, D11). **[D]** After 1.0, as an opt-in build setting, a **library descriptor** replaces the copies: a full descriptor of the ancestor, generated once by the first module with a described subclass, in that module's generated package, resolved like an adopted class (6.5, 9.6; decision P3 of 2026-12-03, 18). Flattening the standard library's collection members tripled the encoded specifications of scalatest-core (E-34); scalatest-core's member text is 79 % copies (E-51). | **[D]** ADR-012 |
| Overloaded methods | Each overload is its own `Method` with its own `SymbolId`. `methodsNamed` returns all. A helper selects by parameter types. Dynamic resolution by run-time argument classes is explicit and fails on ambiguity (10.4) **[V]** (E-34). | **[D]** |
| Default parameters | `Parameter.hasDefault`; omitted arguments are filled by generated default getters, including defaults that depend on earlier parameters and clauses, and defaults of a `using` clause **[V]** (E-34). | **[D]**; defaults are detectable **[V]** (E-2) |
| Multiple parameter lists | `parameterLists` keeps the structure; invocation takes the flattened arguments. | **[D]** |
| Contextual parameters | `using` and implicit lists are marked by `ParameterList.kind`. Dynamic invocation requires their values to be passed explicitly. No given resolution at run time. | **[D]**, **[U]** for resolution |
| Generic methods | Invoked with type parameters instantiated to their upper bounds. Methods with F-bounded or higher-kinded bounds are not invocable at first. | **[D]**, partly **[U]** |
| Extension methods | Described on the object or class that defines them, flagged `isExtension`, receiver is the first parameter. An index "extensions for type X" is not provided at first. | **[Q-8]** |
| Scala objects | `ObjectDescriptor.instance` returns the singleton; methods are invoked with it as target. An object nested in an object is its own descriptor (`nested`), not a property of the enclosing object **[V]** (E-34). | **[D]** |
| Companion objects | Linked through `companion` and `companionClass`. Compiler-synthesised companions that only hold default getters are not described **[V]** (E-1 shows them as synthetic). | **[D]** |
| Java interoperability | Java classes, interfaces, enums and records use the same descriptors, with `kind` `JavaClass`, `JavaInterface`, `JavaEnum` or `JavaRecord`; every interface is abstract. Public constructors are invocable, those of an abstract class described and not invocable; for a record the canonical constructor is `primary`. Public instance methods are invocable through the generated dispatcher, with overloads in declaration order, varargs as one `Seq`, generic methods at their upper bounds; F-bounded ones are described and not invocable (R101), as for Scala. Bean accessors (`getX`, `isX` for `boolean`, named as `java.beans.Introspector` names them, writable with a matching `setX`) and record accessors are properties of kind `JavaBean` and `JavaRecordComponent`, not also methods, as for Scala properties; a record component's `constructorParameter` is the canonical constructor's parameter, and javac's `equals`, `hashCode` and `toString` of a record are left out, as a case class's. Public fields are properties of kind `JavaField`, writable unless `final`, with a `Field`; where a field and a bean property share a name, the bean property is described and the field reported (R116). **[D]** Static members appear as members of an `ObjectDescriptor` of kind `Object`, a synthetic companion whose `instance` is a runtime marker (no Java object exists), whose members accept any non-null target, whose run-time class is the Java class and whose binary name `p.C$` names no JVM class (decision on P5 of phase 2). Enum constants are the enum descriptor's `cases`. Java and Scala classes that extend a described Java class inherit its members as from a Scala base, but Java members record no override references, so `Method.overridden` is empty for them and a Scala member that overrides a Java one inherits no annotations from it. Parameter names come from the class file's `MethodParameters` (javac `-parameters`), except for generic methods, for which the class-file reader of Scala 3.9.0 gives `x$0` **[V]** (E-40). Found by their class files (9.1). | **[D]**; **[V]** (E-40) |
| Inline methods | Described, not invocable. | **[U]** at first |
| Nested classes, enum cases | Classes, traits and objects nested in objects, at any depth, and enum cases are described: singleton cases through `EnumDescriptor.cases` and the SPI entry point `enumCase`, cases with parameters as classes of kind `EnumCase` nested in the compiler-generated companion **[V]** (E-34). | **[D]** |
| Top-level definitions | The synthetic wrapper object of top-level definitions (`<file>$package`) is not described. | **[U]** at first |
| Inner classes of class instances, local and anonymous classes | Not described. | **[U]** |

### 7.5 Error model

All failures are subclasses of `ReflectionException`: `UnknownTypeException` (names the reflection plugin and the modules found, and says when no metadata module was found), `MemberNotFoundException`, `ReadOnlyPropertyException`, `ArgumentCountException`, `ArgumentTypeException`, `AmbiguousOverloadException`, `NotInvocableException` (carries the reason recorded at build time **[V]**, E-24), `AnnotationInstanceUnavailable`, `MetadataAbiException` (an unsupported ABI version, a malformed specification, a stale private accessor; 9.3, 10.6), `RegistryConflictException`, `UnregisteredProxyShapeException` (also for a class without an intercepted subclass, with the recorded reason). `UnmappedProxyMethodException` of phase 5 is removed: a generated proxy overrides exactly the members of its list, and `ErrorModelSuite` checks that the class no longer exists **[V]** (E-50, milestone 4).

Messages are built only when an exception is thrown; their content and the order of the checks are pinned by a test (`DescriptorCallSuite`) **[V]** (E-29). Every exception that phase 1 can raise is raised by at least one check with its documented message **[V]** (E-34); the two proxy exceptions, `UnregisteredProxyShapeException` and `UnmappedProxyMethodException`, came with phase 5 and are raised by its checks **[V]** (E-45). **[D]** `InaccessibleMemberException` is not part of the error model: since ADR-027 no member is described without its accessor, so it could not be raised (decision on Q-30); no such class exists in `scala-ee-reflection-api` or `scala-ee-reflection-runtime` (it existed only in the AP0-R spike), and a unit test pins its absence **[V]** (E-37).

Exceptions thrown by the invoked code propagate unchanged. There is no equivalent of `InvocationTargetException` **[D]** ADR-014.

### 7.6 Statically typed access

* `Property[T, V]`, `Constructor[T]` and `Method[T]` are typed in the owner. `typed[W]` adds the value type after a run-time check of equality between the canonical `Type` of `W` and the property's type as seen from the descriptor; the result is the property itself. There is no conformance before phase 4, so `typed[Any]` of a `String` property is `None` **[V]** (E-37).
* Fully static handles through a call-site macro, for example `Reflection.property[User](_.name): Property[User, String]` with unboxed access, are planned for phase 6 **[E]**.

### 7.7 Immutability and thread safety

Descriptors, types and the registry are immutable after publication. Lazily computed views (inherited members, effective annotations, indexes) are published through final or volatile fields or JVM class initialisation; two threads may assemble the same view, and the results are equal **[V]** (E-31). The runtime and generated code do not use `lazy val` (13.1).

---

## 8. Annotation model

Only Scala annotations are part of the model **[D]** ADR-022. Framework annotations are Scala classes that extend `scala.annotation.StaticAnnotation` and declare their parameters as `val`:

```scala
final class Entity(val table: String = "") extends scala.annotation.StaticAnnotation
```

Java annotations on described elements (`@Deprecated`, annotations of Java libraries) are not extracted; the generator lists every one it sees, as R103 and at the end of its `--report` output with element, annotation class and position, so that nothing is dropped unnoticed, and `reflectionReport` shows that list (12.2, E-42). The Scala annotations that the class-file reader adds to Java classes (`scala.deprecated` next to `java.lang.Deprecated`, `scala.transient` for the varargs flag) are neither listed nor modelled. Annotations on parameters of Java methods cannot be listed, because the compiler does not read them (E-4, E-8) **[V]** (E-40).

### 8.1 Dual representation

**Decision [D] ADR-011:** an annotation is always available as structural data and, where possible, additionally as a typed instance.

```scala
trait Annotation:
  def annotationType: SymbolId
  def data: AnnotationData                     // structural part: annotationType, names, values
  def site: AnnotationSite                     // where the occurrence sits (below)
  def targets: Seq[SymbolId]                   // the declared target meta-annotations, such as @field (8.4)
  def source: SymbolId                         // the class or member that declares this occurrence; for a parameter, its executable (8.7)
  def isInherited: Boolean                     // false for every element of declaredAnnotations
  def values: Map[String, AnnotationValue]     // explicit arguments and known defaults (below)
  def isExplicit(name: String): Boolean
  def metaAnnotations: Seq[Annotation]         // annotations on the annotation class (8.5)
  def instance: Option[Any]                    // typed instance, if one could be generated

enum AnnotationSite:
  case Class, Constructor, ConstructorParameter, Field, Getter, Setter, Method, Parameter, Type, TypeParameter

enum AnnotationValue:
  case Bool(value: Boolean)
  case Integral(value: Long, width: IntegralWidth)       // Byte, Short, Char, Int, Long
  case Floating(value: Double, isFloat: Boolean)
  case Str(value: String)
  case ClassRef(tpe: Type)                               // classOf[X]
  case EnumCase(enumType: SymbolId, name: String)
  case Arr(elements: Seq[AnnotationValue])
  case Nested(annotation: AnnotationData)
  case Unevaluated(source: String)                       // expression outside the supported subset
```

`AnnotationData(annotationType, names, values)` is a case class with structural equality; it is what `Type.Annotated` and `Nested` hold. `names` are the parameters of the constructor that the occurrence calls, in their order: TASTy holds the arguments reordered to that order, and the order in which they were written is not recoverable **[V]** (E-21). For an occurrence written through a secondary constructor they are that constructor's parameters, not the primary constructor's: `@specialized(Int, Long)` calls `this(types: Specializable*)` and is `specialized(types = Arr(Int, Long))` **[V]** (E-40, section 17).

**As built [V]** (E-40):

* **Sites.** The site is decided by the symbol an occurrence sits on and by its targets: `Class`, `Constructor` (an annotation on a constructor, such as `@Inject def this(...)`, which `Method` would misname; decision on P2 of phase 2), `ConstructorParameter`, `Method`, `Parameter` and `TypeParameter`; for a property the sites of 8.4. `Type` is defined and not produced: annotated types become `Type.Annotated`, which the type conversion produces since phase 4, with the structural `AnnotationData` of 8.6 and no typed instance (6.3; E-51). The annotation data of types and of declarations are converted by two implementations of 8.6's subset; one code path is a later clean-up (D6 of phase 4).
* **Stable objects.** `AnnotationValue` has no case for an object. **[D]** A stable object as an argument is `EnumCase(enumType = the object's SymbolId, name = its simple name)`, recognisable by the `SymbolId` ending in `.`, and stays so within format 2: a new value case would be a value tag that a reader of format 2 cannot skip, so `AnnotationValue.ObjectRef` is added only together with another reason to raise the format version (decision on P1 of phase 2). Scala enum cases and Java enum constants are `EnumCase(enum class, case)`.
* **Known defaults.** `values` holds the explicit arguments and the defaults the build could read; `isExplicit` tells them apart. Defaults are read from the default getters' bodies of annotation classes that a module with the plugin compiles, recorded once on the annotation class's own descriptor, and merged at run time from that descriptor on first use of `values`. For classes from the class path the inspector has no default-getter bodies, so **[D]** the defaults of an annotation class without descriptor are unknown and `values` holds only the explicit arguments: framework annotations, the case that needs defaults, are compiled with the plugin (decision on P3 of phase 2). A default outside the subset of 8.6 is unknown as well; the typed instance still gets the compiler's default. Before phase 2 `values` held the explicit arguments only. As built, the runtime merges the defaults of the primary constructor, also into an occurrence written through a secondary constructor, whose parameters are different ones: its `values` then show the primary constructor's defaults beside the secondary constructor's arguments **[V]** (E-40, section 17). **[D]** Every occurrence will record which constructor it calls, as an extension record that a reader of format 2 skips, and the runtime then fills `values` with the defaults of that constructor (decision on P8 of phase 2). Not built yet: it comes with the next change of the annotation records.

`AnnotatedElement.annotation[A]` returns the typed instance. If the annotation is present but no instance could be generated, the generator has already reported it at build time and the call throws `AnnotationInstanceUnavailable`; it does not return `None`, because `None` would mean "not annotated". `findAnnotation[A]` and `isAnnotated[A]` always work structurally.

### 8.2 Typed instances

Scala annotations are ordinary classes. Generated code re-instantiates them: `new Entity(table = "users")`. Only explicitly written arguments are emitted, as named arguments, so the compiler applies the defaults. An argument counts as explicit if its tree is not a default-getter call, which is how TASTy represents an omitted argument **[V]** (E-2, E-21). Without this rule, adding a parameter with a default to an annotation class would invalidate every existing use. Without `val` parameters an instance carries no readable state and only the structural view is useful. For annotation classes marked `@reflect` (framework annotations) the generator therefore enforces the rules above: an annotation class that does not extend `StaticAnnotation`, or has a parameter that is not a `val`, fails the build with a diagnostic.

**As built [V]** (E-40): `@reflect` is `com.anjunar.scalaee.reflection.annotation.reflect`. For an annotation class marked with it that the module compiles, the generator reports R115 as an error when the class does not extend `StaticAnnotation` or a parameter of its primary constructor is not a public `val` (a plain parameter, a `var`), each with its position; at every use, in any module, an argument outside the subset of 8.6 is R102 as an error. An error fails the generator after the diagnostics are written; nothing else is written. Since the merge of phase 3, R115 applies to annotation classes, those that extend `scala.annotation.Annotation`: `@reflect` on any other class makes it a discovery root of the `Annotated` scope (9.1) instead of an error **[V]** (E-42). That reading of 8.2 and 9.1 together is the phase-3 report's and awaits the owner's confirmation **[Q-38]**. Typed instances exist for every argument form of 8.6: enum cases and objects by path, arrays as `Array(...)`, compiled to `anewarray` or `newarray` without a `ClassTag`, varargs as `name = Seq(...)*`, nested annotations as nested `new`.

**Constructor selection [V]** (E-40, section 17). Generated code writes `new A(name = value, …)` and lets the compiler select the constructor, so a typed instance is generated only where that call selects the constructor the occurrence calls, and the argument names follow that constructor (8.1). That is so in two cases: a call of the primary constructor with one parameter list that no other constructor accepts, judged by parameter names and, for literal values, by the types a literal can take (`String`, `Boolean`, the numeric types, `Class`, `scala.Symbol`), any other parameter type counting as a candidate; and a call without arguments of any public constructor, because `new A()` is what the use site wrote. Otherwise the occurrence keeps its structural data and gets no typed instance (`AnnotationInstanceUnavailable`), and R102 names the reason and the constructor; an occurrence that nests such an annotation loses its instance too. The rule is conservative: where the compiler would resolve an overload by types beyond those of literals, the generator gives up and reports R102. Phase 2 had assumed that every occurrence calls the primary constructor with one parameter list; generated code for `@specialized` on type parameters then failed to compile, a constructor with two parameter lists was written as one, and an overload with a same-named parameter of a wider type compiled but built a different instance. The fixture `p2.Overloads` and check 25 cover these forms, and the negative check requires the eight R102 warnings and no `new` for those occurrences.

### 8.3 What the compiler front-end provides

| Aspect | Scala annotations |
|---|---|
| Retention | Classes extending `StaticAnnotation` are stored in TASTy **[V]** (E-2). Visibility to Java reflection is irrelevant, because nothing reads annotations at run time. |
| Arguments | Typed trees; named and positional **[V]** (E-2) |
| Default values | An omitted argument appears as a reference to the default getter **[V]** (E-2). The value is read from the getter's body if it is in the supported subset (8.6). The body is available only for annotation classes of the same inspector run; for classes from the class path the getter has no body, so their defaults are known only from the module that compiles them (8.1) **[V]** (E-40). |
| Type annotations | Annotated types are in TASTy; the model has them as `Type.Annotated` with structural `AnnotationData` since phase 4 **[V]** (6.3; E-51) |
| Meta-annotations | Annotations on the annotation class, readable with their arguments also for library classes from the class path, without positions **[V]** (E-40) |
| Annotations of type parameters | On the type parameter's symbol, for classes and methods **[V]** (E-40) |

For comparison, and as the reason for ADR-022: for Java annotations the compiler skips default values and annotations on parameters of Java methods, and reads type-use annotations only for nullness **[V]** (E-4, E-8). Supporting them would have required a class-file reader and generated implementations of annotation interfaces.

### 8.4 Placement and targets

An annotation written on a constructor `val` or `var` parameter is attached to the constructor parameter symbol, not to the field symbol **[V]** (E-2). Therefore:

* `Property.declaredAnnotations` is the union of the annotations on the field or getter, on the setter (of a `var`, or a user-written setter paired with a `def`) and on the primary-constructor parameter of the same name, in source order **[V]** (E-31). A case-class parameter's annotation therefore appears on the property and on the constructor parameter. `Property.annotations` adds the inherited ones (8.7).
* Each occurrence records its `site` **[V]** (E-40): one on the `val`'s own symbol is `Field` for a `val`, `var` or `lazy val` with storage and `Getter` otherwise, unless a target says otherwise; one taken from the constructor parameter is `ConstructorParameter`; one from a setter `Setter`. `Field.declaredAnnotations` are exactly the occurrences whose site is `Field` (7.3).
* `Parameter.declaredAnnotations` returns only what is written on the parameter. `Parameter.annotations` adds the annotations of the parameters at the same position in overridden methods (8.7).
* Scala's target meta-annotations (`@field`, `@getter`, `@setter`, `@param`, `@beanGetter`, `@beanSetter`) are recorded as `Annotation.targets`, the `SymbolId`s of the meta-annotation classes, and decide the site: they are recoverable from TASTy, where the annotation tree's `New` has the type `Annotated(Annotated(C, field), getter)` while `Annotation.tpe` is `C` alone **[V]** (E-40, former A-8). Without a target, and with `@param`, `@beanGetter` or `@beanSetter`, an annotation on a constructor `val` sits on the parameter, which is the compiler's choice; with `@field` or `@getter` on the `val`'s field and getter symbol, one symbol in Scala 3; with `@setter` on a constructor or body `var`, on its setter.
* The model reports sites; it does not enforce placement rules.

### 8.5 Meta-annotations, repeatable annotations

* **Meta-annotations.** For every annotation type used in a module the generator stores its meta-annotations once, transitively and cycle-safe. No full descriptor of the annotation class is needed. `Annotation.metaAnnotations` are the annotations on the annotation class, with site `Class`, `source` the annotation class, and typed instances. **[V]** (E-40): for an annotation class with a descriptor they are its declared class annotations, stored once in its own specification. **[D]** For one without a descriptor (a library compiled without the plugin, the Scala standard library) they are stored once per module that uses it: in the specification of the first class that uses it, directly or through the closure, with the module index naming the carrier and the meta-annotation classes; two modules that use the same library annotation class both store them. They are few, and a type table in the module index would grow the index format for little (decision on P4 of phase 2). The closure visits every annotation class once, so cycles end **[V]** (E-40). Java annotation classes are not modelled (ADR-022).
* **Stereotypes.** `registry.annotatedWith[A]` matches the effective class annotations of 8.7. `registry.metaAnnotatedWith[A]` also matches classes carrying an annotation that is itself annotated with `A`, transitively; it is computed from the module indexes alone, without decoding a specification, and covers annotation classes without descriptor through the index entries above **[V]** (E-40).
* **Inheritance.** Annotations are inherited across classes, traits, override chains and parameters, with provenance: 8.7 and ADR-025.
* **Repeatable.** Scala allows the same annotation several times on one element, as with repeated `@throws`. `annotationsOf[A]` returns all occurrences: the declared ones in source order, then the inherited ones in the order of 8.7. No container annotations exist. `Symbol.annotations` lists the annotations of an element in reverse source order (E-25); the generator sorts them by the start of the annotation tree, with the reverse order as fallback where a tree has no position **[V]** (E-31).

### 8.6 Supported argument expressions

Literals; `classOf[T]`; references to enum cases and to stable objects; arrays and varargs of these; nested annotation instantiations; named and default arguments. A reference to a constant (`weight = Limits.Max`) counts as a literal: it arrived folded to its value in AP0 **[V]** (E-21), and in phase 2's experiment a reference to a `final val` arrived unfolded, with the constant type as its type; the extractor reads both as a literal **[V]** (E-40). Named arguments of a nested annotation written out of order (`new Entity(level = Level.High, weight = 3)`) arrive as a block that binds each argument to a local `val`, omitted ones as default-getter references in those `val`s **[V]** (E-25); the extractor resolves the block, and a default-getter reference in it is an omitted argument **[V]** (E-40). Anything else is stored as `AnnotationValue.Unevaluated(source)`, a build warning (R102) is reported with the source position, and no typed instance is generated for that annotation occurrence: `annotation[A]` throws `AnnotationInstanceUnavailable`, while `findAnnotation[A]` and `isAnnotated[A]` work **[V]** (E-40). For annotation classes marked `@reflect` it is a build error instead, because a framework relies on the value. Every form of this section is built, with a structural value and a typed instance **[V]** (E-40). An occurrence whose constructor the generated call would not select is handled in the same way: its arguments are kept as structural data under the parameter names of the constructor it calls, it gets no typed instance, and R102 names the reason (8.2) **[V]** (E-40, section 17).

### 8.7 Effective annotations: inheritance and aggregation

**Decision [D] ADR-025.** Annotations are collected across the complete inheritance hierarchy: classes, abstract classes and traits, and for members across the complete override chain, also where the implementation does not repeat them. Aggregation belongs to the shared canonical model: it is identical on every target platform. Java's `@Inherited` semantics are not used.

Every annotated element offers two views (7.2): `declaredAnnotations`, what is written on the element itself, and `annotations`, the effective view, which is the declared annotations followed by the inherited ones.

| Element | Declared | Effective, in order of precedence |
|---|---|---|
| Class, trait, object | Annotations written on the class | Declared, then those of each base class in linearisation order (`baseTypes`), every base class once |
| Method | Annotations written on the method | Declared, then those of every method it overrides, in the order of the compiler's override chain (`Symbol.allOverriddenSymbols`), which is the linearisation order of their owners |
| Parameter of a method | Annotations written on the parameter | Declared, then those of the parameter at the same position (parameter list, index within the list) of every overridden method, in the same order |
| Property | The sites of 8.4 | Declared, then those of every getter it overrides, in the same order. **[D]** Setter override chains are not followed (decision on Q-27); an annotation written on a trait `var` sits on its getter **[V]** (E-31). To be revisited when a framework needs setter chains |
| Constructor, constructor parameter, field, type parameter | Annotations written on the element | The same as declared: constructors, fields and type parameters have no override relation |

Rules:

* **Override relation.** Taken from TASTy, not from names or erased signatures: `allOverriddenSymbols` keeps unrelated overloads apart, follows generic substitution (`save(s: String)` overrides `Repo[T].save(t: T)`), `using` lists and generic methods, and relates a `val` to the `def` it overrides **[V]** (E-23).
* **Parameters by position, never by name.** An overriding method may rename its parameters; in E-23 one parameter is called `z`, `r`, `l` and `x` along one chain **[V]**.
* **Diamonds.** The linearisation lists every base class once, so a trait reached along two paths contributes its annotations once **[V]** (E-23). Equal annotations on two different ancestors are two occurrences with different provenance.
* **Precedence.** The element itself first, then the order of the table, so that the nearest declaration wins, as it does for the method that a call executes. `annotation[A]` and `findAnnotation[A]` return the nearest occurrence; `annotationsOf[A]` returns every occurrence, nearest first. Argument values of different occurrences are never merged.
* **Repeatable annotations.** All occurrences on every level are kept.
* **Provenance.** Every `Annotation` records the element that declares it (`source`) and whether it is inherited (8.1).
* **Opt-out.** An annotation whose class carries the meta-annotation `com.anjunar.scalaee.reflection.annotation.notInherited` appears only in `declaredAnnotations`. The author of the annotation decides, not Reflection, which keeps the model domain neutral (G9). Frameworks with rules of their own use `source` and `declaredAnnotations`; Bean Validation, for example, forbids parameter constraints that an overriding method adds.
* **Excluded.** Annotations the compiler adds for itself, such as `SourceFile` (`scala.annotation.internal`), are never part of the model **[V]** (E-23). Java supertypes contribute no annotations (ADR-022) but remain part of the chain.

Where it is computed:

* **Build time.** The generator stores the declared annotations of each described class and member and, for every property and method, references to the members it overrides, in the order of `allOverriddenSymbols`. A reference is recorded where the overridden member's owner has a descriptor and describes the member. The additions are extension records of format 2 (10.9); a class that inherits nothing is encoded byte for byte as before **[V]** (E-31).
* **Run time.** The effective views are assembled from the descriptors of the ancestors on first use and cached, like inherited members (ADR-012). A changed annotation on a described ancestor in another module therefore takes effect without regenerating the modules that depend on it. Typed instances of inherited occurrences come from the declaring class's metadata.
* **Ancestors without a descriptor** (outside the discovery scope, or in a library without metadata): the generator copies their inheritable annotations into every described class whose linearisation or override chain contains them, member annotations into the overriding member and parameter annotations into the parameter at the same position, each copy with `source` naming the ancestor **[V]** (E-31). A copy has the site of the kind of element it was copied into (`Class`; `Getter` for a property, also where the ancestor declared it on a stored `val`; `Method`; `Parameter`) and no targets **[V]** (E-40). Each descriptor thus assembles its view alone. Copies get typed instances numbered after every declared one. "Has a descriptor" means described in the same generator run, or listed in a build manifest on the dependency classpath (9.2); until phase 3 the test was a `<binary name>$$Reflection.class` next to the class (E-31), and the manifest replaced it **[V]** (E-42). A member that overrides a protected or otherwise undescribed member of a described ancestor gets copies instead of a reference.
* **Staleness.** The generator's cache key covers the content hashes of the dependency classpath (12.1), so a change to an ancestor's annotations in another module runs the dependent module's generator again; five cross-module scenarios equal clean builds **[V]** (E-31; Q-20 closed). A copy can still go stale when the run-time class path holds another version of the ancestor than the one the module was generated against, for example after dependency eviction, or when a build skips the generator (R12, R23); the run time cannot detect it. **[D]** The build manifest records a hash of each ancestor's copied annotations, and a downstream generator that sees the ancestor on its own class path compares it and warns (decision on Q-24). **[V]** (E-42): the hash is the first 16 hex digits of SHA-256 over a canonical text of the ancestor's inheritable annotations (those of the class, of its public and protected declared members and of their parameters by position, without `@notInherited` ones), so it depends on the ancestor alone; a difference is warning R120, naming the module, the ancestor and both hashes, and an error with `reflectionStrict`. A downstream module whose generator does not run, because it has no TASTy of its own, does not compare **[A]**.

Queries: `registry.annotatedWith[A]` uses the effective class annotations, computed from the module indexes alone on the first query, so that no specification is decoded; `registry.declaredAnnotatedWith[A]` uses the declared ones (9.4). The index lists the annotation classes copied into each class and the module's `@notInherited` annotation classes.

**Conformance [V]** (E-31): twelve checks with identical lines on the JVM and in a native image cover every case listed in the rules above, typed instances of inherited and copied occurrences, both queries, and the provenance of all 77 annotated elements of the fixture. Phase 2 left their lines unchanged and added `Annotation.site`, `data`, `targets` and `metaAnnotations`, `metaAnnotatedWith` and the annotations of type parameters, whose declared and effective views are the same because type parameters have no override relation **[V]** (E-40).

---

## 9. Discovery and registry architecture

### 9.1 Build-time discovery

| Category | Definition | How found |
|---|---|---|
| Owned types | Classes, traits, objects and enums compiled by the module | All `.tasty` files of the class directory; Java classes of the module by their `.class` files (below) |
| Adopted types | Classes from dependencies that carry no metadata of their own but are requested | Setting `reflectionAdopt` (globs over full names); their TASTy files copied out of the dependency (below) |
| Skeleton types | Base classes of owned and adopted types that have no metadata | Automatic closure over parents |

Not described: local and anonymous classes, compiler-synthesised companions, the synthetic wrappers of top-level definitions (`<file>$package`), non-public classes. The companion object of an enum, which holds its cases, is compiler-generated; describing enum cases therefore needs its own rule in phase 1 (E-21).

**Java classes [V]** (E-40): the generator walks the class directory, as it does for `.tasty` files, and takes every top-level class file `p/Name.class` (no `$` in `Name`, not `module-info` or `package-info`) that has no `p/Name.tasty` next to it: javac's output. It reads no class file itself: the class-file reader of the TASTy inspector gives each class's symbol, and public static nested classes are found among the members of the companion that holds the class's statics. Package-private classes are not described; a Java annotation interface is reported (R116) and not described; an inner (non-static) class is reported as R104, as for Scala. A module with Java classes and no TASTy file of its own gave the inspector nothing to start from (R116). **[D]** Such a module is described by handing the inspector a carrier TASTy file, one small file of `scala-ee-reflection-api`, at the generator's entry point (decision on P6 of phase 2). **[V]** (E-42): the carrier is `annotation/notInherited.tasty`, copied from the class path; the extractor describes only TASTy files under the class directory or the adoption directory, so the carrier is never described; without the api on the class path R116 is reported as before.

**Scope policy [D] ADR-018, default subject to [Q-2]:**

* Default: every public owned type gets a full descriptor. This is the least surprising behaviour and matches "the user must not register anything".
* Narrowing: `reflectionInclude` and `reflectionExclude` globs; `@unreflected` on a class or member.
* Widening of what a described class supports: `@arrays` asks for array creation where no signature of the module needs it (7.2); a build setting for the same purpose comes only on demand (decision on Q-32).
* Root-driven scope: `reflectionScope := Annotated` describes only classes that carry `@reflect`, or an annotation whose class carries `@reflect`, plus the types reachable from their property and method signatures. Downstream frameworks mark their own annotations (`@Entity`, `@ApplicationScoped`, `@Path`) once.

**As built in phase 3 [V]** (E-42): `reflectionScope` takes `ReflectionScope.All` (the default) or `ReflectionScope.Annotated`, the generator `--scope`. In the `Annotated` scope the roots are the admitted classes that carry `@reflect` or an annotation whose class carries `@reflect`, written on them or inherited from a base class (8.7, without `@notInherited` ones); to them come, transitively, the admitted classes of the module that the public members' signatures name (types, type arguments, aliases dealiased, objects); an enum brings its cases with parameters. Ancestors of a root are not added: their members and annotations reach the root as those of an ancestor without descriptor (7.4, 8.7). Java classes come in only when a root's signatures reach them, since they carry no Scala annotations. `reflectionInclude` and `reflectionExclude` admit classes by full name in either scope (globs: `*` within a segment, `**` across). `@unreflected` keeps a class out in every scope; on members it has no effect yet. The classes left out are one info, R122.

**Adopted types [V]** (E-42): `reflectionAdopt` (generator `--adopt`, globs over full names) copies the TASTy files of the matching top-level classes out of dependency JARs and class directories and describes them in the module. Generated metadata classes are never adopted, and a class that a manifest lists is not adopted (R123), because its own module describes it (9.6).

Dependencies that were built with the plugin already contain their metadata. The generator recognises them by their build manifest on the classpath (9.2) and does not describe their classes again: since phase 3 a dependency class has a descriptor exactly when a manifest on the classpath lists it; an unreadable manifest is reported (R121) and its classes count as undescribed **[V]** (E-42). Before, a generated `$$Reflection` class next to a dependency class was taken as the sign (E-31).

### 9.2 Artifacts contributed by a module

```text
<package of class>/<simple binary name>$$Reflection.class
                                                    one per described class; source file <top-level class>$$Reflection.scala
com/anjunar/scalaee/reflection/generated/<module id>/Module.class
                                                    extends MetadataModule: index + lazy loader
META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule
                                                    one line naming the module class
META-INF/com/anjunar/scalaee/reflection/<module id>.manifest
                                                    build-time manifest for downstream generators
com/anjunar/scalaee/reflection/generated/<module id>/Proxies.class
                                                    extends spi.ProxyModule: the creation switches of the module's
                                                    proxies (11.3); every platform, where the module registers
                                                    shapes or intercepted classes; returned by Module.proxies
com/anjunar/scalaee/reflection/generated/<module id>/Proxy$<n>.class, Intercepted$<n>.class
                                                    the generated proxy classes (11.1), source file Proxies.scala
com/anjunar/scalaee/reflection/generated/Modules.class
                                                    spi.ModuleList; only in a linked program for Scala.js or
                                                    Scala Native, never in a library JAR (9.3)
```

Until ABI 4 a module with shapes also carried `META-INF/services/com.anjunar.scalaee.reflection.spi.ProxyModule` and `META-INF/native-image/<organization>/<module>/reachability-metadata.json` with its JDK proxy shapes, and `Proxies` existed on the JVM only (E-45). Since the generated proxies a module carries neither **[V]** (E-50, milestones 2 and 4).
**Type document [V]** (E-51; D10 of phase 4). Since phase 4 `Module.class` also carries the module's type document `anjunar-types 1` in chunks, returned by `MetadataModule.types` (10.1): one type table in format-3 records and a record per declaration, `c` for a class skeleton, `o` for an opaque type, `a` for an alias, `v` for a stable value, in ascending `SymbolId` order. It holds the skeletons of the base classes of described classes that have no descriptor, the opaque types, the public transparent aliases and the stable values the module's signatures use, and with `--signature-skeletons` the skeletons of every class those signatures use (6.5). It is no separate resource; the synthetic module's is 537 bytes, the corpus's up to 155 KB (scala3-compiler, with signature skeletons).

**Build manifest [V]** (E-42). Every module with described classes carries it among its resources, in a versioned text format read at build time only (5.4):

```text
scala-ee-reflection-manifest 1
m com_anjunar_ap0_ann_app 4
d ann.app.C
h ann.lib.Audited 4fa185142fc5f057
z E854F23C
```

`m` names the module and its ABI, `d` each described class by its JVM binary name (Java classes and their statics companions included), `h` each ancestor without descriptor whose annotations the module copied, with the hash of 8.7, since phase 5 `p` each proxyable trait and `q` each trait that is not, with its reason (11.4; E-45), since the generated proxies `r` each member of a proxyable trait's own shape, in index order, so that a downstream module can generate the proxy class of a shape with this module's traits (11.3; E-50), and `z` a CRC-32 of everything before it. Member lists of described classes are not recorded, so a class extending another module's described class gets no class proxy (CDI's RR-29, 6a-P). Fields escape `%`, space and non-ASCII; an unknown record tag is skipped. Every golden oracle carries its module's manifest.

**Resource paths.** A resource the framework owns lies under `META-INF/` followed by the root package as a path (`META-INF/com/anjunar/scalaee/reflection/`), as the generated classes lie under the package as a path; service files are named by the SPI class, as `ServiceLoader` requires. The one exception was the native-image metadata of the JDK proxies, whose location `META-INF/native-image/<organization>/<module>/` GraalVM prescribes; it followed the organisation `com.anjunar` and the module name, and no module writes it since ABI 4. Until the rename of Q-1 the framework's paths were `anjunar/reflection/…` and `META-INF/anjunar/reflection/…` (`docs/rename-q1.md`).

The module index (names, kinds, annotation types, base classes, the annotation classes copied into each class and the module's `@notInherited` classes; since phase 2 the carrier and the meta-annotation classes of every annotation class without descriptor that the module uses (8.5); since phase 5 the proxyability of each trait with its reason and the module's proxy shapes; since the generated proxies the shapes' member lists, the intercepted classes and the reasons for missing class forms) is embedded as chunked string constants and decoded at start-up (10.9). It needs no resource registration for native images and does not run into the method-size limit on large modules. AP0 built the index as code instead and hit the 64 KiB method limit at a few hundred classes (E-21). The module class itself holds about three constant-pool entries per described class, so one module class reaches the class-file limit of 65,535 entries at roughly 20,000 described classes **[V]** (E-24, 10.7).

**Names.** An object and its companion class need distinct names, hence the simple binary name: `object Conformance` gives `Conformance$$$Reflection`, in the file `Conformance$$Reflection.scala` **[V]** (E-19).

**Module id.** `<organization>_<module name>`, lower-cased, with every character outside `[a-z0-9_]` replaced by `_`; the test configuration appends `_test` (`com_anjunar_ap0_domain`). The id is the last package segment of the module class, so it must be unique on a class path. Including the organisation keeps common module names such as `core` or `domain` from colliding **[D]**. The generator rejects an id that is not a valid package segment **[V]** (E-24).

**Anchor.** `scala-ee-reflection-runtime` itself names a placeholder provider in its own `META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule` (13.2).

### 9.3 Run-time assembly

1. The internal `Discovery` of the platform yields the runtime provider and the modules; it is the only code in `scala-ee-reflection-api` and `scala-ee-reflection-runtime` that knows how **[V]** (E-29):
   * **JVM and native image:** `ServiceLoader.load(classOf[MetadataModule]).stream()` yields the providers on the class path (ADR-005). The runtime's anchor provider is skipped by its type name without being instantiated (13.2).
   * **Scala.js and Scala Native** (the Scala.js core before 1.0, Scala Native without a support promise; N6): Scala.js has no `ServiceLoader`, and Scala Native's link-time `ServiceLoader` reads one service file per service for the whole class path and loads only providers listed in the build configuration **[V]** (E-26). The build therefore generates one `spi.ModuleList` per linked program, under the fixed name `com.anjunar.scalaee.reflection.generated.Modules`, which instantiates every module of the class path with `new`. `Discovery` looks up this class and the runtime provider, by their two fixed names, through the platform's reflective instantiation (`Reflect.lookupInstantiatableClass` for classes marked `ReflectivelyInstantiable`). No list means an empty registry. Verified in the platforms spike with hand-written lists (E-26). Built in phase 3 **[V]** (E-42): the api holds the Scala.js and Scala Native variants of `Discovery`; the generator's second mode `--module-list` writes `Modules` from the manifests of a class path, every module once, in id order; the plugin compiles it in the hidden configurations `ReflectLink` and `ReflectLinkTest`, whose classpath is the base configuration's exported products and dependencies, and adds their products to `Compile / fullClasspath` and `Test / fullClasspath`, the class path the Scala.js and Scala Native linkers read, on those platforms only (`reflectionModuleList`, true where sbt's `platform` is not `jvm`). Nothing of it is exported or packaged: no `Modules` class is in any JAR of the link check's programs (13.7). On the JVM nothing is generated and `ServiceLoader` stays (ADR-005).

   Modules are sorted by module id for determinism; a duplicate id is a conflict (9.6).
2. Each module's `abiVersion` is read first and checked against what the runtime supports: exactly 4 under ADR-028 since the generated proxies (5.4; exactly 3 before). A module outside it is rejected with a `MetadataAbiException` that names the module, its class, its version and the range; no other member of it is called **[V]** (E-24).
3. Indexes are merged: name to (module, slot); annotation type to classes; base class to subclasses; package to classes; binary name to slot. The index holds names only: class literals in it would load every application class at bootstrap **[V]** (E-19). `forClass` looks up `Class.getName`.
4. Conflicts are resolved (9.6).
5. Materialisation has two levels. A descriptor shell with identity, names, kind and index data is created from the index on first access to a slot. The generated class is instantiated, through the module's loader method, and its specification decoded on first access to members; the runtime checks that the specification names the class of the index entry, and for a class with a private accessor that the layouts agree (10.6). No class is loaded for descriptors nobody asks for. Each case of the loader casts the new instance through `AnyRef` before it returns it as `ClassMetadata`: returned directly, the HotSpot verifier loads every metadata class when it verifies the module class. That cost about 45 ms at 1,112 classes; at 10,000 classes the bootstrap fell from 615 to 146 ms with this cast and the reader of 10.9 **[V]** (E-24; rule 9 of 13.1).

The registry is created once, on first use, through the initialisation of a Scala `object`, which is lazy on every platform (E-26).

### 9.4 Query API and semantics

```scala
trait ClassRegistry extends TypeLookup:
  def classes: Seq[ClassDescriptor[?]]
  def find(name: String): Option[ClassDescriptor[?]]
  def findObject(name: String): Option[ObjectDescriptor[?]]
  def bySymbol(id: SymbolId): Option[ClassDescriptor[?]]
  def resolve[T: TypeToken]: ClassDescriptor[T]
  def forClass[T](cls: Class[T]): Option[ClassDescriptor[T]]
  def annotatedWith[A: TypeToken]: Seq[ClassDescriptor[?]]
  def declaredAnnotatedWith[A: TypeToken]: Seq[ClassDescriptor[?]]
  def metaAnnotatedWith[A: TypeToken]: Seq[ClassDescriptor[?]]
  def subtypesOf[T: TypeToken]: Seq[ClassDescriptor[?]]
  def packageOf(name: String): Seq[ClassDescriptor[?]]
  def typeInfo(symbol: SymbolId): Option[TypeInfo]        // from TypeLookup (6.8)
  def subtypeCandidates(tpe: Type): Seq[SubtypeCandidate]  // SubtypeCandidate(descriptor, conformance)
  def unify(beanType: Type, requiredType: Type): TypeMatch   // Matched(bindings), Mismatched(reason), Undecided(reason)
  def modules: Seq[ModuleInfo]
  def proxies: ProxyFactory                                  // section 11.6
```

| Query | Semantics |
|---|---|
| `find("com.acme.User")` | By Scala full name. Returns the class, trait or enum of that name; if only an object has the name, returns the object. `findObject` addresses the object of a companion pair. |
| `resolve[T]` | The descriptor of the class of `T`. Fails with `UnknownTypeException` that names the module settings to check; it names the plugin, the modules found and what is described (E-34), and since phase 3 the scope settings of 9.1 as well; with no module at all it says that no metadata module was found and names `sbt-scala-ee-reflection` and `enablePlugins(ScalaEeReflectionPlugin)`, on the JVM and in a native image (E-42). |
| `annotatedWith[A]` | Classes whose effective class annotations (8.7) contain `A`: written on the class or inherited from a base class or trait. |
| `declaredAnnotatedWith[A]` | Classes on which `A` is written directly. |
| `metaAnnotatedWith[A]` | As above, plus classes carrying an annotation whose class is itself annotated with `A`, transitively. |
| `subtypesOf[Repository[?]]` | Every described class that has `Repository` among its base classes, excluding `Repository` itself. |
| `subtypesOf[Repository[User]]` | As above, filtered by conformance: a described class is returned when its own type, `C[A1, …]` applied to its type parameters, conforms to `Repository[User]` with `Yes`. It answers "is every instance a `Repository[User]`", so a generic subclass `GenericRepository[T]` is not returned for an applied argument; `unify` finds it (P6 of phase 4). |
| `subtypeCandidates(tpe)` | Every described class whose answer is `Yes` or `Unknown`, with the answer, so that `Unknown` is reported, not guessed. |
| `unify(beanType, requiredType)` | CDI's RR-7, matching with bindings: the type parameters of `beanType` are variables, bindings are checked against their bounds; `Matched(bindings)`, `Mismatched(reason)` or `Undecided(reason)`. `GenericRepository[T]` against `Repository[User]` gives `Matched(T -> User)`. |
| `typeInfo(symbol)` | A described class's `Full` information from its descriptor, otherwise the first module in id order whose type document (10.1) has the symbol; documents are decoded on first use. Without type information, as for modules generated before phase 4, answers that need it are `Unknown`. |
| `packageOf("com.acme")` | Classes declared directly in that package. |
| `classes` | Forces nothing: returns lazily materialising descriptors. |

All sequence results have a deterministic order (by `SymbolId`), independent of the order in which modules are found **[V]** (E-34). `modules` returns `ModuleInfo(id, abiVersion, classes)` per module.

State (E-34, E-40, E-51): `metaAnnotatedWith` is built in phase 2, direct, transitive, through a cycle and through an annotation class without descriptor, deterministic, and from the module indexes alone (8.5) **[V]** (E-40). `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates` and `unify` are built in phase 4 (decision on Q-33), on the JVM, in a native image and on Node.js: over the phase-4 fixture `subtypesOf[Repository[User]]` gives `UserRepository` and `ViaHidden` (through the skeleton of an `@unreflected` ancestor), `subtypeCandidates` adds `RefinedRepository` as `Unknown`, `subtypesOf[Source[User]]` gives `AdminSource` by covariance, and `unify` of `BoundedRepository[T <: User]` against `Repository[Pet]` is `Mismatched` and against `Repository[String]` `Undecided` without signature skeletons **[V]** (E-51; D8, D9 of phase 4). A registry query of extension methods by receiver type is not built and comes only after 1.0 when a consumer asks (decision on Q-8).

### 9.5 Static resolution versus class loading

Resolution looks a name up in the closed set of registered types. It never calls `Class.forName` and never falls back to loading. An unknown name yields `None` or a diagnostic exception. The generated descriptor class of a registered type is loaded by ordinary static linking, when the module's loader method first references it; this is fully visible to the native-image analysis.

On the JVM a registry can additionally be created for a specific class loader, to support container-style isolation later **[E]**. A native image has exactly one registry.

### 9.6 Multi-module applications and duplicates

* Each module with the plugin describes its own types. Its JAR carries generated classes, the service entry and the manifest.
* A type may be described twice when two modules adopt the same dependency class, or when the same class is on the classpath twice. Resolution rule: a descriptor from the owning module wins over an adopted one; among adopted descriptors with the same structural fingerprint the first module in id order wins; different fingerprints raise a `RegistryConflict` diagnostic, a warning by default and an error in strict mode.
* **State** (E-42). At build time the owning module comes first: a class that a manifest lists is not adopted (R123) **[V]**. At run time the rules above are built in the follow-up of phase 3 **[V]** (E-42, section 16): the index marks an adopted class with an `x a` extension record of the index holding its structural fingerprint, 16 hex digits of a 64-bit FNV-1a hash of its encoded class specification; format 2 and ABI 3 are unchanged, and a module that adopts nothing writes the index of before. At assembly the owning module wins over adopted descriptors; among adopted ones with equal fingerprints the first module in id order wins; with different fingerprints the first in id order wins with a warning on standard error, prefixed `[scala-ee-reflection] warning RegistryConflict:`, because the runtime has no logger; with the system property `com.anjunar.scalaee.reflection.strict=true` it is a `RegistryConflictException`, the runtime's strict mode, since the runtime has no build settings. Two owning modules stay a conflict. Owning entries carry no fingerprint, so the size budgets are untouched. Tested by codec and assembly suites and by the fixture `ap0/duplicates` (an owner, two adopters of one version, one of another version), ten checks with identical lines on the JVM and in a native image, also in CI. Adopters' generated classes share their names, and the class loader or the native-image builder takes the first on the class path: with equal fingerprints that is the same code, with different ones the winning descriptor may dispatch through the other module's class, which is why the warning says so and strict mode exists; a native image from such a class path links and runs. `Reflection.registry` now throws a registry error as it is, on every access; before, on the JVM it reached the caller as the cause of a `ServiceConfigurationError` inside an `ExceptionInInitializerError` and then as `NoClassDefFoundError`. Whether registry diagnostics should also be exposed through the API is open **[Q-42]**.
* Merged JARs must concatenate `META-INF/services` files, as with any `ServiceLoader`-based library. The requirement is documented for users of assembly tools.

### 9.7 Concurrency

The published registry is an immutable snapshot. Materialisation of a descriptor is idempotent and guarded by JVM class initialisation of the generated class; the slot table is an `AtomicReferenceArray`. Concurrent first access is tested **[V]** (E-34): 32 threads make the process's first registry call at a barrier and then visit every class in their own order, by name, symbol and run-time class, with its members and annotation views; they see one registry, one descriptor per class whichever query found it, one published member list per class and equal views, for the phase-1 fixture and the synthetic module of 1,112 classes, on the JVM and in a native image. Scala.js is single-threaded; on Scala Native the registry under threads is untested **[A]** A-23.

---

## 10. Invocation infrastructure

### 10.1 The generated-code SPI

```scala
package com.anjunar.scalaee.reflection.spi

object Abi:
  final val Version = 4                        // declared by every module of the current generator (ADR-028, 5.4)

abstract class MetadataModule:                 // one per module, found through the discovery seam (9.3)
  def id: String
  def abiVersion: Int
  def index: Array[String]                     // encoded module index, in chunks (10.9)
  def load(slot: Int): ClassMetadata           // switch on slot; each case casts the new instance through AnyRef (9.3)
  def proxies: ProxyModule = null              // the module's generated proxies, where it has any (11.3)
  def types: Array[String] = null              // the type document `anjunar-types 1`, in chunks (6.5, 10.9; phase 4)

abstract class ModuleList extends ReflectivelyInstantiable:
  def modules: Array[MetadataModule]           // Scala.js and Scala Native only: one per linked program (9.3)

abstract class ClassMetadata:
  def encoded: Array[String]                   // encoded specification of the class, in chunks (10.9)
  def classes: Array[Class[?]]                 // run-time class tokens the specification refers to by position

  def construct(index: Int, args: Array[Any]): Any
  def get(index: Int, target: AnyRef): Any
  def set(index: Int, target: AnyRef, value: Any): Unit
  def invoke(index: Int, target: AnyRef, args: Array[Any]): Any
  def update(index: Int, target: AnyRef, value: Any): Any                       // copy-based update (7.4)
  def constructWithDefaults(index: Int, args: Array[Any], defaults: Long): Any  // omitted arguments as a bit mask (10.3)
  def invokeWithDefaults(index: Int, target: AnyRef, args: Array[Any], defaults: Long): Any
  def newArray(length: Int): Array[?]          // only where the class needs it (7.2)
  def enumCase(index: Int): Any                // the value of a singleton enum case
  def instance: Any                            // objects
  def annotationInstance(index: Int): Any
  def accessorLayout: String = null            // layout of the class's private accessor (10.6)

  protected final def noSuchMember(index: Int): Nothing

object ClassMetadata:
  final val MaxDefaultParameters = 64

abstract class ByNameCall[A, R]:               // hands a Function0 to a by-name parameter (10.3)
  def call(argument: => A): R
  final def apply(thunk: Function0[A]): R

object DefaultArguments:                       // macro: calls the compiler's default getter, which Scala source cannot
  transparent inline def get(inline prefix: Any, inline getter: String, inline earlier: Any*): Any   // name

abstract class ProxyModule:                    // generated per module with proxies (11.3); every platform
  def id: String
  def abiVersion: Int                          // 4, a literal, checked like the metadata module's
  def newProxy(shape: Int, h: ProxyHandle): AnyRef                              // trait and S5 shapes
  def newIntercepted(entry: Int, h: ProxyHandle, args: Array[Any]): AnyRef      // S4 classes, arguments validated
  protected final def noSuchShape(shape: Int): Nothing
  protected final def noSuchIntercepted(entry: Int): Nothing

abstract class ProxyHandle:                    // implemented by the runtime; every generated override calls it
  def invoke(proxy: AnyRef, member: Int, args: Array[Any]): Any
  def proxyEquals(proxy: AnyRef, other: Any): Boolean
  def proxyHashCode(proxy: AnyRef): Int
  def proxyToString(proxy: AnyRef): String

trait GeneratedProxy:                          // every generated proxy: def $reflectionProxyHandle: ProxyHandle
trait InterceptedProxy extends GeneratedProxy: // S4: def $reflectionSuper(member: Int, args: Array[Any]): Any
```

* **Frozen shape [D] ADR-028.** The shape above changes only additively, by members with defaults that older generated code need not override; a change to the dispatch contract needs a new ABI version, also before 1.0. Every module of the current generator declares ABI 4 (5.4): the generated proxies replaced the proxy dispatch contract (decision D5, ADR-029), and phase 4's `types` is an additive member with a default (E-51).
* **Abstract classes, not traits.** `MetadataModule`, `ClassMetadata`, `ModuleList` and `ReflectionProvider` are abstract classes: a member can be added later with a default without breaking code generated against an older ABI, and `ServiceLoader` accepts abstract classes as service types **[V]** (E-19).
* **Dispatch on `AnyRef`.** No signature names the described class, so the compiler generates no bridges **[V]** (E-29). A generated dispatch method casts its target once to the described type, the class applied to the upper bounds of its type parameters (`Repository[Any]`) or `O.type` for an object, and ascribes its `match` to the result type (4.4). Targets are `AnyRef` because the runtime has checked that a target is a non-null instance of the described class; results are `Any` because a result may be a value class. The change kept every JVM method descriptor: classes generated against the earlier generic form and the current runtime work together in both directions, and `abiVersion` stayed 2 (E-29).
* **Separate dispatch methods.** One method with an operation code instead of `construct`, `get`, `set` and `invoke` saved 1.3 to 1.9 % of the class file, with typer time within noise; it is not adopted **[V]** (E-29). Separate methods keep `get` and `set` small and separately inlinable, and never cast a value-class target before the operation is known.
* **Defaults.** Every dispatch method has a default implementation that throws, so a generated class overrides only what its class supports.
* **Index conventions.** Each operation has its own index space: constructors, getters, setters, updates, methods, enum cases, annotation instances; a `…WithDefaults` case has the index of its constructor or method. A getter index is the position of the property among the declared properties of the class; a setter or update index is that position or absent. Annotation instances are numbered across the class in the order in which annotations appear in the specification; copied annotations (8.7) come after every declared one. In a class with a private accessor, private and protected members get ordinary indices in declaration order, interleaved with the public ones (10.6). A member that cannot be dispatched has index `-1`; its specification records the reason, and the runtime raises `NotInvocableException` with that reason **[V]** (E-24). Dispatch methods with more than 64 cases are split into ranges (10.7).
* **Proxy data.** The module's proxy shapes with their member lists, its intercepted classes, the proxyability of each trait and the reasons for missing class forms are part of the encoded index (10.9); the proxy classes and their creation switches are code (11.3) **[V]** (E-50). Phase 5's JVM keys in the specifications (`x b`) are gone with ABI 4.
* **Type document (phase 4).** `types` returns the module's type information (6.5): the skeletons of the base classes of described classes that have no descriptor, the opaque types, aliases and stable values its signatures use, and, with `--signature-skeletons` on, the skeleton of every class its signatures use (Q-7). A module without such declarations keeps the default **[V]** (E-51).
* **Descriptors.** The public descriptors in `scala-ee-reflection-runtime` wrap the decoded specification and the `ClassMetadata` instance. A member holds its dispatch index, its owner's run-time class and its precomputed argument checks in final fields; `Property.get(target)` is `metadata.get(index, target)` after validation (10.3).

**Generated proxy module (since ABI 4).** `ProxyModule` is part of the shared SPI on every platform, and `MetadataModule.proxies` returns the module's `Proxies`, so it needs neither a service file nor discovery of its own **[V]** (E-50). The runtime joins it to its metadata module when `registry.proxies` is first used and checks its ABI version. Shape `n` of a module's index is case `n` of `newProxy`, intercepted class `e` case `e` of `newIntercepted`; both switches are split into ranges above 64 cases. A proxy class and the switch have this form (the fixture's generated `Proxies.scala`):

```scala
final class `Proxy$0`(`$h`: _root_.com.anjunar.scalaee.reflection.spi.ProxyHandle)
    extends _root_.com.acme.UserSession, _root_.com.anjunar.scalaee.reflection.spi.GeneratedProxy:
  override def `$reflectionProxyHandle`: _root_.com.anjunar.scalaee.reflection.spi.ProxyHandle = `$h`
  override def find(p0: _root_.scala.Long): _root_.java.lang.String =
    val a = new _root_.scala.Array[_root_.scala.Any](1)
    a(0) = p0
    `$h`.invoke(this, 0, a).asInstanceOf[_root_.java.lang.String]
  override def equals(other: _root_.scala.Any): _root_.scala.Boolean = `$h`.proxyEquals(this, other)
  override def hashCode(): _root_.scala.Int = `$h`.proxyHashCode(this)
  override def toString(): _root_.java.lang.String = `$h`.proxyToString(this)

final class Proxies extends _root_.com.anjunar.scalaee.reflection.spi.ProxyModule:
  override def id: _root_.java.lang.String = "com_acme_app"
  override def abiVersion: _root_.scala.Int = 4
  override def newProxy(shape: _root_.scala.Int, h: _root_.com.anjunar.scalaee.reflection.spi.ProxyHandle): _root_.scala.AnyRef =
    (shape: @_root_.scala.annotation.switch) match
      case 0 => new `Proxy$0`(h)
      case _ => noSuchShape(shape)
```

**Until ABI 4 (historical, E-45).** The creation call sites of phase 5 lived in a JVM-only `ProxyModule` (`src/main/scalajvm` of the api), whose `newProxyInstance(shape, h: java.lang.reflect.InvocationHandler)` called `Proxy.newProxyInstance` with a constant interface array, found through `ServiceLoader` and its own service file, because `MetadataModule` could not name `InvocationHandler` without breaking the Scala.js and Scala Native links (E-26).

**State.** Everything in the listing is implemented and verified on the JVM and in a native image (E-24, E-29, E-31, E-34), and on Scala.js and Scala Native (E-48, E-50), with every module at ABI 4 since the generated proxies (ADR-028, ADR-029); the history below is of ABI 3. The phase-1 entry points cost little: with `newArray` generated only where needed, the native growth per class stayed within budget (14.4); generated for every class, it broke the budget (12,465 bytes) **[V]** (E-34). Phase 2 changed nothing in the generated-code SPI: annotation instances of every new form, type-parameter annotations and carried meta-annotations use the existing `annotationInstance` index space, numbered after every existing occurrence, Java members use `construct`, `get`, `set`, `invoke` and `enumCase`, and a statics companion does not override `instance`; the specification model gained fields with defaults, the public API abstract members implemented only by the runtime, so ABI 3 stands **[V]** (E-40). Phase 5 added `ProxyModule` beside `MetadataModule`, which is unchanged, and fields with defaults to the specification model; `MetadataModule`, `ClassMetadata`, `Abi.Version` and every generated entry point are unchanged, so ABI 3 stands. A module generated before phase 5 runs on the runtime of phase 5 without proxy data, and a module generated by phase 5 on the runtime before it without its proxy data, both on the realistic module **[V]** (E-45). The generated proxies replaced the proxy dispatch contract: `ProxyModule` moved into the shared SPI with `newProxy` and `newIntercepted`, `MetadataModule` gained `proxies`, and `Abi.Version` became 4; the runtime accepts exactly 4, and this build and the last ABI 3 build reject each other's modules **[V]** (E-50, milestone 4; `verify-abi-compat.ps1` section D). Phase 4 added `MetadataModule.types` with a default, and ABI 4 stands: a module without a type document answers `Unknown` where type information would be needed **[V]** (E-51).

### 10.2 Dispatch design

| Design | Classes per described type | Class generation at run time on HotSpot | Verdict |
|---|---|---|---|
| One lambda per constructor, getter, setter and method (the brief's sketch) | One, plus one hidden class per lambda on first use | Yes, by the JDK's lambda bootstrap | Rejected as default |
| **Indexed switch in one generated class** | One | None | **Chosen [D] ADR-006** |
| Method handles | None | Lookup is a reflective operation | Forbidden by ADR-007. In a native image a cached generic handle also costs 379 to 2,025 ns per call **[V]** (E-25) |
| Cached core reflection (`Method.invoke`, the dynamic backend of AP0-R) | None; resources and a registration per member | The JDK spins an accessor per member on first call | Rejected by ADR-026: through the public API 2.3 to 3.0 times slower on HotSpot and 1.8 to 2.0 times in a native image, a 13 % larger image, no Scala.js or Scala Native (E-27, E-29) |

The cost of the chosen design is a megamorphic call on `ClassMetadata` in the generic wrappers and boxing through `Array[Any]`. Measured at a monomorphic call site, a call through the SPI costs 0.6 to 2.6 ns on HotSpot and a call through the public API at most 7.5 ns more **[V]** (E-29, 14.4); megamorphic call sites are not measured yet. Section 10.8 lists the optimisations to evaluate.

### 10.3 Argument handling

| Concern | Rule |
|---|---|
| Where the checks run | In the descriptor layer of `scala-ee-reflection-runtime`, before the dispatcher, never in generated code. Each member precomputes its checks when the descriptor's members are built: per parameter the class a non-null argument must be an instance of (the box for a primitive, nothing for `Object`) and whether `null` is rejected. A successful call compares and dispatches; it builds no text and allocates nothing. When a check fails, the reference validation runs with the member's signature text, repeats every check in the documented order and throws the documented exception, so a fast check can only send a valid call down the slow path, never an invalid one past it **[V]** (E-29). |
| Order of checks | Not invocable; the target (`null`, then its class); the argument count; each argument in order (`null` for a primitive, then its class). For `setAny`: read-only, target, value **[V]** (E-29). |
| Argument count | Checked against the stored parameter count: `ArgumentCountException`. Not generated per member. |
| Type mismatch | Every argument is checked against `parameter.runtimeClass` before the call; `ArgumentTypeException` names parameter, expected type and actual class. A `ClassCastException` that escapes afterwards comes from user code and is left untouched. Primitive classes are compared through their boxes (6.9). On Scala.js the runtime's validation is the only check before generated code casts (13.7). |
| `null` | Accepted for reference types. Rejected for primitive and value-class parameters; without this check Scala would silently unbox `null` to zero. So far the runtime rejects it for primitive parameters only (E-27); a `null` for a value-class parameter then fails in the generated unboxing with a `NullPointerException` **[A]**. The check for value-class parameters is built in 6a-T (18). |
| Primitive boxing | Arguments and results travel boxed. No numeric widening: an `Int` is not accepted for a `Long` parameter. On Scala.js this holds for `Long` and `Char` only (13.7). |
| Generic parameter types | Only the erased class can be checked. A `List[String]` parameter accepts any `List`. This is a limit of every erased runtime and is documented, not hidden. On Scala Native the element type of a reference array is not checked either (13.7). |
| The argument array | A varargs call (`invoke(target, a, b)`) passes an immutable `ArraySeq` over a fresh array; that array reaches the dispatcher without a copy. Any other sequence is copied once, so that what was validated is what is dispatched. **[D]** The array is not copied (decision on Q-25): a caller that passes its own `Array[Any]` with `arr*` must not change it from another thread during the call, or the dispatcher may see a value that validation never saw (E-29). |
| Repeated parameters | One argument: a `Seq` for Scala varargs, a `Seq` or array for Java varargs. |
| By-name parameters | The argument is a `scala.Function0`, the JVM representation of a by-name argument; the callee decides whether and how often to evaluate it **[D]**. Passing an argument to a by-name parameter needs a closure in the calling code, which would be an `invokedynamic` in generated code **[V]** (E-21). The dispatch case therefore subclasses the SPI helper `ByNameCall` anonymously: an ordinary class, and the one closure lives in framework code **[V]** (E-22). Built in phase 1: the class token of a by-name parameter is `scala.Function0`, so validation and dispatch agree; several by-name parameters nest one class each; a by-name parameter with a default gets an anonymous `Function0` that runs the default getter whenever the callee reads it **[V]** (E-34). |
| Value classes, opaque types | A value class argument is its boxed instance. An opaque-type argument is the underlying value. A generated proxy passes value classes in this representation too (11.2); phase 5's conversion at the JDK proxy boundary is gone. |
| Members that cannot be dispatched | Kept in the specification with the reason: inline method, constructor of an abstract class, signature outside the renderable subset, a bound that refers to type parameters, a type naming a class that generated code cannot access, a generic member of an ancestor without descriptor, a member of such an ancestor overloaded with one of another owner (7.4). `invocability` reports it and a call raises `NotInvocableException` with the reason **[V]** (E-24, E-34). The build reports each one with its source position (12.5). |
| Default arguments | Omitted arguments are encoded as a bit mask. The generated `…WithDefaults` entry point calls the compiler's default getters in parameter order, so defaults that depend on earlier parameters and clauses work. The getters are reached through the macro `spi.DefaultArguments.get`, because Scala source cannot name `name$default$n`; it leaves no reference to itself in the bytecode **[V]** (E-34). Limit: 64 parameters per executable (`ClassMetadata.MaxDefaultParameters`); an executable with more gets no `…WithDefaults` case, and an omission raises `NotInvocableException` **[V]** (E-34). Constructor defaults are the companion's `$lessinit$greater$default$N` already in TASTy, and a case class's synthetic `apply` reuses them **[V]** (E-25). Defaults of members flattened from an ancestor without descriptor are not filled (R109, 7.4). |
| Return values | `Unit` returns `()`. Primitives are boxed. |
| Exceptions | Propagate unchanged (ADR-014). |

### 10.4 Overload resolution

* Static: every overload is a distinct `Method`. `descriptor.method(name, parameterTypes*)` selects by `Type` equality.
* Dynamic: `descriptor.resolveMethod(name, arguments)` considers the overloads whose arity matches and whose parameters accept the arguments' run-time classes. One candidate: selected. Several: the one whose parameter classes are all subclasses of the others', if unique; otherwise `AmbiguousOverloadException` listing the candidates.
* Not performed **[U]**: implicit conversions, numeric widening, given resolution, Scala's static overloading rules.

### 10.5 Generic classes and methods

Generated calls instantiate type parameters to their upper bounds, or to `Any`. Casts use the instantiated types. Members whose bounds are F-bounded or higher-kinded are marked `NotInvocable` at first. Phase 4 converts both into the model (an F-bound's `LazyRef` to `Comparable[T]`, a higher-kinded bound to a `Lambda`) but did not change the renderer, so such members stay not invocable with their reason **[V]** (E-51); the renderer's part is phase 4's milestone 6, built in 6a-T (decision P7 of 2026-12-03, 18). Cases without an instantiation the compiler accepts stay not invocable.

A parameter whose erased type is a generic array is cast to `Array[?]` when the element type is a type parameter of the method, and goes through a generated generic helper method when it is a type parameter of the class. A cast to `Array[Any]` compiles to a check against `Object[]` and rejects primitive arrays **[V]** (E-22). As built since phase 5 **[V]** (E-45): a parameter of type `Array[A]` whose element is a type parameter goes through a generated generic helper, `genericArray[A](x: Any): Array[A]`, written into a class only where it is used; a wildcard array (`Array[?]`, `Array[? <: B]`) keeps the cast to its wildcard array type, which erases to no check, because a wildcard is no type argument. Until phase 5 the generator emitted `Array[Any]`, which AP0-P's hand-written dispatch code had avoided; the proxy fixture found it, and the corpus run found the first fix's error for wildcard arrays.

### 10.6 Accessibility

Generated accessors are ordinary Scala code, so an illegal access cannot compile. The generator filters first, to give a diagnostic instead of a compile error:

* Accessors are generated for public members.
* Qualified-private members (`private[pkg]`) that are visible from the package of the generated class can be included by opt-in, for owned types only **[E]**.
* `private` and `protected` members get accessors only through the class author's opt-in `derives PrivateAccess` **[D]** ADR-027.

`derives PrivateAccess` expands an index-based accessor in the companion object, which has companion access; the generated class delegates the private and protected cases to it. Decision and limits: ADR-027. As built **[V]** (E-31):

* **What the author writes.** `derives PrivateAccess` on the class gives the lazy given `derived$PrivateAccess` in the companion. A generic class, or an author who avoids the lazy given, writes `val access: PrivateAccess[C[Any]] = PrivateAccess.derived` in the companion, for the class applied to the upper bounds of its type parameters. `com.anjunar.scalaee.reflection.PrivateAccess[T]` has `layout` and `construct`, `get`, `set`, `invoke` on `AnyRef` targets, like `ClassMetadata`, so its expansion has no bridges. The macro refuses an expansion outside the companion and for a trait, with a message that names the `val` form.
* **Which members.** `PrivateLayout`, one function in `internal.quoted` that the macro, the generator and the compile-time check all run, selects the members the class itself declares `private` or `protected`, except plain constructor parameters, and gives them three index spaces in the order of `Symbol.declarations`. The compiler's `Local` flag is ignored, because the compiler clears it when it type-checks an access through another reference (E-30). Members the accessor cannot invoke (inline, by-name, repeated, F-bounded) keep their reason.
* **Generator.** It looks in the companion for a public `val`, `given` or parameterless `def` whose type has the base type `PrivateAccess[C]`, `C` the class applied to the upper bounds of its type parameters, and reads its name from TASTy. A polymorphic given (`derives` on a generic class), an accessor for another type argument or a second accessor is reported as R108, and the private members stay undescribed. With an accessor, the selected members are described like public ones, with their visibility, and get ordinary dispatch indices in declaration order, interleaved with the public members: a new private member shifts the indices of the later public members of that class, which regeneration and the layout check cover.
* **Generated class.** It holds the accessor in a field, `private val access = PrivateAccess.checked[C](C.derived$PrivateAccess, "<layout>")`, returns `access.layout` as `accessorLayout`, and delegates each private case with the accessor's own index: `case 0 => access.get(0, t)` (golden file `ap0/ext-metadata`). Holding the accessor saves the lazy given's read on every call (E-30); it initialises the companion when the metadata class is first instantiated, on first access to members, not at registry assembly (13.1 rule 6; **[A]** A-22).
* **Stale pairs.** Zinc does not recompile the generated class when only a private member changes, because private members are not part of a class's API; the generator does, because TASTy changes, and rewrites it. What bypasses the generator (an IDE build, R12; a mixed class path) is caught twice: `PrivateAccess.checked` recomputes the layout when the generated source is compiled and fails if it differs, and the runtime compares `accessorLayout` with the layout in the specification on first decoding and throws a `MetadataAbiException` that names the class, the module and both layouts. Without these checks one of the spike's four edits returned a wrong value silently (E-30).
* **ABI.** The private-access contract is part of the ABI every module of the current generator declares, ABI 4 since the generated proxies (ADR-028, 5.4).
* **Platforms and cost.** Scenario (b) of the AP0-R prototype, an entity hydrated through its private constructor and four private `var`s, gives the prototype's results on the JVM and in a native image without registrations (E-31), and with the spike's accessor also on Scala.js and Scala Native (E-30). On HotSpot a row costs 6.2 ns with the accessor in a field, 5.7 ns as hand-written companion code and 34.1 ns through cached `java.lang.reflect` (E-30). An opted-in class adds about 5 to 6 KB of class files, partly because the members the accessor uses become public under mangled names (E-31).
* **Not reached.** Private members of a superclass (delegating to the superclass's accessor is possible and not designed), constructor parameters without `val` or `var`, `private[pkg]` members through the accessor. A value-class target is boxed again for a delegated case.

### 10.7 Size limits

A JVM method is limited to 64 KB, a class to 65,535 constant-pool entries and a string constant to 65,535 bytes; HotSpot does not compile a method of more than 8,000 bytes of bytecode. The emitter therefore splits a dispatch method with more than 64 cases into ranges of 64 and a module loader with more than 512 slots into ranges of 512, each range a private method with its own `@switch`, and encoded text into chunks at line boundaries within 65,535 bytes **[V]** (E-24). The generator's options `--dispatch-range`, `--load-range` and `--chunk-size` set the thresholds (12.4). A range of `update` is also bounded to 2,048 locals, cases times parameters of `copy`: each case binds every argument of `copy` to a local, and the ASM of Scala 3.10.1 refuses the stack map frames of larger ranges ("Too many allocated bytes"); a `copy` of up to 32 parameters keeps ranges of 64 cases **[V]** (E-37).

Verified on the JVM (E-24, E-34): a class with 1,000 members (667 properties, 333 methods with defaults, 1,000 annotation instances; every dispatch method above 64 cases in ranges, now also `update` and `invokeWithDefaults`) and a case class with 70 updatable properties pass all 2,740 dispatch checks; the case class's 70 defaults exceed the 64-bit mask, so its constructor has no `…WithDefaults` case and an omission raises `NotInvocableException`. A module with 10,000 classes (index in 11 constants, loader in 20 ranges) builds and bootstraps in 146 ms (E-24) and 173 ms (E-34), single runs. No native image of the 10,000-class module has been built. One module class reaches the limit of 65,535 constant-pool entries at roughly 20,000 described classes (9.2); the emitter must split the loader across several classes before that, which it does not do yet.

### 10.8 Optimised and strongly typed alternatives

To be evaluated against measurements in phase 6, in this order:

1. Primitive-specialised entry points (`getInt`, `setLong`, …), generated only for primitive properties.
2. Call-site handles derived by macro (7.6): direct, unboxed, monomorphic.
3. Function views (`property.getter: T => V`) allocated on demand, for APIs that want functions.
4. `invokeUnchecked` that skips argument validation, for callers that validated once.

### 10.9 Encoded specifications and module index

**Decision [D] ADR-024.** Everything that is data travels as text in string constants. Only what executes is code.

| Aspect | Rule |
|---|---|
| What is encoded | Per class: identity, names, kind, type parameters, the table of types, parents, base types, annotations with their structural values, sites and targets (E-40), constructors, properties, methods with their parameter clauses and type parameters, each member's dispatch index or the reason it is not invocable, references to overridden members and copied annotations (8.7), visibility and the private-access layout (10.6), modifiers, defaults, update and array creation, flattened members and enum cases (E-34). Per module: the index entries of 9.2 and the proxy data of 11.3 and 11.4; since phase 4 the type document (6.5). Phase 5's JVM keys for proxyable traits are gone with ABI 4. |
| What stays code | Dispatch methods, the array of class tokens, annotation instances, object instances, proxy classes and their creation switches |
| Model | The specification model in `com.anjunar.scalaee.reflection.spi` is pure data: strings, numbers, `Type` values and positions in the class-token array. It holds no `Class` values, so the generator builds it without loading application classes. |
| Codec | One implementation in `com.anjunar.scalaee.reflection.spi`, used by the generator to write and by the runtime to read. Hand-written, without regular expressions and without reflection. |
| Format | Line-oriented ASCII text, one record per line, fields separated by one space, single-character record tags (4.4). The first line names the format and its version (`anjunar-spec 2`, `anjunar-index 2`, `anjunar-types 1`). **[D]** The format version is chosen per specification, not per release (decision P5 of 2026-12-03): a specification whose type table holds a bound lambda parameter (record `D`, 6.3) is written as `anjunar-spec 3`, every other stays format 2, and readers accept both; phase 1's fixtures and the synthetic module stayed byte-identical **[V]** (E-51). Types form a table in which an entry refers only to earlier entries. A symbol field that starts with `~` is relative to the class's own symbol. String fields escape every character outside `!` to `~`, and `%`, `"`, `\` and a leading `~`, as `%XX` or `%uXXXX`, so that the text goes into a Scala string literal with only `\n` escapes. The module index starts with a symbol table that its entries refer to by number. Deterministic: the same model gives the same bytes **[V]** (E-24). |
| Integrity | The last line is the end record `z` with eight hex digits of a polynomial hash over everything before it. The reader checks header and end record before it reads anything else, so a truncated, partly lost, duplicated, reordered or altered text never yields a model **[V]** (E-24). |
| Chunks | The generator splits the text at line boundaries so that every string constant stays within 65,535 bytes; the runtime concatenates the chunks. |
| Round trip | Before writing, the generator decodes every class specification and the index again with the shared codec and compares the result with its model; a difference stops it with the first differing field. Every build thus proves the round trip for all its classes **[V]** (E-24). |
| Decoding | Lazily per class, on first access to members (9.3); types are interned while decoding. The module index is decoded once at registry bootstrap. The reader works on a `char[]` and checks every field in one pass: through `String.charAt` the first decoding of an 82 KB index took about 70 ms in a cold JVM **[V]** (E-24). |
| Evolution | The format version is separate from the ABI version (5.4). An extension record `x` with a sub-tag may stand wherever a member or index record may stand; a reader that does not know the sub-tag skips it. Any other change raises the format version. Format 2 has gained these extension records, all skipped by a reader without them **[V]** (E-31): in a class specification `x c` (annotation copied into the class), `x o` (overridden members), `x d` (annotation copied into a member), `x e` (annotation copied into a parameter), `x a` (private-access layout), `x v` (visibility); in the index `x n` (the module's `@notInherited` classes) and `x c` (annotations copied into a class). Phase 1 added `x f`, `x u`, `x y` (defaults, update, array creation), `x m` (modifiers), `x i` (flattened members), `x n` (enum cases) and `x r` (a property that cannot be read), each written only when it says something **[V]** (E-34). Phase 1b added `x h` (sealed children), `x l` (the field of the preceding property) and `x p` (its constructor parameter). `x l` and `x p` are written only where the model differs from a rule the codec derives from the rest of the specification: a `val`, `var` or `lazy val` has a field, not static, a `def` none; a property with a field that is not flattened is the `val` or `var` of the primary constructor's parameter of its name, if there is one (Scala rejects a body `val` named like a constructor parameter); the field of a constructor `val` carries none of the property's annotations, any other field all of them. The generator's round trip proves the rule for every build; the synthetic module's text and class files did not change **[V]** (E-37). Phase 2 added, in a class specification, `x s` (the sites of a property where they differ from the rule below), `x t` (targets of a class or member annotation), `x q` (targets of a parameter annotation), `x g` (annotations of a type parameter), `x w` (the default of an annotation class's constructor parameter), `x k` (meta-annotations carried for annotation classes without descriptor, 8.5) and `x j` (the companion of a Java class's statics, 7.4); in the index `x m` (the carrier and meta-annotation classes of those annotation classes). The follow-up of phase 3 added in the index `x a` (an adopted class and its structural fingerprint, 9.6; E-42). Phase 5 added `x b` after a property's or method's other records in a class specification (its proxy keys as full JVM method descriptors, 11.3), and in the index `x s` before the first entry (the module's proxy shapes, interfaces by slot in canonical order), `x p` and `x q` after an entry's `x a` (a proxyable trait; a trait that is not, with its reason as text). The letters `s` and `q` also name class records of phase 2; the two grammars are separate, as the decoder's two contexts are. A reader without these records skips them **[V]** (E-45). The reason text costs about 163 bytes per non-proxyable trait in the module class, 7.3 KB for the realistic module's 45 sealed traits; a reason code would save most of it **[Q-44]**. The generated proxies (ABI 4, E-50) removed `x b` from the specifications and added in the index, before the first entry, `x t` after each `x s` (the shape's member list: kind, declaring class and member per override, 11.3) and `x i` (an intercepted class, with its own `x t`), and after an entry `x u` and `x v` (why the requesting class has no S5 or no S4); the encoded indexes of the three corpus JARs shrank by 1.5 to 2.0 %. **[D]** The reasons of `x u` and `x v`, the same text for many classes, are stored once in the index's string table, under ABI 4 (decision (2) of 2026-12-03; 6a-P), and Q-44 is decided the same way for `x q`. Sites are derived from the places where they can be: for a property the decoder takes `Field` if the field carries the occurrence, else `ConstructorParameter` if the property is a constructor parameter's `val` or `var`, else `Getter`. The derived storage rule of phase 1b also gives a `JavaField` property a field. A reader without these records reads the model of before, sites aside; a class without additions encodes as before; the codec suite covers the round trip, a reader without the records and every misplaced record **[V]** (E-40). A reader that skips `x a` and `x v` would misread the class; ADR-028 makes the ABI version, not the records, decide what a runtime can read (5.4). |
| Inspection | The generator's option `--report <file>` and `reflectionReport` print the decoded model in a readable, stable form, with control characters escaped; since phase 2 every annotation line with its site and targets, the annotations of type parameters, known defaults, carried meta-annotations, and at the end the Java annotations seen (8, E-40). Golden tests compare that form (`model.txt`) and the generated dispatch code; `.gitattributes` keeps the golden files LF on every platform **[V]** (E-24). |

Why text and not a binary encoding: the cost AP0 measured came from the volume of generated code, not from the size of the data (E-21). Text keeps class files inspectable and golden files diffable. A binary form can replace it behind the same two methods if measurements ask for it. Scala Native stores string literals as UTF-16, so the text costs two bytes per character there (13.7).

Measured effect at 1,112 classes (E-24, 14.4): generated source per class fell from about 280 to 44 lines; the second pass from about seven times plain compilation to about 1.2 times; the specification of a class is about 950 bytes of encoded text, and the native image's metadata fell from 37.2 to 4.2 MiB. The registry dumps of ABI 1 and ABI 2 are identical apart from module ids and version.

---

## 11. Proxy and interception architecture

### 11.1 Decision and scope

**Decision [D] ADR-029** (superseding ADR-023). Reflection's proxies are classes the generator writes as Scala source into the module's `Proxies.scala`, compiled with the rest of the generated code in the second pass (12.1). The same source runs on the JVM, in a native image, on Scala.js and on Scala Native; there is no other proxy mechanism on any platform: no `java.lang.reflect.Proxy`, no class generated at run time, no reachability metadata, no service file **[V]** (E-50). The basis is the owner's decision of 2026-12-03, "Ja, Klassen-Proxies! damit wir auf jeder Plattform den gleichen Mechanismus haben", with D1 to D5 of its milestone 1 decided as recommended (ADR-029). Three forms:

| Form | Generated class | Created by | Target | Use |
|---|---|---|---|---|
| **Trait proxy** | `Proxy$<n>`, extends the traits and Java interfaces of a shape (11.4) | The runtime, with the handle only (`ProxyModule.newProxy`) | Resolved per call from a `TargetSource`, fixed, or none (target-less) | Client proxies over a bean's traits; interception of a fixed target; REST clients, remote and actor references; decorators' delegates |
| **Delegating class proxy, S5 (D2)** | `Proxy$<n>`, extends the class; its parent call passes placeholders (`null.asInstanceOf[T]`, a repeated parameter left out) | As a trait proxy, after a build-time proof that construction is inert (D4, 11.4) | As a trait proxy | Client proxies of classes without a trait route |
| **Intercepted subclass, S4 (D1)** | `Intercepted$<n>`, extends the class | The runtime, with the class's own primary-constructor arguments (`ProxyModule.newIntercepted`): the proxy *is* the instance | Itself: the chain ends in a `super` call | Interception of every instance the framework constructs |

| Use case | Proxy | Target |
|---|---|---|
| CDI contextual references | Trait proxy over the bean's traits, or S5 for a class proven inert | Resolved on every invocation through a `TargetSource` that the platform supplies |
| Interceptors: transactions, security, validation, logging, auditing | S4 for the instances the framework constructs; a trait proxy or S5 with a fixed target for instances made elsewhere (producer results, `InterceptionFactory`) and for final classes and case classes behind traits | Itself, or a fixed instance |
| REST clients, remote service references, actor references | Target-less trait proxy | None: a downstream `ProxyHandler` answers every call |
| ORM lazy loading | Not a Reflection proxy case: the async-first persistence layer plans explicit references | n/a |

Reflection contains no scope, transaction, security or persistence semantics (G9). It provides the mechanism; downstream frameworks decide bindings, ordering, lifetimes and which form a bean gets.

**Platforms [D].** Proxies belong to the JVM and native-image support and, by the decision of 2026-12-03 on point 5 of E-50's closing summary, to the Scala.js core's support promise before 1.0 (13.7, 16.6). On Scala Native they run as everything else there: published and linked, without a support promise (N6). One difference is declared: a Java interface is a member of a shape on the JVM and in a native image only, because Java sources compile for neither of the other platforms **[V]** (E-50, check 12).

**State.** AP0-P verified the JDK-proxy design on ABI 1 (E-22) and phase 5 built it on ABI 3 (E-45); both are history now, and the spike is unchanged. The generated-proxies work replaced it on ABI 4 **[V]** (E-50): trait proxies (milestone 2), S4 and S5 (milestone 3), the removal of every part of the JDK-proxy machinery with ABI 4 (milestone 4), one mechanism on four platforms (milestone 5) and the measurements of 11.8 (milestone 6). The phase-5 suite in `ap0/phase5` has 20 checks; all 20 pass on the JVM and in a native image built with `--exact-reachability-metadata` and no metadata, with identical lines; on Scala.js (`fastLinkJS` and `fullLinkJS`, a suite of `jsConformance`) and on Scala Native (`phase5Platforms`) 19 pass and check 12, the Java interface, is skipped. The follow-up of phase 5's requests (`@proxiedResult`, `@proxiedParameter`, `@proxied(optional = true)`, 11.4, 11.5) is unchanged. Everything ran on Windows; neither CI nor Linux has run it **[A]**.

### 11.2 Invocation pipeline

```text
caller ──▶ generated proxy: Proxy$<n> or Intercepted$<n> (Scala source of the module, Proxies.scala)
             │ override number i: arguments into an Array[Any] in descriptor representation (10.3)
             │ $h.invoke(this, i, args)            i = position in the member list of the shape or class (11.3)
             ▼
          ProxyHandle of the runtime (scala-ee-reflection-runtime, domain neutral)
             │ 1. i → member descriptor: method, property read or property write   an array per shape, no lookup
             │ 2. resolve the target: TargetSource.target()           delegating forms; supplied by the platform
             │ 3. run the interceptor chain with an InvocationContext value
             ▼
          terminal call
             │ delegating (trait proxy, S5): generated dispatcher, ClassMetadata.invoke, get or set (index, target, …)
             │ intercepted (S4): InterceptedProxy.$reflectionSuper(i, args), a switch of super calls
             ▼
          application method: a direct virtual call, or the class's own implementation
```

The generated override receives the member's own Scala types, so no representation differs at the boundary any more: a value class arrives as the value class, which is the descriptor representation; a by-name argument is wrapped in an anonymous `Function0` subclass, without a closure (ADR-006); a repeated argument is its `Seq`; a generic array is passed as it is. The value-class conversion, the key tables and the `Method` cache of phase 5 are gone **[V]** (E-50, milestones 2 and 4). Target-less proxies skip steps 2 and 3 and call the downstream `ProxyHandler` with the member descriptor. Downstream code sees descriptors only.

**S4 and the constructor.** An intercepted subclass holds its handle in a body `val`. While the class's own constructor runs, that field is still `null`, and every override calls `super` directly: calls the constructor makes are not intercepted. This rests on Scala's initialisation order **[D]**; it behaves the same on all four back ends **[V]** (E-50, milestone 1). After construction every override passes its call to the handle. Self-invocation through `this` reaches the override and is intercepted (11.5); `InvocationContext.proceedToTarget()` runs the terminal call without the rest of the chain, so that a framework can suppress a nested interception with its own state, as CDI's RR-27 asks. The runtime keeps no thread-bound state **[V]** (E-50, check 18).

**Target.** `TargetSource.target()` is called once per invocation, also when an interceptor proceeds more than once. A target source that returns `null` or an object that is not an instance of the shape raises `ArgumentTypeException` before the chain runs **[V]** (E-22, E-50).

**Object methods.** A delegating proxy overrides `equals`, `hashCode` and `toString` and asks its handle (`proxyEquals`, `proxyHashCode`, `proxyToString`). The default policy, `ObjectMethods.Identity`, gives proxies identity semantics and a descriptive `toString`, without resolving the target and without running interceptors; `ObjectMethods.Target` delegates all three to the target; `ObjectMethods.TargetToString` only `toString` (CDI's RR-18) **[V]** (E-45, E-50, check 5). An S4 instance keeps its class's own `equals`, `hashCode` and `toString`, which is right for the instance itself, and a case class's `copy()` makes a plain, unintercepted instance **[V]** (E-50). `getClass` of every proxy is the generated class (11.5).

### 11.3 Member lists and the generated proxy module

**Member list.** For each shape (trait proxy or S5) and each intercepted class (S4) the generator records the members the generated class overrides, in a fixed order: per member its kind (`invoke`, `get`, `set`), the trait or class that declares it and its symbol. The list is an index record (`x t` after `x s` or `x i`, 10.9). Override `i` passes `i`; on the first use of a shape the runtime maps the list to the descriptors' members, an array, and calls the dispatcher of the declaring class (ADR-012) **[V]** (E-50). JVM keys, `java.lang.reflect.Method` and run-time key lookups do not exist any more, and with them the rules of phase 5 for key derivation and for a value-class result under a shared generic key. A member that two traits of a shape declare is one override with one entry, the most specific declaration's; a framework that binds interceptors by annotation must still consider every declaration of the member **[A]**.

**What a trait proxy or S5 overrides.** Every abstract and concrete `def` the shape's traits declare or the class exposes, overloads, generic members, several parameter lists and symbolic names included, and an abstract `var` as a getter and setter pair (`Property` members) **[V]** (E-50). A `val`, `lazy val` or concrete `var` cannot be overridden per call by Scala source: a generated `val` is computed once at creation, and the compiler refuses a `lazy val` or a `def` over a `val` (E164) **[V]** (E-50, milestone 1). Such a member makes a trait not proxyable and blocks S5 (D3, 11.4).

**What an intercepted subclass overrides.** The public, non-final, non-inline methods and parameterless `def`s that the descriptors list. Not overridden, so not intercepted: `val`, `var` accessors, `final`, `inline`, protected and private members, and a method whose terminal call cannot be written (a type parameter bounded by another one) **[V]** (E-50). A `val` of an S4 instance returns the instance's own value.

**The generated proxy module.** For every module with shapes or intercepted classes the generator writes `generated.<module id>.Proxies extends spi.ProxyModule`, with `id`, `abiVersion` (4), `newProxy(shape, h)`, a switch over the trait and S5 shapes, and `newIntercepted(entry, h, args)`, a switch over the S4 classes, split into ranges above 64 cases as the dispatchers are (10.7). `MetadataModule.proxies` returns it (10.1); there is no `ServiceLoader` service and no JVM-only part of the SPI any more **[V]** (E-50, milestone 2). A by-name constructor argument of an S4 class and the by-name argument of its terminal `super` call go through `ByNameCall`, as the dispatchers' do: the scan finds no `invokedynamic` in generated proxy code (ADR-006) **[V]** (E-50, milestone 4). `newIntercepted` validates the arguments against the primary constructor's descriptor before the class runs (10.3).

### 11.4 Proxy shapes and class forms

A shape is the set of traits and Java interfaces one trait proxy implements, or one class and its S5 proxy. Rules **[D]**:

* **Canonical order:** interfaces sorted by JVM binary name. One set always gives one shape; a request in another order is canonicalised **[V]** (E-22, E-50).
* **Shape of a class:** the minimal set of proxyable traits and Java interfaces the class implements. A trait that is a base trait of another member of the set is left out, because the proxy implements it through that member. Interfaces of the Scala and Java platforms (`scala.Product`, `scala.Equals`, `java.io.Serializable`, …) are excluded. A described trait of the class that is not proxyable is left out with R131; its proxyable base traits stay candidates **[V]** (E-45).
* **Requests:** a class gets its shape registered when it carries, on the class or on a method, written there or inherited (8.7), an annotation whose class carries the meta-annotation `@proxied` directly or through other annotation classes, transitively, as `metaAnnotatedWith` follows them (8.5), for example a downstream `@RequestScoped` meta-annotated with a `@Scoped` that carries `@proxied`, or `@Transactional`. An annotation class that carries such an annotation is a meta-annotation, not a request. A trait carrying such an annotation gets a target-less shape of its own (for example a downstream `@RestClient`). Combinations known only at application assembly are declared with the build setting `reflectionProxyShapes` in the module that assembles them: each entry names traits, or one class whose minimal set is meant, by Scala full name or JVM binary name; an entry that names nothing on the class path is R135 and the run continues **[V]** (E-45). **[D]** Requests stay inherited; a downstream annotation that must not be inherited carries `@notInherited` (decision 5 of phase 5). **[D]** Two more meta-annotations beside `@proxied` in `com.anjunar.scalaee.reflection.annotation`, followed through annotation classes as `@proxied` is (decision 3 of phase 5) **[V]** (E-45, section 17): `@proxiedResult`, whose annotation on a method, `val` or parameterless `def` registers the shape of the result type, for a producer such as `@RequestScoped def session: UserSession` (CDI's RR-3): the type itself if it is a proxyable trait or Java interface, the minimal set of proxyable traits for a class, the parts of an intersection; and `@proxiedParameter`, whose annotation on a parameter of a constructor or method registers the shape of the parameter's type, for `@Delegate` (RR-22). On a member `@proxiedResult` takes precedence over `@proxied`: an annotation class that carries both, such as a CDI scope, requests the class's shape where it is used on a class and the result type's where it is used on a member, not the declaring object's. A result or parameter type without a proxyable trait is R136 or R137: not a class or trait type, a type parameter or abstract type, a class without proxyable trait, or a trait that is not proxyable, with the reason of this section. A result type that is a class gets its traits' shape only; S5 exists only for classes of the module that request a proxy themselves (CDI's RR-3, open for 6a-P).
* **Class forms (D1, D2):** a requesting class of the module gets S5 and S4 where it can have them, by the table below; the framework chooses at run time with `classShape` and `interceptable`, which return the recorded reason where a form is missing (index records `x u` and `x v`) **[V]** (E-50, checks 19 and 20). R138 and R139 report a missing form as an info, only for a class without a trait shape (decision (1a) of 2026-12-03); R130 only when a class gets no proxy at all, naming both reasons. **[D]** A request can name the class forms it needs; the default stays both (decision (1b) of 2026-12-03, built in 6a-P). The reason is size: a program that creates any delegating proxy of a module carries every S5 class of it, and one that creates any intercepted instance every S4 class (11.8), so CDI asks for S5 only for normal scopes and for S4 only for interception. **[D]** S4 constructs through the public primary constructor only, one rule for both forms (decision (1c)); construction through the constructor a framework chooses is CDI's RR-28, decided in 6a-P.
* **Closed world on every platform:** the runtime creates proxies only for registered shapes and intercepted classes and throws `UnregisteredProxyShapeException` otherwise, before any generated code runs, with the same message on every platform (G6) **[V]** (E-22, E-50).
* **Index:** the proxyability of every trait with its reason, the shapes with their member lists, the intercepted classes and the reasons for missing class forms are recorded in the module index (10.9); the shape of a class is derived at run time from its base classes, which the index lists, so these questions load no metadata class **[V]** for the answers (E-45, check 14), **[A]** that the question itself loads none. **[D]** Each reason text is stored once in the index's string table, still under ABI 4 (decision (2) of 2026-12-03; built in 6a-P): today the same text is stored per requesting class, 132 bytes per final requesting class (11.8).

**Proxyable traits.** A Scala trait or Java interface is proxyable if a generated Scala class can extend it and Scala semantics survive **[V]** (E-50, the negative check):

| Property | Rule |
|---|---|
| Public trait or Java interface at a stable path | Proxyable. Java interfaces work as members of shapes, bean property, method and default method included, on the JVM and in a native image **[V]** (E-45, E-50, check 12). JDK interfaces such as `java.sql.Connection` have no descriptor and cannot be members **[Q-43]**. |
| Scala `sealed` trait, Java sealed interface | Not proxyable: the generated class, in another file, cannot extend it. R131. |
| A `val`, `lazy val` or concrete `var` (D3) | Not proxyable: the generated class would compute it once, not per call on the current target. R131 says to declare it as `def` (a concrete `var` as a `def` and a `def x_=`). An abstract `var` is supported as a getter and setter pair **[V]** (E-50). |
| A `final` member, an abstract `inline` member, an abstract member that is not public, an abstract type member, a higher-kinded type parameter, an unsatisfied self type, trait parameters | Not proxyable: no generated class can implement or override it, or calls to it would not reach the proxy. R131 **[V]** (E-50). |
| A trait initialiser that is not inert (D4) | Not proxyable: creating a trait proxy runs every trait initialiser of the shape **[V]** (E-50, milestone 1). The rule is the one of S5 below. R131. |
| Abstract and concrete `def`, overloads, generic members, several parameter lists, symbolic names; value-class, by-name, repeated, union, intersection and generic-array types in signatures | Supported **[V]** (E-50). A value-class result under a generic member's erasure (`NameBox extends GBox[Name]`), not proxyable in phase 5, is proxyable: the compiler writes the bridge of the generated override **[V]** (E-50, the negative fixture). |
| A member the generator cannot invoke or whose property it cannot read; a member with a parameter of opaque type, not invocable until 6a-T (16.6) | Not proxyable. R131 **[V]** (E-45) |
| An inline method that is not abstract | No obstacle: never called through a proxy **[V]** (E-45) |
| A described base trait that is not proxyable; a base trait of another module whose manifest records no members | Not proxyable: its members are dispatched through its metadata (ADR-012) or unknown. R131 **[V]** (E-45, E-50) |
| A trait without descriptor | Not proxyable: no module describes it, so no generated proxy can dispatch its members. R131 |
| Two traits of one shape whose members no Scala class can implement together | Shape rejected. R132 |

**Class forms.** What the generator decides for a requesting class of the module **[V]** (E-50, milestone 3, the negative check):

| | S4: intercepted subclass | S5: delegating class proxy |
|---|---|---|
| Class | Public at a stable path; not final, sealed, abstract, a value class or an object; no unsatisfied self type, no higher-kinded type parameter; a public primary constructor listed by its descriptor | The same, but abstract classes are allowed: the proxy implements the abstract members |
| Construction | The class's own, with its arguments | Inert (D4): the class body, the arguments to the superclass constructors and the trait initialisers hold only literals, constructor parameters, `Nil`, `None` and allocations of a fixed list (empty standard collections of Java and Scala, atomics, locks, `TrieMap`). A Java superclass other than `Object` counts as not inert; a default getter that runs code blocks S5 |
| Members | Overrides the members listed in 11.3 | Every public member must be a delegable `def`. A `val`, `lazy val`, concrete `var`, `final`, `inline`, package-private or undescribed public member blocks S5 (D3) |
| Ancestors | Members of this run's described classes and traits, and of other modules' proxyable traits as their manifests record them. A described ancestor class of another module blocks both forms (CDI's RR-29, 6a-P) | The same |

The inertness rule is syntactic and closed by construction: an expression form it does not list is not inert. That the listed forms are sound is reasoned, not proven: the negative check has one class per rule, and a negative test per expression form is not written **[A]** (11.10).

### 11.5 Support matrix

| Case | Behaviour |
|---|---|
| Bean with a proxyable trait that needs contextual resolution or interception | Supported through a trait proxy. The class itself is never extended, so it may be final or a case class **[V]** (E-22, E-50). |
| Bean class without proxyable trait | S4 for interception, S5 for contextual resolution where the class qualifies (11.4) **[V]** (E-50, checks 17 and 19). Without any form: R130, a warning, with `reflectionStrict` an error, naming the class, the annotation and both reasons **[V]** (E-45, E-50). **[D]** `@proxied` has an argument `optional: Boolean = false`: a class without a proxy whose requests are all optional, every route from the annotation to `@proxied` through meta-annotations saying `optional = true`, gets R130 as an info, and the requesting framework decides (decision 4(b) of phase 5) **[V]** (E-45, check 16). Whether `@proxiedResult` and `@proxiedParameter` take the same argument is open **[Q-45]**. |
| Method declared in a proxied trait, abstract or concrete | Intercepted. A concrete trait method of a delegating proxy is dispatched to `target.m(…)`, so an override in the class runs **[V]** (E-22, E-50). |
| Public method declared only in the class | Through a trait proxy: not reachable and not intercepted; an interceptor annotation on it is R133 **[V]** (E-45). Through S4 or S5: overridden like any member of the class (11.3). R133 also names members no class proxy overrides **[V]** (E-50). |
| Self-invocation | Delegating proxies: not intercepted, the target calls itself directly **[V]** (E-22). S4: intercepted, because `this.m` reaches the override; `proceedToTarget` lets a framework suppress it with its own state (RR-27) **[V]** (E-50, checks 17 and 18). This is Jakarta's generated-subclass behaviour; CDI keeps it intercepted (its Q-C15). |
| Calls made by the class's own constructor (S4) | Not intercepted: the handle is still `null` (11.2) **[V]** (E-50, check 17) |
| `val`, `lazy val`, concrete `var` | Not delegated per call (D3): a trait with one is not proxyable, a class with a public one gets no S5; S4 does not intercept `val` reads and returns the instance's own value **[V]** (E-50) |
| Abstract `var` and parameterless `def` in traits | Resolved on the current target on every call; they reach interceptors as `Property` members **[V]** (E-50) |
| `final`, `protected`, `private` members of a class | Not overridden, not intercepted (11.3) **[V]** (E-50) |
| Trait initialisers and trait parameters | A trait proxy runs the initialisers of its shape, which D4 requires to be inert; a trait with parameters is not proxyable **[V]** (E-50) |
| Method declared by several traits of one shape | One override; the context carries the most specific declaration (11.3). |
| Target source returns `null` or an object of the wrong type | `ArgumentTypeException` before the chain |
| Unchecked exceptions and errors | Propagate unchanged **[V]** (E-22, E-50) |
| Checked exceptions | Propagate unchanged: a generated Scala override rethrows whatever the target throws. Phase 5's `UndeclaredThrowableException` (R16) is gone with the JDK proxies, and R134 is not issued any more **[V]** (E-50: the code defines R134 and never reports it). |
| Asynchronous results (`Future`, effect types) | The chain sees the call that creates the value; an interceptor can act on its completion and so extend resource lifetimes **[V]** (E-22). The target is resolved once, at call time, and stays bound to that invocation. Reflection keeps no thread-bound state. |
| Target-less proxy, abstract method | Answered by the downstream `ProxyHandler` |
| Target-less proxy, concrete trait method | Routed to the `ProxyHandler`, as in phase 5. Running the trait's own implementation through `super` is now possible **[A]** (E-50, section 2.6) and not offered: whether a framework needs it is open. |
| Value-class, by-name, repeated and generic-array parameters | Supported with the member's own types (11.2) |
| Generic traits and classes | Supported; a generic trait proxy carries type parameters; arguments are checked against the erased classes, as for every invocation (10.3). |
| `getClass` of a proxy | The generated class. `ClassRegistry` lookups by run-time class must map a proxy to its bean class's descriptor **[A]**; `isProxy` recognises the framework's generated proxies exactly. |
| Unregistered shape or class | `UnregisteredProxyShapeException` on every platform |
| Constructor interception | Not a proxy case: the downstream framework wraps the construction, which for S4 is `newIntercepted`. |

Every supported row is covered on the JVM and in a native image by checks 01 to 20 of the phase-5 suite, and on Scala.js and Scala Native by the same checks but check 12 **[V]** (E-50); every unsupported row and every property of 11.4 by the negative check, which raises the expected diagnostics of R130 to R139 and compiles the generated code of the odd cases (Java superclass, `inline`, package-private, `lazy val`, concrete `var`), or by a check at run time (`UnregisteredProxyShapeException`) **[V]** (E-50). A Java *hidden* interface cannot be written in source, so no build describes one **[A]**.

### 11.6 Run-time API

```scala
package com.anjunar.scalaee.reflection.intercept

trait TargetSource[+T]:
  def target(): T                                   // called once per invocation, before the chain

trait InvocationContext:
  def target: Any
  def member: Member                                // a Method, or a Property for abstract var and parameterless def
  def parameters: Seq[Any]                          // empty for a property read, the new value for a property write
  def proceed(): Any
  def proceedWith(parameters: Seq[Any]): Any        // validated like any invocation
  def proceedToTarget(): Any                        // the terminal call without the rest of the chain (RR-27)
  def attributes: scala.collection.concurrent.Map[String, Any]

trait Interceptor:
  def aroundInvoke(context: InvocationContext): Any

trait ProxyHandler:                                 // target-less proxies
  def invoke(proxy: AnyRef, member: Member, arguments: Seq[Any]): Any

enum ObjectMethods:
  case Identity                                     // equals and hashCode by proxy identity, descriptive toString
  case Target                                       // all three delegated to the target
  case TargetToString                               // only toString delegated (CDI's RR-18)

final class ProxyShape(val id: Int, val interfaces: Seq[ClassDescriptor[?]])

trait ProxyFactory:                                 // registry.proxies
  def shapes: Seq[ProxyShape]
  def shapeOf(cls: ClassDescriptor[?]): Option[ProxyShape]
  def shapeFor(interfaces: Seq[ClassDescriptor[?]]): Option[ProxyShape]   // the registered shape of a set, any order
  def proxyability(cls: ClassDescriptor[?]): Either[String, ProxyShape]   // the reason of 11.4 where there is none
  def newProxy(shape: ProxyShape, source: TargetSource[AnyRef], interceptors: Member => Seq[Interceptor],
               objectMethods: ObjectMethods = ObjectMethods.Identity): AnyRef
  def newTargetless(shape: ProxyShape, handler: ProxyHandler): AnyRef
  def isProxy(value: Any): Boolean                  // exact: a generated proxy with this framework's handle
  def classShape(cls: ClassDescriptor[?]): Either[String, ProxyShape]     // S5: the class's own shape, or why not
  def interceptable(cls: ClassDescriptor[?]): Either[String, Unit]        // S4: whether, or why not
  def newIntercepted[T](cls: ClassDescriptor[T], arguments: Seq[Any],      // S4: the instance, constructed with the
                        interceptors: Member => Seq[Interceptor]): T       // primary constructor's arguments
```

Semantics: the interceptor function is evaluated once per member and proxy, not on every call. Interceptors run in the order of the sequence the caller supplies; ordering policy belongs to the caller. Exceptions propagate unchanged through the chain. An interceptor may skip `proceed`, call it more than once, or replace the arguments. An `InvocationContext` is a plain value, not bound to a thread: `proceed` may be called from another thread, for example by an interceptor that continues asynchronously, and the attributes map is thread-safe **[V]** (E-22, E-50; on Scala.js there are no threads). The S5 shape of a class is created with `newProxy` and `newTargetless` like any shape.

**As built [V]** (E-50). The API is in `scala-ee-reflection-api` (package `intercept`) as listed, the same on every platform; `ClassRegistry.proxies` and `ClassDescriptor.proxyShape` (7.2) exist, and `UnregisteredProxyShapeException` is in the error model (7.5). `UnmappedProxyMethodException` is removed: a generated proxy overrides exactly the members of its list, so no call can fail to map (milestone 4). The SPI side is `spi.ProxyModule`, `spi.ProxyHandle`, `spi.GeneratedProxy` and `spi.InterceptedProxy` (10.1). The runtime (`runtime.proxy`) builds the pipeline of 11.2: per shape and per intercepted class a runtime created on first use, with the member array; the target resolved once per invocation and checked before the chain; the chain a value per step; the attributes map created on first use and shared by the contexts of one invocation. The attributes map is the runtime's own `Attributes`, a `concurrent.Map` whose operations hold the map's lock: `TrieMap`, whose nodes are Java sources of the standard library, did not link on Scala.js (123 linking errors) **[V]** (E-50, milestone 5). `ProxyShapes` lists the shapes from the indexes in module id order; where two modules register one combination it is one shape, the first module's, by the code, not yet tested; a shape whose interface no module describes is left out and named in the message of a later request. **[D]** `ProxyTesting`, a public object of the runtime with a factory of another creation function, used by unit tests, stays as a documented test seam until the test kit of 6c replaces it (decision 6 of phase 5); production code never reaches it.

### 11.7 What stays outside

Binding resolution (which interceptor for which annotation), ordering and priorities, scopes, context propagation across asynchronous boundaries, transaction and resource lifetimes, lifecycle callbacks, the choice between the proxy forms of 11.1 and constructor interception are downstream concerns. Reflection's part is a chain that works whatever the platform propagates, the forms and their reasons, and `Method.returnType`, which lets a framework choose an asynchronous strategy when it assembles a chain.

### 11.8 Measured cost

From the generated proxies' milestone 6 **[V]** (E-50, its 11.6), measured on the same machine on the same day before (`04d60c4`, phase 5's JDK proxies, ABI 3) and after (`cbea661`, generated proxies, ABI 4), each side from its own snapshot worktree, one `sbt --server -batch` process per step, with other sessions open on the machine, so the numbers stay indicative. The method `++(x: Int): Int` for trait proxies as in AP0-P, and `Tariff.price(Int): Long` for class proxies. HotSpot through JMH (2 forks, 5 × 1 s warm-up and measurement, ± the 99.9 % error); the native image through the loop harness (20 million calls per round, the median of five rounds after two warm-up rounds). The C2 runs were made with the process affinity set to the logical processors 0 to 15 (`0xFFFF`): without it, every variant of four earlier C2 runs became 2 to 2.5 times slower in a late warm-up iteration, cause not established **[A]**. ns per call:

| Variant | HotSpot with Graal JIT | HotSpot with C2 | Native image |
|---|---|---|---|
| Direct call | 0.484 | 0.372 | 0.67 |
| JDK proxy whose handler uses `Method.invoke` (14.4 baseline; built by the benchmark, no part of the framework) | 3.069 | 2.622 ± 0.506 | — |
| Trait proxy, fixed target, 0 / 1 / 3 pass-through interceptors | 4.654 / 4.580 / 5.636 | 6.966 / 7.116 / 22.420 | 8.04 / 11.68 / 14.03 |
| Trait proxy, contextual target (a volatile read), 0 / 1 / 3 | 4.441 / 4.605 / 5.724 | 7.224 / 7.706 / 24.364 ± 3.619 | 7.98 / 10.74 / 14.11 |
| S4, intercepted subclass, 0 / 1 / 3 | 2.444 / 2.749 / 3.701 | 2.440 / 2.761 / 23.041 ± 3.557 | 5.03 / 8.97 / 11.78 |
| S5, delegating class proxy, fixed target, 0 / 1 / 3 | 4.264 / 4.393 / 5.523 | 4.616 / 4.736 / 21.679 | 9.79 / 12.03 / 14.38 |
| Phase 5's JDK-based trait proxy the same day, fixed target, 0 / 1 / 3 | 5.966 / 6.384 / 7.014 | 8.271 / 8.473 / 22.522 | 10.61 / 11.85 / 12.35 |

The errors of the proxy rows are ± 0.023 to ± 0.090 ns on the Graal JIT and ± 0.061 to ± 1.417 ns on C2 but where given. Trait proxies are 20 to 30 % faster than phase 5's on the Graal JIT and 10 to 16 % faster on C2 without interceptors and with one; with three interceptors on C2 every proxy takes 22 to 24 ns, as before. S4 is the fastest proxy, at or below the 14.4 baseline. **In a native image, three interceptors cost 1.7 ns more than phase 5's (+14 %)**, not profiled; phase 5's own values were 10.35, 11.80 and 12.35 ns. **[D]** This path is profiled in 6b; without a fix there, this table's values stand as the reference of section 19's overhead criterion (decision (4) of 2026-12-03). The loop harness's own baselines moved between the two runs (direct call 0.84 → 0.67 ns, a JDK proxy whose handler calls the target directly 1.49 → 2.21 ns), so native differences under about 0.7 ns are not attributable to the proxies **[A]**.

* **Allocation** (JMH `gc.alloc.rate.norm`, bytes per call). On the Graal JIT about zero in every variant. On C2: trait proxies 56 / 56 / 200 with 0 / 1 / 3 interceptors (phase 5: 56 / 56 / 176); S4 and S5 ≈ 0 / ≈ 0 / 208. The 56 bytes are the generated override's argument array and the boxes of argument and result, which phase 5 counted as the JDK proxy's own; class proxies build the same array but C2 removes it, presumably because it inlines the small dispatcher of `Tariff` and not the large one of `Exotic` **[A]**. Three interceptors cost 24 bytes more than in phase 5: an `InvocationContext` gained a seventh reference field, the handle that `proceedToTarget` uses, 48 bytes instead of 40 **[A]**, and C2 still does not scalar-replace a chain of three contexts. **[D]** Section 19's allocation criterion reads "nothing beyond the generated override's argument array and boxes" (decision (3) of 2026-12-03); under it phase 5's verdicts stand. A context form that C2 can scalar-replace through a recursive chain stays a phase-6 experiment (decision 8 of phase 5; 6b).
* **Executable size** (1, 10 and 100 shapes of a five-member trait requested by a final class, against the same members called through descriptors, `--exact-reachability-metadata`): **13,777 bytes per shape** attributable to the proxy (phase 5: 16,798 the same day) and **131,072 bytes once** (phase 5: 253,952), accurate to about ± 41 bytes per shape, since image sizes are multiples of 4,096. With open classes, each with its trait proxy, S5 and S4: **41,663 bytes per class**, of which the two class forms add 27,886, and 204,800 once. A module's `Proxies` creates every trait and S5 proxy through one switch and every S4 instance through another, so a program that creates any delegating proxy of a module carries every S5 class of it, and one that creates any intercepted instance every S4 class **[A]**; hence decision (1b) (11.4). A program without proxies pays nothing measurable: the synthetic module's executable grew by 12,288 bytes, within the variation between builds of the same code, the annotation checks' not at all **[V]** (E-50).
* **Class files** per shape: `Proxy$<n>` 2,639 bytes; with `Proxies`, the module class and the descriptor classes 8,679 bytes per shape against 5,839 with JDK proxies; an open class with all three forms 15,093 bytes. The descriptor classes shrank by 104 bytes per shape, the JVM keys being gone. The reasons for missing class forms take 132 bytes per final requesting class, the same text each time, 13,200 bytes in the 100-shape module (decision (2), 11.4). The 14.4 budget "generated class file per class" is measured on the synthetic module, which has no shapes and changed only in the ABI lines and the keys, so it was not measured again.
* **First use of a shape**, 100 shapes, medians over shapes 2 to 100, five fresh JVMs and one native run: on HotSpot the first proxy of a shape takes 97 to 110 µs (phase 5: 805 to 969, when the JDK spun the proxy class) and its first call 216 to 263 µs (phase 5: 44 to 54; not profiled); in a native image 2.3 µs and 8.5 µs. Later calls 2.2 µs and 0.1 µs. All 100 shapes, proxy and first call: 40 to 48 ms on HotSpot (phase 5: 109 to 126), 1.20 ms native (1.64). With an AOT cache (13.6) not measured.
* **Corpus.** The encoded indexes of the three corpus JARs shrank by 1.5 to 2.0 % with the keys gone; diagnostics are unchanged code by code and the generated code compiles **[V]** (E-50, its 11.8).

Where the handle's time goes was not profiled. Not measured: per-call cost and size on Scala.js and Scala Native, which 14.4 does not ask for.

### 11.9 Requirements of the CDI draft

The CDI draft (`scala-ee-cdi/docs/ARCHITECTURE.md`, section 14) lists what it needs from Reflection as RR-1 to RR-29. Those that concern proxies, as the generated proxies left them (E-50) and with the phase-6 work package that takes each open one (18):

| Id | Requirement | State |
|---|---|---|
| RR-1 | Proxy runtime and API: `registry.proxies`, `TargetSource`, `Interceptor`, `InvocationContext.member`, `ObjectMethods`, `isProxy`, `newTargetless`, `shapeFor` | Met on every platform (11.6) **[V]** |
| RR-2 | Shape requests through meta-annotations, transitively | Met (11.4) **[V]** |
| RR-3 | Shapes from producer result types | Met for traits: `@proxiedResult` (11.4) **[V]**. A class result type gets no S5 unless the class requests a proxy itself: 6a-P |
| RR-4 | Proxyability and shape facts with reasons, at run time and in the manifest | Met and extended: `proxyability`, `classShape`, `interceptable`; infos R138, R139 **[V]** |
| RR-10 | `reflectionProxyShapes`, and a documented contract for downstream plugins | Setting built **[V]**; the contract in the framework-author guide of 6c |
| RR-11 | Run-time duplicate rules | Built for classes (9.6); for shapes, one combination registered by two modules is one shape by the code, not tested |
| RR-15 | Java interfaces in shapes | Met for described ones on the JVM and in a native image **[V]**; JDK interfaces open **[Q-43]**: 6a-P |
| RR-18 | `toString` delegated, identity kept | Met: `ObjectMethods.TargetToString`; an S4 instance keeps its own object methods **[V]** |
| RR-19 | A build-time report of self-invocations | Not built: the generator does not enter method bodies: 6a-P |
| RR-20 | Invocable signatures with opaque types | 6a-T (phase 4's milestone 6); a trait with an opaque-typed parameter becomes proxyable with it **[A]** |
| RR-21 | No diagnostic for a class without proxy | Met for classes: `@proxied(optional = true)` (11.5) **[V]**; the same option on `@proxiedResult` and `@proxiedParameter` is Q-45: 6a-P |
| RR-22 | Shapes requested by a parameter annotation (`@Delegate`) | Met for traits: `@proxiedParameter` (11.4) **[V]** |
| RR-26 | Class proxies that do not run the bean's constructor with stand-in arguments | Letter not attainable in Scala source **[V]** (E-50, milestone 1); intent met: S4 runs the constructor once with the real arguments, S5 only for a class whose construction is proven inert, a trait for the rest |
| RR-27 | Both forms with defined semantics, and `proceedToTarget` | Met: trait proxies and S5 delegate, S4 intercepts, `proceedToTarget` (11.2) **[V]** |
| RR-28 | `newIntercepted` through the constructor CDI chooses | Public primary constructor only (decision (1c), 11.4): decided in 6a-P |
| RR-29 | Class proxies for classes with a described ancestor class of another module | Not built: a manifest records member lists for proxyable traits only: 6a-P |

RR-5 (a root-driven scope following CDI's discovery) is a scope change of 9.1, measured in 6b; RR-6 and RR-7 are met by phase 4 (9.4, E-51), RR-8 with signature skeletons on by default from 6a-T (6.5); RR-9 needs nothing; RR-12 (source positions for build-time tools) and RR-24 (an index of member-level annotations) are 6a-P; RR-13 and RR-23 are 6a-T; RR-14 is 6b; RR-16 and RR-17 stay as built; RR-25 is met.

### 11.10 Open points

Carried into phase 6 (18) from E-50 **[A]**:

* **S5:** private state reached through another instance of the class (`other.secret` runs on the proxy's placeholder state, because the check does not read method bodies); described ancestor classes of other modules (RR-29); placeholders for value-class, opaque-type and `using` parameters, which the fixture's S5 classes do not have. 6a-P.
* **The inertness rule:** a closed rule set with a negative test per expression form. 6a-P.
* **Not tried or not considered:** `TrieMap` on Scala Native; serialisation of proxies; `js.Object` subclasses on Scala.js; `inline`, extension and `given` members of proxied classes; package-private members of a class from another module whose proxy a `@proxiedResult` request generates elsewhere. 6a-P.
* **Not profiled:** three interceptors in a native image; the 0.24 ms first call of a shape on HotSpot; the 56 bytes per call that trait proxies over `Exotic` allocate on C2 while class proxies allocate nothing. 6b.
* **Not run in revision 11's first state:** Linux, CI, the CI-only steps with Scala 3.10.1. Since the addendum: run 47146317219 on `master` at `5345ed4` ran every CI step of the generated proxies on Linux and Windows and with Scala 3.10.1, green (E-52).

---

## 12. Build integration

### 12.1 sbt wiring

```text
Compile / compile ─▶ Reflect / reflectionGenerate ─▶ Reflect / compile ─▶ Compile / products
                      (cached in the sbt 2 action cache;                       │
                       output: one archive, 12.1)                              │
Test / compile ────▶ ReflectTest / reflectionGenerate ─▶ ReflectTest / compile ─▶ Test / products
                                                                              ▼
            JAR mappings and exported products (JARs, or directories with exportJars := false):
            Runtime and Test classpaths, downstream projects
```

This wiring was built in a spike and then used for AP0 **[V]** (E-20, E-21); phase 3 moved it into the plugin, stored the generated output as one archive and made the pass's products products of the base configuration (E-42). The fallback of the first draft, a generator that compiles its own output, is not needed.

* **Configurations.** `Reflect` and `ReflectTest` are hidden configurations that extend nothing and receive sbt's standard compile settings. They compile generated sources only. One function wires a pass for a base configuration; it is used for `Compile` and for `Test`.
* **Compiler options of a pass.** The project's options plus `-Xno-generic-signatures`: generated classes carry no `Signature` attributes, which Scala 3 would otherwise write for every class with a superclass other than `Object`, repeating the SPI's class name in each. Only Java compilers and Java reflection read them, and generated classes are no API (ADR-004). It saves 107 bytes per generated class on the synthetic module and changes no behaviour **[D]** (decision on Q-35) **[V]** (E-39). The options of the base configuration are unaffected.
* **Classpath of a pass.** The class directory of the base configuration, the base configuration's dependency classpath and `scala-ee-reflection-api`. Never the base configuration's exported products: with `exportJars` they are the JAR that contains this pass's output, which would be a cycle.
* **The class directory entry carries the Zinc analysis of the base configuration.** Zinc never re-checks classes in a plain directory on the classpath. Without the analysis, generated bytecode went stale when a referenced class changed its erased signature, and the program failed with `NoSuchMethodError`. With it, Zinc tracks the dependency as it does between projects **[V]** (E-20). This corrects the first draft of this section.
* **Cached task.** `reflectionGenerate` is a cached task of sbt 2. Its inputs are the contents of the class directory, the content hashes of the dependency classpath (`reflectionDependencyClasspath`), the generator and inspector JARs and the settings. Each input is computed by a small uncached task, because a cached task that reads the file system itself would return stale results. Because the dependency classpath is part of the key, every change of an upstream JAR runs the dependent module's generator again, whatever Zinc decides; this is what keeps copied annotations current across modules **[V]** (E-31, 8.7). Its output is one archive (below). On a cache hit sbt restores the archive and the generator does not run.
* **Generated output as one archive [V]** (E-42). The generator writes everything it generated, sources, resources and its diagnostics, into one deterministic archive (`--archive`: entries sorted, a fixed time stamp, deflated) from the texts it already holds, and writes the directories as before. `reflectionGenerate` declares that one file (`Def.declareOutput`) and returns its reference; a marker next to it records the archive's hash and whether the generator wrote the directories or they were extracted. An uncached task `reflectionOutputs` brings the directories to the archive's content after a cache hit, with the sync semantics sbt used (missing written, changed replaced, extra deleted, unchanged untouched, so that Zinc sees nothing), and does nothing while the marker names the current archive. Returning to a state built before restores the generated sources from the archive; `clean` makes the generator run.
* **Cost of declaring the outputs.** Until phase 3 the cached task declared three output directories, and sbt stored the directory of generated sources in its action cache synchronously, packing every file with a manifest that hashes it: 9.4 to 9.7 s for 1,014 files on Windows, against 2.3 to 2.8 s for the generator itself **[V]** (E-24, E-42). Declaring the archive takes 12 ms, and the task's overhead over the generator's own time fell from about 450 ms to about 100 ms per edit, 0.27 s off the edit cycle **[V]** (E-42). The clean build did not get faster by the same amount: sbt's `managedSources` stamps every managed source by content and is now the first task to read the freshly written files, 7.2 to 10.0 s on the synthetic module. On this Windows machine the first read of a freshly written file costs about 6 to 7 ms and every later read about 0.1 ms **[V]**, with on-access scanning of Microsoft Defender as the likely cause **[A]**; before phase 3 the store was the first reader, so most of its 9.4 s was that read, and removing the store took about 2 s off **[A]**, by subtraction. Whichever task reads first pays it, the compiler if nothing else does; on runners without on-access scanning it is expected to vanish **[A]**. A parallel read of the new files before sbt stamps them took 2.9 s instead of 7.3 s in a probe; whether to build it is open **[Q-39]**.
* **Output discipline of the generator.** It rewrites a file only when its bytes differ, deletes a file before writing it (a file restored from the cache can be a link into the cache), and removes everything in its output directories that it did not generate.
* **Compile runs the pass.** Since the follow-up of phase 3 the base configuration's `compile` is sbt's compilation (`reflectionBaseCompile`, `Defaults.compileTask`) followed by generation and the second pass, so a plain `compile` runs them, reports errors in generated code and fails when the generator or the pass fails, also in strict mode; a no-op `compile` still runs neither generator nor compiler (scenario 8) **[V]** (E-42, section 16). Before, `Reflect / compile` was triggered by `Compile / compile`, and sbt does not fail a command for a failed triggered task: `compile` printed the error and succeeded, while `package`, `run`, `test`, `publish` and downstream builds failed **[V]** (E-42).
* **Generator process.** In-process by default, in a class loader built from the generator JAR and the `scala3-tasty-inspector` of the module's `scalaVersion`, which a hidden tool configuration resolves. The loader's parent is the platform loader, so nothing of the metabuild's Scala leaks in. Loaders are cached by the content hashes of their JARs. On Windows the loader works on copies of the JARs, because an open loader locks them; the copying is serialised, because parallel generator tasks that copied the same JARs failed with `AccessDeniedException` **[V]** (E-31). Forking remains the option for a JDK other than sbt's. A warm in-process call took 50 to 350 ms on small modules and 1.36 s on the synthetic module of 1,112 classes, a forked call 1.1 to 1.5 s on small modules **[V]** (E-20, E-21, E-24).
* **Packaging.** The pass's products, its class directory and resources, are products of the base configuration, and sbt derives from `products` both the JAR mappings and, with `exportJars := false`, the exported directories **[V]** (E-42; A-18 resolved). In sbt 2 `exportJars` defaults to `true` **[V]** (E-12), so downstream projects, `run` and `test` see JARs that contain the generated classes, the service file and the manifest **[V]** (E-20, E-42); with `exportJars := false` they see the generated class directory. Until phase 3 the pass appended its JAR mappings, which a directory classpath never saw. **[D]** The `$$Reflection` TASTy files are left out of the JAR, one filter on the base configuration's `packageBin` mappings; `Module.tasty` stays, because the Scala 3 compiler needs it to compile the module list of 9.3 (decision on Q-18). They are the largest part of a described module's JAR, 37 to 46 % compressed, and nothing reads them at run time or when downstream modules compile; tools that scan TASTy do (adoption, IDE indexers, TASTy-MiMa) **[V]** (E-42). Built in the follow-up of phase 3 **[V]** (E-42, section 16): one filter on the base configuration's `packageBin / mappings`, which `packageInternal` takes too; the class directory keeps everything, which `exportJars := false` puts on the classpath. The synthetic module's JAR entries shrank from 9,284,987 to 5,886,716 bytes compressed, 37 % less; the link check's Scala.js and Scala Native module lists compile against `Module.tasty` from the JARs.
* **Proxies.** The generator writes the module's `Proxies.scala` (11.3) among its sources, the same on every platform, and no resource for proxies; the plugin passes `reflectionProxyShapes` **[V]** (E-50, milestones 2 and 4). Until ABI 4 it also wrote the JDK proxy shapes to `META-INF/native-image/<organization>/<module>/reachability-metadata.json`, with `organization` and `moduleName` passed as `--native-image-dir`, on the JVM only (E-45).

Properties of sbt 2.1.2 the integration has to live with **[V]** (E-20, E-21, E-24, E-26, E-30):

* The action cache is global by default. Returning to a state that was built before is a cache restore, not an incremental compilation, and that includes compile failures, which sbt replays for inputs it has seen. A stale output would be stored and, with a remote cache, shared; correct invalidation therefore matters more than under sbt 1, where `clean` always repaired it.
* Side-effecting tasks need keys that opt out of caching. A cached task is keyed without the values its body captures: a helper that set `Compile / mainClass` from a parameter gave every project the first project's value, silently; `Def.uncached` avoids it. The plugin sets tasks from parameters and needs the same care.
* A bare setting in `build.sbt` applies to every subproject: a task defined that way ran once per project when invoked from the implicit root.
* `dependsOn(project)` does not pass on runtime-scoped dependencies of that project.
* On Windows the sbt server holds exported JARs open, and every command re-packages them: about 2 s per JAR on a no-op build, during which neither generator nor compiler runs. The thin client cannot start its server from Git Bash when sbt is installed under a path with spaces.
* An exception inside the generator reaches sbt wrapped; the runner unwraps it and reports the generator's message with module and file **[V]** (E-42).
* Only `clean` invalidates a scope of the action cache (`ActionCache.invalidateScope` is `private[sbt]`): deleting stale class files makes the next `compile` restore them **[V]** (E-42; R20).
* `cacheStores` takes any number of stores, writes to all and reads from the first that has an entry: a second disk store in a directory of its own works as a remote cache, restored with an empty local store; sbt's gRPC store is untested **[V]** (E-42; A-18).

### 12.2 Plugin surface

| Key | Default | Purpose |
|---|---|---|
| `reflectionScope` | `ReflectionScope.All` | Discovery scope: `All` or `Annotated` (9.1) |
| `reflectionInclude`, `reflectionExclude` | everything, nothing | Globs over full class names: `*` within a segment, `**` across |
| `reflectionAdopt` | empty | Dependency classes to describe in this module (9.1) |
| `reflectionProxyShapes` | empty | Proxy shapes known only at application assembly, `Seq[Seq[String]]`: each entry names traits, or one class whose minimal set is meant, by Scala full name or JVM binary name (11.4; generator `--proxy-shapes "a,b;c"`); built in phase 5, tested in this repository's build, not yet in a scripted test (E-45) |
| `reflectionStrict` | `false` | Generator warnings and registry conflicts become errors |
| `reflectionGenerate` | task | Runs the generator; its output is one archive (12.1) |
| `reflectionOutputs` | task | Brings the generated directories to the archive's content after a cache hit (12.1) |
| `reflectionArchive` | — | The archive's location |
| `reflectionReport` | task | Writes `reflection-report/<configuration>/<module id>.txt`: described classes with their encoded size; classes not described with the reason (R104, R111, R113, R114, R122); members described but not invocable, readable, writable, updatable or without defaults, with the reason; the Java annotations the generator lists (8); other diagnostics; metadata size; the decoded model. It runs the generator once more into a scratch directory with `--report` |
| `reflectionModuleList` | `true` where sbt's `platform` is not `jvm` | Generates and compiles the module list of a linked program (9.3) |
| `reflectionVersion` | the plugin's version | Version of the framework artifacts the plugin adds |
| `reflectionManagedDependencies` | `true` | Whether the plugin adds the framework artifacts and resolves the generator; a build that compiles the framework itself turns it off and supplies the generator through `reflectionGeneratorClasspath` |

Enabling the plugin on a project adds `scala-ee-reflection-api` to the compile classpath, because generated code and the directives `@reflect`, `@unreflected` and `derives PrivateAccess` need it, `scala-ee-reflection-runtime` to the run-time classpath on the JVM and to the compile classpath on Scala.js and Scala Native, whose linkers read `Compile / fullClasspath` (decision P3 of the Scala.js core; E-48), and resolves `scala-ee-reflection-compiler` with the TASTy Inspector of the project's Scala version in the hidden configuration `ReflectTool`, all in the plugin's own version. A build needs one `addSbtPlugin` line in `project/plugins.sbt` and `enablePlugins(ScalaEeReflectionPlugin)` on each project to describe; the plugin is not triggered for every project, because the framework's own projects must stay undescribed **[V]** (E-42). Whether "one line of configuration" (19) asks for a second, automatically triggered plugin for single-project builds is open **[Q-41]**. Published, the POM depends on `scala-ee-reflection-api` (compile) and `-runtime` (runtime) and names neither the generator nor the inspector **[V]** (E-42); a published Scala.js or Scala Native library names the runtime in compile scope **[A]**, not yet published and inspected (E-48). On a Scala.js project the plugin needs one `addSbtPlugin` line next to `sbt-scalajs` and `enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)` (13.7).

### 12.3 The brief's build questions

| Question | Resolution |
|---|---|
| Cyclic compilation dependencies | None by construction. Generated code depends on application classes. Application code reaches generated code only through `ServiceLoader` at run time. The `TypeToken` macro needs `scala-ee-reflection-api` only. |
| Incremental compilation | Two cooperating mechanisms. The generator re-extracts the module when an input changes and rewrites only files whose content differs. Zinc compiles `Reflect` incrementally with the base configuration's analysis attached (12.1): unchanged files are not recompiled, and a change in application classes that alters generated bytecode without altering generated text is caught by Zinc's API tracking, verified for a value class that becomes an ordinary class **[V]** (E-20, E-21). In AP0, 23 of 24 scenario steps gave a result identical to a clean build; with ABI 2 and every later change every scenario does except that one (E-24, E-29, E-31, E-34). The exception: when the constructor of an annotation class changes, Zinc does not recompile the classes that use the annotation; their TASTy is stale. With the error isolation of phase 1 the generator reports the stale class as R111 and skips it, where it used to stop; the incremental build still differs from a clean one, and a clean build repairs it (R20). Since phase 3 this is the defined behaviour of scenario 9, asserted by the scenario script: every unreadable TASTy file is reported as R111 with the repair, nothing stale is described, `clean` repairs, and under sbt 2 it must be `clean`, since a second `compile` restores the stale output from the action cache **[V]** (E-42). **[D]** An unreadable TASTy file in the module's own class directory is an error of the generator task by default, which stops the build; R111 stays a warning for library classes, and the generator still describes the rest (R4) (decision on Q-17). Built in the follow-up of phase 3 **[V]** (E-42, section 16): such a file is an R111 error with the repair, the generator describes the rest and writes its output, then fails, and with it `compile` (12.1); a file of an adopted class stays a warning. The command-line option `--own-unreadable error\|warning` (default `error`) lets the corpus run keep R111 a warning for the libraries it hands to the generator as a class directory; no sbt setting turns the error back into a warning, because the repair is one clean build. Two further rules: generated code must not end a block with an expression whose type mentions a block-local value, because the typer then widens paths to declared types and type aliases land in the generated TASTy, so that an incremental build differs from a clean one (scenario s5a; the ascribed `match` of 4.4) **[V]** (E-29); and a change to a private member reaches the generated class only through the generator, since Zinc does not count private members as API (10.6) **[V]** (E-30, E-31). |
| Metadata invalidation | Inputs are content hashes of the class directory, the dependency classpath, the generator and the settings. A parent class changed in an upstream module changes that module's JAR hash, and the dependent module's generator runs again **[V]** (E-31). sbt 2 caches tasks by input hash, so no private state file is needed **[V]** (E-20). The generator owns its output directories and deletes files whose source class disappeared **[V]** (E-21). |
| Cost of whole-module extraction | Linear in module size and paid only when an input changed: about 2.9 ms per class with a warm loader, 2.8 to 3.2 s for 1,112 classes in AP0 **[V]** (E-21); with ABI 2 the generator took 1.6 s of an edit's 2.4 s **[V]** (E-24). On a module of that size it is the largest part of an incremental edit, and hashing the class directory costs about 150 ms per command. **[D]** No partial extraction in 1.0 (decision on Q-13): a probe in a warm loader gave 69 ms for one TASTy file, 717 ms for 10 and 1,101 ms for 100 against 2,127 ms for all 1,012, so an edit would save at most about 0.6 to 1.3 s of the 2.29 s edit cycle **[V]** for the probe, **[A]** for the saving, while a correct partial run must also find the subclasses of a changed class, the array element types its signatures name, every class when the dependency classpath or the selection changed, and the classes whose TASTy Zinc left stale (R20), every gap being a difference between incremental and clean builds (E-42). Revisit when a measured module's edit cycle approaches the budget; a prototype would keep the previous run's model next to the archive, re-extract the recompiled classes, their subclasses and the array element types they name, fall back to a full run whenever the dependency classpath or the selection changed or a TASTy file is unreadable, and be accepted only if 14.3 still gives incremental equal to clean. |
| Multi-module projects | Each module generates for its own types. Manifests tell downstream generators what already exists (9.1, 9.2); until phase 3 generated `$$Reflection` classes on the dependency classpath did. A three-level build passes seven checks on the JVM, and an annotation change two modules up reaches the leaf after an incremental build **[V]** (E-42). The registry merges modules at run time (9.6). A change to an annotated ancestor in an upstream module is visible after an incremental build, for described ancestors and for copied annotations **[V]** (E-31). |
| Dependency JARs | Built with the plugin: they carry classes, service entry and manifest. Built without: adopt on request (9.1, built **[V]**, E-42), skeletons of their classes automatically in the using module's type document, for base classes of described classes since phase 4 and for every signature type with `--signature-skeletons`, default on from 6a-T (6.5; E-51). Library descriptors of their classes after 1.0, as an opt-in (7.4). |
| Generated source organisation | `src_managed/reflect/<package path>/<top-level class>$$Reflection.scala`, one file per top-level class, matching TASTy granularity, plus one module file. Never edited, never checked in. |
| Deterministic output | Sorted iteration everywhere (classes by `SymbolId`, members in declaration order); no timestamps and no absolute paths; `\n` and UTF-8 on every operating system. Regeneration after `clean` was byte-identical on Windows, class files included **[V]** (E-21). The golden test passes on Linux and Windows in CI, so the generated sources and decoded models of the fixture and of `synth/edge` are byte-identical on both **[V]** (E-32); golden files are checked out with LF everywhere (`.gitattributes`), because Git for Windows' default `core.autocrlf=true` otherwise breaks the byte comparison (E-24). Since phase 3 two runs of the generator and regeneration after `clean` are byte-identical with the manifests included **[V]** (E-42), and the CI job `determinism` compares the SHA-256 digests of every generated source, resource and second-pass class file of the modules built in `checks` between Linux and Windows, class files reported but not required to match: in its first run it found the generated sources and resources identical and listed 16 second-pass class files that differ, not investigated (14.2, E-43). |
| Duplicate type definitions | 9.6. |
| Registry initialisation | Lazy, on first use, through `ServiceLoader`, with ABI check. No user code. |
| Binary compatibility | Three contracts (5.4). Published JARs carry the ABI version; a runtime supports a documented range. |
| Compiler version compatibility | The generator is compiled once against Scala 3.9 LTS and runs on the inspector and compiler of the project's Scala version. It uses only `scala.quoted` and `scala.tasty.inspector`. Generated source uses only language features that are stable in 3.9. Verified for 3.10.1 with the spike's generator **[V]** (E-20), and with the real generator **[V]** (E-37): the build reads the Scala version from `SCALA_EE_SCALA_VERSION` (default 3.9.0) and puts the matching TASTy Inspector on the generator's class path; with 3.10.1 the generator writes golden files byte-identical to those of 3.9.0, and every static check passes on the JVM and in a native image. It took one fix in generated code, the bound on `update` ranges of 10.7, and 3.10 reports a new warning, E235, about catching `Throwable` in the generator's error isolation, which is deliberate (R4). Not run with 3.10.1: the incremental scenarios, the ABI run, the 10,000-class module, the corpus run and the realistic module. CI runs the static checks with 3.10.1 on Linux in the job `scala-next` (14.2), green in its first run (E-38). One generator, on the JVM, serves every platform: run over the Scala.js and Scala Native compilations of `ap0/domain`, it wrote ABI 2's golden files exactly **[V]** (E-26). |
| Build reproducibility | The generator version is pinned by the plugin version, inputs are fully declared, outputs are deterministic. This also makes the task safe for sbt 2's remote cache. |

### 12.4 IDEs and other build tools

* User code never references generated code, so editors show no errors regardless of whether generation has run.
* Running applications and tests must go through sbt (sbt shell or BSP), so that generation runs. IDE-native builders skip sbt tasks **[A]**; this is documented as a limitation. IntelliJ IDEA imports the root build through BSP. sbt's BSP server, started from `.bsp/sbt.json` as an IDE starts it, lists no build target for `Reflect`, `ReflectTest`, `ReflectTool` or `ReflectLink`, lists the generated sources and resources in no target's sources or resources, so that an IDE indexes no generated code, and its `buildTarget/compile` runs the generator and the second pass **[V]** (E-42). That IntelliJ IDEA and Metals present the build this way and build through BSP rather than their own builder is not tested **[A]** A-11.
* The generator has a command line: `--classes`, `--classpath`, `--sources-out`, `--resources-out`, `--module-id`, `--diagnostics`, and since ABI 2 `--report` (10.9), `--chunk-size`, `--dispatch-range` and `--load-range` (10.7); since phase 3 `--archive` (12.1), `--module-list` (9.3), `--scope` and `--adopt` (9.1), and `--own-unreadable` (12.3); since phase 5 `--proxy-shapes` (11.4); `--platform js|native`, which since the generated proxies changes no generated code and only lets the Scala.js core report R112 for `@static` fields (13.7; E-48, E-50); since phase 4 `--signature-skeletons false|true` (6.5, Q-7). `--native-image-dir` of phase 5 is removed (E-50, milestone 4). **[D]** `--signature-skeletons` defaults to `true` (decision P1 of 2026-12-03, Q-7; built in 6a-T); today's default is still `false` **[V]** (E-51). It exits with 0 or 1 and prints a summary line and one diagnostic per line. An in-process entry point returns the same report without ending the JVM **[V]** (E-21, E-24). Integrations for Mill, Maven, Gradle or scala-cli are thin wrappers and are not part of 1.0. **[D]** Neither is sbt 1: the command line is the integration point for other build tools, sbt 1 included, and a thin sbt 1 plugin comes only on demand (decision on Q-3). The plugin uses sbt 2's action cache throughout and is Scala 3 source, so sbt 1 would need a second plugin source tree of about 500 lines of Scala 2.12 with its own tests, and every later change to the wiring made twice **[A]** (E-42).

### 12.5 Diagnostics

Every diagnostic has a stable code, a severity, a source position (available from TASTy **[V]**, E-5), a message and a hint. They are reported through the build tool's logger in compiler style and collected by `reflectionReport`. Categories: unsupported type form, signature outside the renderable subset, annotation argument not evaluable, proxy not possible, registry conflict. `@unreflected` and the exclude globs are the escape hatches when a class must be left out.

A diagnostic is one line: `severity code path:line:column: message`, with the path as recorded in TASTy. The codes AP0 introduced are the start of the scheme (E-21):

| Code | Severity | Meaning |
|---|---|---|
| R101 | warning; info for inline methods | Constructor or method not invocable, with the reason |
| R102 | warning; error for annotation classes marked `@reflect` | Annotation argument outside the supported subset (8.6), or an occurrence whose constructor the generated call would not select (8.2); no typed instance |
| R103 | info | Java annotation skipped (ADR-022) |
| R104 | info | Class not described, with the reason |
| R105 | warning | Property described as read-only because its setter cannot be rendered |
| R108 | warning | Private accessor unusable: a polymorphic given (`derives` on a generic class), an accessor for another type argument, or a second accessor; the class's private members stay undescribed (10.6) |
| R109 | warning | Defaults not fillable: a default getter that is not public or has an unexpected signature, a default that depends on a by-name parameter, or a member flattened from an ancestor without descriptor; the executable stays invocable with every argument given |
| R110 | warning | Case-class property not updatable: its type is outside the renderable subset |
| R111 | error for a TASTy file of the module's own class directory, which fails the generator task after it has described the rest (decision on Q-17); warning for adopted and library classes | Class not readable: extraction failed or its TASTy cannot be traversed; the class is left out and the rest of the module is described (R4) |
| R112 | warning; info for a `@static` field on Scala.js | Property described but not readable: its class has a higher-kinded type parameter, or its type is a context function type, or, on Scala.js, it is a `@static` field (13.7; decision P1 of the Scala.js core); `get` raises `NotInvocableException` |
| R113 | warning | Class not described: its class literal cannot be written (a higher-kinded type parameter whose bound refers to the class's type parameters) |
| R114 | info | Experimental class not described; experimental members are described and not invocable (R101) or not readable (R112) |
| R115 | error | Annotation class marked `@reflect` that does not extend `StaticAnnotation` or has a constructor parameter that is not a public `val` (8.2); the build fails |
| R116 | info; warning for a module with Java classes and no TASTy file | Java class or member outside what is described or rendered: an annotation interface, a field hidden by a bean property of the same name, a module without TASTy where no carrier is available (7.4, 9.1) |
| R120 | warning; error with `reflectionStrict` | Annotations copied from an ancestor without descriptor differ from the ancestor on this classpath: the hash in the upstream manifest is not the ancestor's (8.7, R23) |
| R121 | warning | Build manifest unreadable; its classes count as undescribed (9.1) |
| R122 | info | Classes left out by the selection of 9.1 |
| R123 | info | Class not adopted: a manifest lists it, so its own module describes it (9.6) |
| R130 | warning; info when every route of the class's requests to `@proxied` says `optional = true` | A class requests a proxy and gets none: no proxyable trait or Java interface, no S5 and no S4; names the class, the requesting annotation, the traits without descriptor and both class-form reasons (11.5) |
| R131 | warning | A trait that requests a shape, or a trait of a requesting class, is not proxyable; the reason of 11.4, for a `val` with the hint to declare it as `def` (D3) |
| R132 | warning | The traits of one shape declare members that no generated class can implement together (11.4); until ABI 4: one key with return types the JDK refuses together |
| R133 | warning | A requesting annotation on a method that no trait of the class's shape declares and no class proxy overrides: not intercepted (11.5) |
| R134 | — | Retired with ABI 4: a generated override rethrows checked exceptions unchanged. Was: an implementing method declares with `@throws` a checked exception its trait method lacks; through a JDK proxy it arrived as `UndeclaredThrowableException` (R16). Defined in the code, not reported (E-50) |
| R135 | warning | An entry of `reflectionProxyShapes` names nothing on the class path; the run continues (11.4) |
| R136 | warning | A member's annotation requests the shape of its result type (`@proxiedResult`), and the type has no proxyable trait: not a class or trait type, a type parameter or abstract type, a class without proxyable trait, or a trait that is not proxyable (11.4) |
| R137 | warning | A parameter's annotation requests the shape of its type (`@proxiedParameter`), and the type has no proxyable trait, for the same reasons (11.4) |
| R138 | info | A requesting class without a trait shape gets no delegating class proxy (S5): it cannot be extended, its construction is not proven inert, or a member a caller can reach cannot be delegated; names the statements or members (11.4) |
| R139 | info | A requesting class without a trait shape gets no intercepted subclass (S4): it is abstract, cannot be extended, or has no public primary constructor (11.4) |

R106 and R107 were the dynamic backend's diagnostics (`docs/ap0r/prototype.md`); they were removed with it and are not reused (E-31). R109 to R114 came with phase 1's completion (E-34); the corpus run of E-34 lists how often each occurs in three large libraries. R115 and R116 came with phase 2 (E-40), R120 to R123 with phase 3 (E-42), R130 to R135 with phase 5 and R136 and R137 with its follow-up, each raised by its negative check (E-45); R138 and R139 with the generated proxies, which also changed R130, R131, R132 and R133 and retired R134, its code not reused (E-50). **[D]** R138 and R139 are reported only for a class without a trait shape; a class with one records the reasons in its index entry all the same (decision (1a) of 2026-12-03).

---

## 13. Native Image and platform compatibility

### 13.1 Rules for runtime and generated code

1. No forbidden API (ADR-007).
2. No `lazy val`, and no alias `given` without parameters, which compiles to a lazy val **[V]** (E-19). Scala 3.8 and later implement lazy vals with `VarHandle` (E-11), while the Scala runtime still ships `Unsafe`-based support for older bytecode (E-7). The framework stays independent of both by using JVM class initialisation and explicit atomics. The lazy given that `derives PrivateAccess` puts into the author's companion is compiler output in user code, which ADR-027 accepts; the macro's own expansion follows these rules **[V]** (E-31).
3. No array creation through a run-time `ClassTag` for application types: that path ends in `java.lang.reflect.Array.newInstance`. Generated code uses typed array literals and `new Array[T](n)`. `Array[Any](…)` passes a `ClassTag` as well; generated code uses `new Array[Any](n)` (E-22).
4. No resources at run time. The module index is embedded in classes.
5. No class loading by name.
6. Registry initialisation never touches application singletons or creates instances of application classes; `ObjectDescriptor.instance` and typed annotation instances are created on demand.
7. Proxies are instances of generated classes, created only through the switches of the module's `Proxies` (11.3); no `java.lang.reflect` (E-50). Until ABI 4 they were created through generated `Proxy.newProxyInstance` call sites with constant class arrays, which the scan checked, and `InvocationHandler.invokeDefault` was not used, because it fails in a native image under every registration tried (E-22, E-45).
8. Generated code contains no `invokedynamic`. That rules out lambdas and also string concatenation and interpolation, which Scala 3.9 compiles to `invokedynamic`; by-name arguments go through `ByNameCall` (10.3). The bytecode scan enforces a count of zero **[V]** (E-21). Framework code in `scala-ee-reflection-api` and `scala-ee-reflection-runtime` may use lambdas and string concatenation **[D]**.
9. Generated code never returns or passes a generated or application class where another class type is expected without casting it through `AnyRef` first: to check the assignment, the HotSpot verifier loads both classes when it verifies the method. The module loader did exactly that and loaded every metadata class at registry assembly until its cases were cast **[V]** (E-24, 9.3).
10. Generated code does not rely on a `ClassCastException` or any other run-time check of the JVM: on Scala.js in production casts are not checked, so the runtime's validation must be complete before the dispatcher runs (10.3, 13.7).

### 13.2 What the image build needs

Only the classpath. No hand-written metadata, no agent run, no user configuration.

* **`ServiceLoader`** providers are picked up by the image builder without metadata, also under `--exact-reachability-metadata`: verified for generated Scala modules and for the runtime's own provider **[V]** (E-19, E-21).
* **Anchor provider.** The image builder registers a `META-INF/services` file only if it names a provider, and under exact reachability metadata `ServiceLoader` fails for a service without any registered file, where the JVM returns an empty result. `scala-ee-reflection-runtime` therefore names a placeholder provider in its own service file for `MetadataModule`; the registry skips it by type without instantiating it. A program with the runtime and no module then starts with an empty registry on both platforms **[V]** (E-21).
* **Proxies** need no registration since ABI 4: they are ordinary classes of the module, created by `new` in the generated switches, and a native image built with `--exact-reachability-metadata` and no metadata at all runs the phase-5 suite with the JVM's lines **[V]** (E-50). Multi-module programs need no step of their own.
* **Until ABI 4 (historical).** JDK proxy shapes were registered twice, by mechanisms that each worked on their own, also in the generated switch form with 100 shapes **[V]** (E-18, E-22, E-45): the generated call sites passed constant interface arrays, which the image builder recognised without metadata, and the generator wrote every shape to `META-INF/native-image/<organization>/<module>/reachability-metadata.json` as `{"reflection": [{"type": {"proxy": ["a.B", "c.D"]}}]}`; a registration covered one ordered interface list, which the canonical order of 11.4 matched. Phase 5 showed each alone in a native image (image A without JSON, image B without visible call sites, image C with neither, which failed as intended). An unregistered JDK shape failed with `MissingReflectionRegistrationError` (E-18).
* **Unregistered shapes** are reported by the runtime before any generated code runs, as `UnregisteredProxyShapeException`, identically on every platform (11.4).
* **Cost** of proxies: 11.8. Cost of metadata: 14.4.
* **Unexplained so far:** Native Image reports "Binary includes Java deserialization" for images whose framework code does no serialization, and two build warnings that its output does not show. Both are to be identified in 6b (E-19, 18).

### 13.3 Build options used in tests and CI

* `--exact-reachability-metadata`: a missing registration throws `MissingReflectionRegistrationError` instead of failing silently. The documentation announces this mode as the future default (E-13).
* `-H:+ReportExceptionStackTraces` for diagnosable build failures.
* `--no-fallback` is not used: it is deprecated and without effect in GraalVM 25.3 (E-15).

### 13.4 Build-time initialisation [E]

The registry and all descriptors could be initialised while the image is built and stored in the image heap, which would remove registry start-up cost entirely. GraalVM's rule that no instance of a run-time-initialised class may be in the image heap (E-13) is compatible with rule 6 above. To be tried in 6b with `--initialize-at-build-time` limited to the framework and generated classes (CDI's RR-14; 18).

### 13.5 Proving "no reflection, no scanning"

| Check | Method |
|---|---|
| Static | A fitness test scans the bytecode of `scala-ee-reflection-api`, `scala-ee-reflection-runtime` and the generated classes of all fixtures for references to forbidden APIs, reports the number of `java.lang.reflect` references outside compile-time-only code, which must be 0 since ABI 4 (ADR-007, E-50), and checks that generated classes contain no `invokedynamic` **[V]** (E-21, E-22, E-50). Until ABI 4 it allowed the proxy-boundary APIs in the runtime's proxy package and the generated `Proxies` classes and checked that every `Proxy.newProxyInstance` call received an array literal of class constants (E-45); both allowances and that check are removed. The anonymous classes that the `PrivateAccess` macro expands are scanned as generated code; the author's companion, with the lazy given of `derives`, is user code and not scanned **[V]** (E-31). `java.util.ServiceLoader` occurs only in the internal `Discovery` **[V]** (E-29). |
| Native | The conformance suite is built with exact reachability metadata and without any hand-written metadata file, then executed. Any reflective access would throw **[V]** (E-21, E-22). |
| JVM | The conformance suite runs under `native-image-agent` with a caller filter that keeps only accesses made from `com.anjunar.scalaee.reflection.**` and from the application's packages; without the filter the agent also records the Scala standard library's own lazy-val lookups. The recorded metadata may contain only the `ServiceLoader` resources of the framework's provider types, three since phase 5 with `ProxyModule`, and the registered proxy shapes, which is what AP0, AP0-P and phase 5 observed **[V]** (E-19, E-22, E-45: three resource globs, eight shapes, no reflective method access). |
| No scanning | The static check also forbids class-path, JAR and file-system APIs in the runtime. The runtime performs no I/O at all. |

### 13.6 Strategic note

In September 2025 Oracle announced that GraalVM leaves the Java release train, that Native Image is no longer offered as part of the Java SE product line, and that start-up and footprint goals for Java are pursued in OpenJDK's Project Leyden (E-16; from a summary of Oracle's post, not read in full). GraalVM itself continues: the 25.x line receives monthly releases with Native Image changes (E-13), and other distributions of Native Image exist.

Consequence for this project: Native Image remains a first-class, continuously tested target. The architecture does not depend on it. A closed world without reflection and without run-time class generation is also the best case for HotSpot with an ahead-of-time cache (JEP 483, extended by JEP 514 and JEP 515 in JDK 25). The benchmark suite therefore reports three configurations: JVM, JVM with AOT cache, native image.

### 13.7 Scala.js and Scala Native

**[D]** Scala.js is supported for the core before 1.0: the registry, descriptors, members, annotations, the plugin for Scala.js projects and the module list (9.3), and **[D]** the generated proxies of section 11 (decision (5) of 2026-12-03 on E-50's closing summary): they run there from the same generated sources, and the phase-5 suite runs in `jsConformance` (E-50). Scala Native artifacts are published and linked in CI, without a support promise before 1.0 (N6; decided by the owner on 2026-12-03, Q-P11 of the Scala EE Property Framework); the generated proxies run there too, and `phase5Platforms` runs the phase-5 suite natively **[V]** (E-50). Until then both were goals after 1.0, which the design was not to preclude (decided 2026-12-01). The work package "Scala.js core" (18) did it before phase 4 (E-48). Revision 10 still said that proxies stay JVM-only until the generated proxies report; they have (E-50).

**State of the Scala.js core [V]** (E-48, `docs/platforms/scalajs-core.md`):

* **Artifacts.** `scala-ee-reflection-api_sjs1_3` and `scala-ee-reflection-runtime_sjs1_3`, and `scala-ee-reflection-api_native0.5_3` and `scala-ee-reflection-runtime_native0.5_3`, are published with the JVM rows from the `projectMatrix` builds.
* **The plugin on a Scala.js project:** one `addSbtPlugin` line next to `sbt-scalajs` and `enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)`; the generator runs on the JVM whatever the project's platform (12.3), the plugin compiles the metadata to Scala.js IR and generates the module list (9.3). The external sample `samples/hello-js` and the scripted test `reflection/scalajs`, two modules and a program, cover it with `fastLinkJS`, `fullLinkJS` and `run` on Node.js. **[D]** On Scala.js and Scala Native the plugin adds the runtime as a compile-scope dependency, because the linkers read `Compile / fullClasspath`, which holds no `Runtime` dependency; on the JVM it stays in `Runtime` (decision P3 of the Scala.js core). Before, a Scala.js program linked without the runtime and failed on Node.js.
* **Conformance on Node.js.** `ap0JsCore/jsConformance` runs seven suites (AP0, annotations, phase 1, phase 2, private access, the synthetic module, property-shaped members) on the JVM and, linked with `fastLinkJS` and with `fullLinkJS`, on Node.js, with a registry dump on each, and compares the lines: identical but for pinned lines, `fastLinkJS` and `fullLinkJS` byte-identical; every registry dump identical after leaving out `p1.Counters` and the JVM's Java-only module. Not run on Scala.js: phase 2's Java checks, which print `[SKIP]` lines with the reason (decision P6), because Scala.js compiles no Java sources (7.4); the concurrency checks (single-threaded); the allocation test (no `ThreadMXBean`); timings; the proxy checks until the generated proxies, which added the phase-5 suite as an eighth suite (19 checks pass, check 12 skipped, three pinned differences; E-50) and phase 4 its suite (60 lines and a dump of 858, E-51); the native-image checks, the agent trace and the forbidden-API scan, which covers the shared sources already. A failing check main throws after its summary instead of calling `System.exit`, which Scala.js does not link.
* **Property-shaped members.** `val name: Property[String]` and its variants, a container class of the application's own: declared type, type argument, readability, writability, annotation sites, a type parameter as the argument, the container class itself; identical on the JVM and Node.js.
* **Scala Native.** Linked and run by the link check, unchanged (E-42, E-45); since the generated proxies `phase5Platforms` runs the phase-5 suite there (19 pass, check 12 skipped; E-50). No other check suite runs there, and no sample or scripted test exercises the plugin there **[A]** that it works; both are 6a-X (18).

**What runs [V]** (E-26). With Scala.js 1.23.0 and Scala Native 0.5.13, ABI 2's generated metadata compiles and links unchanged, for the AP0 fixture and for the synthetic module of 1,112 classes. The AP0 conformance main passes 10 of 10 on Node.js, after `fastLinkJS` and after `fullLinkJS`, and as a Scala Native executable. The registry dumps equal the JVM's except one constant type on Scala.js, which the kind of `Type.Constant` now addresses (6.3), and the class names of arrays on Scala Native. One generator, on the JVM, serves every platform (12.3). The spike ran the generated form of ABI 2 before dispatch on `AnyRef`; the current form is linked and run for the AP0 domain fixture by the link check of phase 3 (below, E-42); the generator's private-access delegation has not been linked for these platforms (E-29, E-31), while the spike's own accessor ran on both (E-30). Toolchain: Scala.js 1.22.0 or later and Scala Native 0.5.12 or later for Scala 3.9.0, both with plugins for sbt 2; Scala Native needs LLVM, 16 or later recommended.

**What the design does about them:**

| Change (E-26) | State |
|---|---|
| Discovery behind one internal seam per platform; a generated `spi.ModuleList` per linked program (9.3) | Seam and `ModuleList` in the SPI **[V]** on the JVM (E-29); the Scala.js and Scala Native variants of `Discovery` in the api, and the list generated for linked programs, both linked and run by the link check **[V]** (E-42) |
| Proxy creation call sites out of `MetadataModule`, into a JVM-only SPI class (10.1) | Done in phase 5 (E-45); superseded by the generated proxies: `spi.ProxyModule` is shared SPI on every platform, returned by `MetadataModule.proxies`, and nothing in the SPI names `java.lang.reflect` **[V]** (E-29, E-50) |
| `Type.Constant` with a kind (6.3) | Done on the JVM **[V]** (E-29) and on Scala.js, every kind told apart on Node.js with `fastLinkJS` and `fullLinkJS` **[V]** (E-48; former A-20); `Type.toString` writes a constant by its kind as well (6.3; decision P7 of the Scala.js core) |
| Dispatch on `AnyRef` without bridges (10.1) | Done **[V]** (E-29) |
| The platform semantics below written down | This section |

**Guard.** A compile-only check cannot find JVM-only APIs in the shared code, because Scala.js and Scala Native compile against the JDK's classes and report a missing API only when they link a program that reaches it. What guards is linking a program that reaches the whole API on each platform (`fastLinkJS`, `nativeLink`) **[V]** (E-26, E-29). **[D]** It is built with phase 3's plugin extraction, which rewrites the same project references (decision on Q-29): `scala-ee-reflection-api` and `scala-ee-reflection-runtime` as a `projectMatrix` for the JVM, Scala.js and Scala Native, one program linked per platform, one Linux CI job. **Built [V]** (E-42): `api`, `runtime` and `ap0/registry-dump` are `projectMatrix` builds, the JVM rows keeping their project ids. `linkCheck` links `ap0LinkCheck`, a library row with the AP0 domain fixture and a program row, both with the plugin, with `fastLinkJS` and `nativeLink`, runs it on the JVM, Node.js and natively and compares the lines: 164 lines, identical on all three, Scala Native after replacing the one array class name the registry dump prints. The plugin's pass compiled the generated metadata to Scala.js and Scala Native IR, and the program's module list named both modules from their manifests. The CI job is `link-check` on Linux (14.2). The private-access delegation of ADR-027 and the phase-1 fixture are linked with `fastLinkJS` and `fullLinkJS` and run on Node.js by `jsConformance` since the Scala.js core, but for `p1.Counters` (below) **[V]** (E-48); on Scala Native they are still not linked. Once `nativeLink` failed with "Boxed Exception" right after a `reload` and passed on the next call; not understood. Since phase 5 the program also has a proxied trait and prints the shapes, `proxyShape`, `proxyability` and `isProxy`: 249 lines, identical on the JVM, Node.js and natively **[V]** (E-45, E-50). In phase 5 creating a proxy failed on both platforms with `UnsupportedOperationException`, and the check required that no JAR linked for them contained a `Proxies` class. Since the generated proxies the `Proxies` classes are ordinary classes on every platform, and the check requires instead that no JDK proxy reference and no native-image metadata is present, and lists the proxy classes it finds **[V]** (E-50, milestone 2). The link check did not see that `TrieMap`, then the attributes map of `InvocationContext`, does not link on Scala.js, because its program sets no attribute; the phase-5 suite on Node.js found it (11.6).

**Platform semantics that cannot be made identical [V]** (E-26, E-29):

| Area | Scala.js | Scala Native | Rule |
|---|---|---|---|
| Discovery | No `ServiceLoader` | Link-time `ServiceLoader`: one service file per service for the whole class path, only providers listed in the build configuration | Generated module list (9.3) |
| Numeric arguments | An `Int` parameter accepts `3.0` and `3.toByte`: one JavaScript number, and `Integer.isInstance(3.0)` is true | As the JVM | "No numeric widening" (10.3) holds on Scala.js for `Long` and `Char` only; conformance checks do not test it there |
| Class names in messages | A number's class is the smallest box that holds it (`1` is a `java.lang.Byte`); `()` is a `java.lang.Void` | As the JVM; JDK exception messages are shorter | Messages that name the class of a number are platform-dependent; conformance lines that print them are pinned per platform (14.1) |
| Number formatting | `1`, `1e+21`, `0.10000000149011612` for `0.1f` | As the JVM | The text of a constant type comes from its kind (6.3); other digits of `Float` and `Double` texts are platform-dependent |
| Casts in generated code | `fastLinkJS`: `UndefinedBehaviorError`; `fullLinkJS`: not checked, nor array indexes and `null` dereferences | Checked | Rule 10 of 13.1: the runtime's validation is the only check |
| Array parameters | As the JVM | Every reference array has the class `ObjectArray` (`Array[Int]` is `IntArray`): the element type is not checked, and array class names differ | The element type of an array parameter is as unchecked as a type argument (10.3); array class names are not compared across platforms |
| Encoded text | One byte per character in the JavaScript output | String literals are UTF-16: two bytes per character | Size budgets per platform |
| Threads | Single-threaded | Multithreading not tested (A-23) | 9.7 |
| Proxies | Generated proxies, as on the JVM; no thread for `proceed` | Generated proxies, as on the JVM | One mechanism (11.1); a Java interface in a shape is JVM and native image only, because neither platform compiles Java sources **[V]** (E-50) |
| `@static` fields | A read or write from outside the class crashes Scala 3's Scala.js back end (`AssertionError: Trying to access the this of another class`, with Scala 3.9.0 and 3.10.1), and `fullLinkJS`'s IR checker refuses the class ("cannot have a class initializer") | Not tested | **[D]** Described and not readable on Scala.js, with the reason and R112 as an info (decision P1 of the Scala.js core); the JVM and Scala Native metadata unchanged. The compiler defect is to be reported upstream by the owner, with the reproduction of E-48 (decision P5) **[V]** (E-48) |

**Size** per described class at 1,112 classes, growth with metadata (E-26): 4.6 KB with `fullLinkJS` (0.25 KB gzip), 2.4 KB with the Closure Compiler; 5.3 KB with Scala Native `release-fast`, of which 2.0 KB is the UTF-16 text; 11.7 KB in a native image (14.4). Registry bootstrap of the synthetic module with Scala Native `release-fast`: 1.2 to 1.3 ms. With ABI 3 and every phase since, the growth per described class with `fullLinkJS` is 4,507 bytes raw, 237 with gzip and 113 with brotli, of which 3,290 bytes raw are metadata and 1,217 application code made reachable, 2 % below the spike; the fixed part of a program grew by 454 KB, partly the registry dump's entry point that every measured program has, partly the runtime of phases 1 to 5, the split not measured **[V]** for the figures, **[A]** for the split (E-48). **[D]** There is no size budget for Scala.js; `jsSize` reports the figures in CI without a gate (decision P4 of the Scala.js core).

Private access through `derives PrivateAccess` works on both platforms without reflection (E-30). Open beyond 1.0: Scala Native under threads, the platform-specific members of described classes (`js.Any`, `@JSExport`, Scala Native pointers), Scala.js's WebAssembly back end, and a `Unit` argument on Scala.js. Open for Scala Native before any support promise: a sample and a scripted test of the plugin, the check suites (6a-X), `@static`, `TrieMap` (not tried, E-50). Open for Scala.js: the core with Scala Next (6a-X); `js.Object` subclasses as proxied traits (11.10). Not measured: the registry bootstrap on Node.js; not compared across operating systems: the generated Scala.js metadata (E-48).

---

## 14. Testing and benchmarking strategy

### 14.1 Layers

| Layer | Content | Tooling | Target |
|---|---|---|---|
| L1 Generator tests | Fixture sources → decoded specification (golden files) → generated source (golden files). Generated code for an edge-case corpus is compiled and scanned as well: two generator defects in AP0 showed only there (E-21). Codec tests: the round trip of a model that uses every record, every case of `Type` and `AnnotationValue` and every escape; every truncation and every single changed character of a text, lost, duplicated and reordered chunks and misplaced extension records fail with their message (E-24, E-31). The phase-1 fixture (`ap0/phase1`, oracle `ap0/phase1-metadata`) covers every category of 7.4 and the phase-1 rows of 6.10, with 46 checks whose lines are identical on the JVM and in a native image (E-34), 51 since phase 1b (E-37); its `@static` class `p1.Counters` is in `Statics.scala`, which the Scala.js fixture leaves out (13.7, E-48). The phase-2 fixtures (`ap0/phase2`: annotations, a library, Java classes, a negative fixture) have their own golden test, forbidden-API scan and `@reflect` negative check, and 25 checks (24 before the fix of section 17 of the report), in a separate block at the end of the build (E-40); **[D]** they join the root's lists (decision on P7 of phase 2): since phase 3 they are in `ap0GoldenTest`, `ap0GoldenUpdate` and `forbiddenApiCheck`, and the negative check stays a task of its own (E-42). Since phase 3 the generator's build pieces (archive, manifest, module list, scope) have unit tests (E-42). | MUnit | JVM |
| L2 Conformance suite | An executable program with assertions over fixture modules; a registry dump through the public API only (every descriptor field, every query, a probe per executable member), compared between JVM and native image and against earlier dumps as an equivalence oracle (E-24) | Plain `main` with a minimal harness | JVM and native image, same classes |
| L3 Build tests | Incremental edits, multi-module builds, adoption, clean-versus-incremental equivalence, determinism | sbt scripted tests with a private, empty action cache: ten scripted tests of the plugin: eight since phase 3 (`basic`, `cache`, `annotation-hash`, `export-jars-false`, `publish`, `scope-annotated`, `adopt`, `three-levels`), `stale-tasty` since its follow-up and `reflection/scalajs` since the Scala.js core (E-42, E-48); the sample builds `samples/hello` and `samples/hello-js` and the scenario scripts of 14.3 (E-42) | JVM |
| L4 Negative tests | Unsupported constructs produce the expected diagnostics; illegal run-time use produces the expected exceptions | L1 and L2 | both |
| L5 Concurrency | Concurrent first access to registry and descriptors: 32 threads at a barrier (9.7) | L2 | both |
| L6 Fitness | Forbidden-API scan, no-metadata native build, agent trace, byte-identical regeneration, error isolation, the allocation test of the descriptor layer (14.4), the ABI compatibility run, the corpus run over large libraries (E-34) | custom | both |
| L7 Benchmarks | Section 14.4 | JMH, scripts | both |

The conformance suite deliberately uses no test framework. Test frameworks discover and instantiate suites reflectively; inside a native image that would require reflection metadata and would undermine the proof of 13.5. Each check prints a result line and the process exit code reports failure. Result lines avoid number formatting and the class names of boxed numbers or arrays, which differ between platforms (13.7). Seven lines differ between the platforms and are pinned per platform in `project/JsCore.scala`: phase-1 checks 16, 20 and 44 and three lines of the private-access checks, which print class names of numbers or number formatting, and phase-1 check 47, which reports the `@static` field (13.7); each pin names the line's prefix and the substitution that turns the JVM's line into Node.js's, and a pin that does not occur fails the run (decision P2 of the Scala.js core; E-48). On Scala.js a check that cannot run there prints `[SKIP]` with the reason, counted in the summary (decision P6). Tests make no reflective lookup with constant arguments: the image builder folds such lookups and registers them by itself, so a native test could pass that the metadata alone would fail **[V]** (E-25).

**Rule:** a run-time feature counts as supported only when its conformance tests pass on the JVM and in a native image in CI.

### 14.2 Test matrix

| Feature (brief, section 13) | L1 | L2 JVM | L2 native | L2 Scala.js | L3 |
|---|---|---|---|---|---|
| Scala classes | x | x | x | x | |
| Java classes | x | x | x | | |
| Generic inheritance | x | x | x | x | |
| Nested generic types | x | x | x | x | |
| Annotation values and defaults | x | x | x | x | |
| Overloaded methods | x | x | x | x | |
| Constructor invocation | x | x | x | x | |
| Property access | x | x | x | x | |
| Immutable objects (copy-based update) | x | x | x | x | |
| Mutable objects | x | x | x | x | |
| Generated proxies: trait and class forms, contextual targets, interceptors, target-less (JDK proxies until ABI 4, historical) | x | x | x | x | |
| Type system: `TypeToken`, conformance against the compiler, `unify`, type document (phase 4) | x | x | x | x | |
| Multi-module discovery | | x | x | x | x |
| Incremental compilation | | | | | x |
| Concurrent registry access | | x | x | | |

CI axes: operating system (Linux, Windows), Scala (3.9 LTS, current Next), target (JVM, native on the GraalVM LTS line, native on the newest innovation release, Scala.js on Node.js since the Scala.js core, Scala Native linked only).

**State of CI.** `.github/workflows/ci.yml` on `master`, with GraalVM for JDK 25 and sbt 2.1.2, has eight jobs (E-34, second round; E-37; E-40; E-42; E-45; E-48):

* `checks`, on `ubuntu-latest` and `windows-latest`, 130 minutes: compile and unit tests, golden test, the class with 1,000 members, forbidden-API scans, agent trace, conformance on the JVM and in a native image with the lines compared, registry dumps, calls over every member of the synthetic module, the no-module check, the extension corpus with private access, effective annotations with their cross-module scenarios, the private-access scenarios with stale pairs, and the phase-1 steps: the phase-1 checks, concurrent first access, the allocation test (the CI gate of Q-14), error isolation; since phase 1b the phase-1 checks include checks 47 to 51 and the unit tests the codec suite of the new records; since phase 2 two steps for the phase-2 fixtures: their golden test, forbidden-API scan and the `@reflect` negative check, and the annotation and Java checks with their registry dump, on the JVM and in a native image; since phase 3 the phase-2 golden test and scan are part of the root's, the phase-2 step runs the negative check and a Java-only module, and two steps are new: the no-module lookup that names the plugin, on the JVM and in a native image, and the digests of every generated file for `determinism`; since phase 5 two steps more: the proxy diagnostics with the key tables against `Class.getMethods()`, and the proxy conformance on the JVM and in native images (call sites only, JSON only, negative control) with the agent trace. The generated proxies changed both on `master` since `0d22ece`: the first compiles the negative module's generated proxy classes as well, the second runs the conformance in a native image without any reachability metadata (E-50). Phase 4 added a step, the phase-4 checks on the JVM and in a native image (`phase4Native`, E-51).
* `scenarios`, on `ubuntu-latest` and `windows-latest`: the incremental scenarios of 14.3 and the ABI compatibility run, beside the checks job instead of lengthening it. Since the generated proxies the ABI run also builds against `607d1e6`, the last ABI 3 commit, which and the ABI 4 build reject each other (D5; step limit 55 minutes, job 135; E-50).
* `size-and-corpus`, on `ubuntu-latest`: the 10,000-class module, the corpus run, and the realistic module's class sizes and registry dump, JVM against native image; no native size budget runs in CI.
* `scala-next`, on `ubuntu-latest`, with Scala 3.10.1: the static checks of `checks`, from compile and unit tests to the phase-1 checks, concurrency, allocation and error isolation, on the JVM and in a native image, with the golden test against the 3.9.0 oracles; since phase 2 also the phase-2 checks and golden test, since phase 5 the same five proxy tasks, since the generated proxies with the negative module's generated classes compiled. Phase 4 added nothing to this job: its static set ran with 3.10.1 locally only (E-51). The incremental scenarios and the ABI run stay on 3.9.0, and the Next axis runs on Linux only (E-37, E-40).
* `plugin`, on `ubuntu-latest` and `windows-latest` (since phase 3): the scripted tests of the plugin, ten since the Scala.js core, after `publishLocal` of the plugin and the three framework artifacts, and the external sample build `samples/hello` with the published plugin.
* `link-check`, on `ubuntu-latest` (since phase 3), 60 minutes: the link check of 13.7, `fastLinkJS` and `nativeLink`, with the JVM, Node.js and native lines compared; since the generated proxies `phase5Platforms`, the phase-5 suite on Scala Native against the JVM (E-50); since phase 4 `oracleCheck`, the conformance algebra against the compiler's oracle on the JVM and on Node.js (E-51).
* `determinism`, on `ubuntu-latest` (since phase 3): compares the digests of the generated files from the Linux and Windows runs of `checks` (12.3).
* `scalajs-core`, on `ubuntu-latest` (since the Scala.js core), 75 minutes, with `-Xmx6g`: `ap0JsCore/jsConformance`, the seven suites on the JVM and on Node.js with `fastLinkJS` and `fullLinkJS` and their registry dumps, since the generated proxies with the phase-5 suite `ap0JsPhase5Checks` (E-50) and since phase 4 with the phase-4 suite (E-51); `ap0JsCore/jsSize`, the size report of 13.7 without a gate; and the external sample `samples/hello-js`. Node.js is the runner's own (E-48).

Every scenario script runs with `-Batch`, one `sbt --server -batch` process per call, and the workflow resets `JAVA_HOME` and `PATH` to GraalVM after the scala-cli setup: the fixes of pull request #1 for the two failures of E-33, green in E-35 and kept when the phase-1 branch merged `master`. The AP0 steps passed on both systems (E-32), and with pull request #1 every step of the workflow of that time (E-35). With the phase-1 steps and jobs, all five jobs passed on the merged `master` (E-36). With the steps of phase 1b (checks 47 to 51, the codec suite, the realistic module's registry dump) and the `scala-next` job, all six jobs passed on `master` at `61a608c` (E-38). The first run with the steps of phase 2, run 46933626640 on `master` at `7a682cf`, failed: `checks`, `scenarios` and `scala-next` passed on both systems, with the phase-2 steps, but in `size-and-corpus` the corpus run failed. The generator ran over all three libraries; the second pass of scala-library stopped with twelve type errors (E134) in the generated sources of `Product1`, `Product2`, `Tuple1`, `Tuple2`, `Stepper`, `Range`, `Accumulator` and `NonLocalReturnControl`, and the realistic module's step was skipped. All twelve come from `@specialized(...)` on type parameters, whose annotations phase 2 is the first to extract: `@specialized(Int, Long)` calls a secondary constructor, and the generated instance named the arguments after the primary one, matching no constructor **[V]** (E-40, section 17). Phase 2's verification had not included the corpus run. The run is not cited as evidence. The fix of section 17 of the phase-2 report (`1e49e68`, merged as `e1b6f6c`; 8.2) makes the corpus run pass locally on Windows: scala-library compiles, 719 generated sources and 0 errors, with 137 R102 instead of 125, the twelve new ones exactly the occurrences of the CI log; scala3-compiler and scalatest-core are unchanged **[V]** (E-40, section 17). With the fix, all six jobs passed on `master` at `e1b6f6c`, the corpus run, the realistic module and the phase-2 steps on both systems included, and with them the corpus criterion of phase 1 is met again (E-41, 19). The first run with the jobs and steps of phase 3, run 46961188734 on `master` at `72d36b5`, failed in one step only **[V]** (E-43): `checks`, `scenarios`, `size-and-corpus`, `scala-next`, `link-check` and `determinism` passed, and in `plugin` the eight scripted tests passed on Linux and Windows; the step of the sample build failed on both, because `scripts/verify-sample.ps1` wrote its log under the relative `-Evidence` path after changing into the sample's temporary copy, which the follow-up of phase 3 fixed by making the path absolute first (E-42, section 16). The run is cited for the jobs that passed. `determinism` found the 1,150 generated sources and 18 generated resources identical on Linux and Windows, and listed 16 second-pass class files that differ between them, generated classes of `ap0-ann-base`, `ap0-domain`, `ap0-phase1`, `ap0-phase2` and `ap0-synthetic`, which it reports without failing; not investigated, a likely cause being fixture sources checked out with CRLF on Windows, whose character offsets reach the TASTy of generated code that refers to them **[A]**. With the follow-up, run 46975607758 on `master` at `cf90778` passed all ten jobs, the sample step, the duplicate checks of 9.6 on Linux and Windows, the corpus, the link check and `determinism` included (E-44). With phase 5's steps, run 47007701403 on `master` at `f40e476` passed all ten jobs, the proxy diagnostics, the key tables, the proxy conformance in native images (call sites only, JSON only, negative control) and the agent trace on Linux and Windows and with Scala 3.10.1 included (E-46). With the follow-up of phase 5, whose phase-5 steps now hold checks 15 and 16, run 47034724566 on `master` at `90d9d9c` passed all ten jobs, the phase-5 steps on Linux and Windows and with Scala 3.10.1 included (E-47). With the job `scalajs-core`, run 47065376038 on `master` at `04d60c4` passed all eleven jobs; `scalajs-core` ran the conformance on Node.js, the size report and the sample `samples/hello-js` in 6 minutes on the Linux runner, well within its limit (E-49). With the generated proxies and phase 4 (`0d22ece`, `a0f5bba`, merged after local verification on Windows: verify-static 24 of 24, the corpus run), run 47146317219 on `master` at `5345ed4` passed all eleven jobs **[V]** (E-52): in `checks` on Linux and Windows the proxy diagnostics with the negative module's generated proxy classes compiled, the proxy conformance in a native image without reachability metadata with the agent trace, and the phase-4 checks on the JVM and in a native image; in `link-check` `phase5Platforms` on Scala.js and Scala Native and `oracleCheck` on the JVM and Node.js; in `scalajs-core` `jsConformance` with the phase-5 and phase-4 suites; in `scenarios` on both systems the ABI run against `607d1e6`, ABI 3 and ABI 4 rejecting each other; in `scala-next` the phase-5 checks with Scala 3.10.1; and `plugin`, `size-and-corpus` with the corpus run, and `determinism`. The longest job, `checks` on Windows, took 53 minutes of its 130. Not in CI: AP0-P, the measurements, Scala Next on Windows and for the scenarios, the scripted tests and the link check with Scala Next, an IDE, sbt's gRPC remote cache, the proxy measurements (`ap0Phase5Jmh`, `callOverhead`, the size programs), and the newest GraalVM innovation release.

### 14.3 Incremental-compilation scenarios (L3)

Each scenario edits sources, runs `compile`, and compares the resulting metadata with that of a clean build:

1. Add, rename and remove a property.
2. Add a method overload.
3. Change an annotation argument; add an annotation.
4. Add a member to a superclass in the same module, and in an upstream module.
5. Change a type alias used in a signature.
6. Turn a value class into an ordinary class.
7. Add and delete a class.
8. Change nothing: no generator run, no recompilation.
9. Change the constructor of an annotation class that other classes use (R20). Defined behaviour, since phase 3: every TASTy file of the module that the incremental build cannot read is reported as an R111 error with the repair, so that `compile` fails, nothing stale is described, and a clean build of the module gives the clean result (12.3; decision on Q-17, built in the follow-up of phase 3). The scenario needs an empty action cache: without one, sbt once restored the changed state's compilation from an earlier clean build of the same sources, and R20 did not occur (E-42, section 16).
10. Change annotations on an ancestor in another module: a described ancestor (an argument, a second class annotation) and an ancestor without descriptor (arguments, a second annotation, a removed class annotation) (8.7, R23).
11. Change a private member of a class that derives `PrivateAccess`: rename one, insert one; then a stale pair at run time and one at compile time (10.6).

Under sbt 2, returning to a state that was built before is a cache restore and exercises neither Zinc nor the generator. Scenario tests therefore run with a private, empty action cache, reach new states, and record which steps were restores. Scenario 4 needs a fixture in which a class of one module extends a class of another.

AP0 ran scenarios 1 to 8 on its fixture: 23 of 24 steps equalled a clean build; the failing step is scenario 9 in its first form **[V]** (E-21). Since then every change has been checked against the same scenarios; only scenario 9 still fails, now reported as R111 instead of stopping the generator (E-24, E-29, E-31, E-34). Scenario 5 caught a generated form whose TASTy differed between incremental and clean builds (s5a, 12.3; E-29). Scenarios 10 and 11 pass: five steps and four steps, every incremental result equal to a clean build, both stale pairs rejected with the layout message **[V]** (E-31), also in CI on Linux and Windows (E-35). The phase-1 completion puts scenarios 1 to 9 into CI as well, in the `scenarios` job, where a failure other than the known s4b fails the step; with `-Batch` they give 23 of 24 locally, as before (E-34, second round), and the job passes on Linux and Windows (E-36). Phase 3 ran scenario 4 in an upstream module for the first time (s4c to s4e: a class of the application module extends a class of the domain module, which gains a member) and asserts the defined behaviour of scenario 9; all 27 steps of scenarios 1 to 9, the five of scenario 10 and the four of scenario 11 pass, every incremental build equal to a clean one except scenario 9, which passes as defined; the steps that return to an earlier state are restores from the archive of 12.1 and equal the clean build as well **[V]** (E-42).

### 14.4 Benchmarks

| Measure | Method | Baselines |
|---|---|---|
| Application start-up | Time to first descriptor with 100, 1,000 and 10,000 synthetic classes; JVM cold, JVM with AOT cache, native | Empty program |
| Registry bootstrap | Index decode and merge, same sizes | n/a |
| Lookup | `find`, `forClass`, `annotatedWith`, `subtypesOf` | Hash map lookup |
| Constructor invocation | JMH | Direct `new`, `Constructor.newInstance`, `MethodHandle` |
| Property access | JMH, reference and primitive properties | Direct access, `Method.invoke`, `VarHandle` |
| Method invocation | JMH; 0, 1 and 4 arguments; monomorphic and megamorphic call sites | Direct call, `Method.invoke`, `MethodHandle` |
| Proxy overhead | Proxied call with 0, 1 and 3 interceptors, contextual and fixed target, trait proxy and both class forms (S4, S5); first use per shape on HotSpot and in a native image | Direct call; a JDK proxy whose handler uses `Method.invoke`, built by the benchmark itself and no part of the framework. Measured for JDK proxies in phase 5 (E-45), for generated proxies in milestone 6 (11.8, E-50) |
| Proxy shapes | Native executable size and class files with 1, 10 and 100 shapes, traits and open classes | Same program without proxies. Measured in phase 5 (E-45) and for generated proxies (11.8, E-50) |
| Build overhead | Generator time and `Reflect` compile time for the synthetic modules; incremental edit of one class | Plain compilation |
| Native executable size | With and without metadata; scope `All` versus `Annotated` | Same program without the plugin |
| Memory | Retained heap of the registry; resident set size of the native executable | n/a |

**Build and size budgets [D].** Set for the end of the first step of phase 1; the class-file budget re-based on 4.5 KB (decision on Q-21), the clean-build budget defined on the generator's own time plus the second pass (decision on Q-22), and the native budget stated per described member on the metadata alone (decision on Q-34). Two measuring modules: the **synthetic module** of 1,112 described classes with about eleven members each, a fixed regression program; and since phase 1b the **realistic module** of `scripts/GenerateRealistic.java`, 1,088 classes with 17,659 members (16.2 per class, a few large entities and services, many small value objects, events, enums and companions), with private access, annotated overrides, flattened members, arrays and defaults in the proportions of a domain module (E-37). Measured with the same script for every state: a freshly started sbt server with a private, empty action cache, every measured state never built before, medians of five runs on one Windows machine (ranges in the reports). 1 KB is read as 1,000 bytes, as the reports do.

**Native measurement.** Three executables of the same program: with metadata; without metadata; and without metadata but with every member that the dispatchers call reachable from a guarded main. Growth = with − without; application code made reachable = reachable − without; **metadata alone = with − reachable**. A member is a declared constructor, property or method; private members count as metadata, because they are reached only through the class author's accessor.

| Measure | Budget | AP0, specifications as code (E-21) | ABI 2 (E-24) | End of phase 1 (E-34) | Phase 1b (E-37) | Phase 2 (E-40) | Phase 3 (E-42), before; after | Phase 5 (E-45), before; after | Phase 4 (E-51), before (`cbea661`, generated proxies); after | Verdict |
|---|---|---|---|---|---|---|---|---|---|---|
| Generated source per class | at most 60 lines | about 280 lines | 44.1 lines | 49.7 lines | 49.7 lines | 49.7 lines | 49.7; 49.7 lines | 49.7; 49.7 lines | 49.7; 49.7 lines | met |
| Generated class file per class, module class included | at most 4.5 KB | about 10 KB | 5,036 bytes | 4,481 bytes | 4,481 bytes | 4,398 bytes | 4,398; 4,398 bytes | 4,398; 4,398 bytes | 4,398; 4,398 bytes (+620 bytes over the module: its type document) | met: 4,398 bytes since the rename of Q-1 and the decision on Q-35, margin 102 bytes (the rename alone gave 4,505, 5 over) (E-39) |
| Clean build: generator's own time plus second pass, relative to plain compilation | at most 2 times | not measured separately | 1.37 | 1.53 (1.37 to 1.61), computed from E-34's evidence | 1.74 per run (1.50 to 1.99); 1.61 from the medians | 1.72 over six runs (1.46 to 2.35), `master` 1.58 (1.36 to 1.80) under the same load | 1.63 per run (1.47 to 1.81); 1.59 per run (1.47 to 2.30) | 1.57 per run (1.39 to 2.25); 1.61 per run (1.51 to 1.73) | 1.59 (1.45 to 1.69); 1.58 (1.39 to 1.65) | met in the median; one run at 1.99 in phase 1b, one at 2.35 in phase 2 under load, one disturbed run at 2.30 in phase 3, one at 2.25 in phase 5's "before" |
| … the same with the generator's sbt task instead of its own time (reported, not budgeted) | — | about 7 times (2.6 to 18) | 2.13 | 2.23 (2.02 to 2.26) | 2.35 (2.05 to 2.59) | 2.02 and 2.19 in two rounds | 2.34 (2.05 to 2.50); 1.60 (1.48 to 2.32), and 2.13 (1.89 to 2.83) with `managedSources` (12.1) | — | — | — |
| Edit of one class: generator plus second pass | at most 4 s | 3.4 to 4.6 s | 2.46 s | 2.46 s | 2.45 s | not judged: 6.1 s for `master` and phase 2 alike on a loaded machine | 2.56 s (2.45 to 3.73); 2.29 s (2.20 to 2.42) | 2.20 s (2.13 to 2.35); 2.26 s (2.17 to 2.42) | 2.52 s (2.40 to 2.82); 2.60 s (2.34 to 2.76) | met; phase 2's code, measured as phase 3's "before" on a quiet machine, 2.56 s |
| Native metadata alone per described member, synthetic module (standard program; worst case) | at most 450 bytes | not measured | not measured | not measured | 385; 387 | 387; worst case not measured | 384; 387 (standard) | 384.6; 383.6 (standard) | 377.5; 404.9 (standard), after the fix `ff2e371`; 450.4 before it | met after the fix |
| Native metadata alone per described member, realistic module | at most 450 bytes | — | — | — | 408 | 409 | 392; 423 and 388 in two builds of the same code | medians of three builds 397.3; 412.4, every build under 450 | medians of three builds 394.1; 416.1, every build under 450 | met; since phase 5 the median of three builds, and a change between two commits judged by the executables with metadata (below; decision 7 of phase 5) |
| JVM registry bootstrap added by the index | at most 30 ms | about 130 ms | 17.7 ms | 3.4 ms | 1.6 to 13.5 ms between runs of the same code | 10.6 ms (`master` 11.7) | 13.8; 10.8 ms | 14.3; 15.7 ms | 14.5; 14.3 ms | met |
| Native registry bootstrap at 1,112 classes | no regression (1.6 ms) | 1.6 ms | 1.70 ms | 1.70 ms | 1.70 to 1.78 ms | median 1.736 ms of ten cold runs (`master` 1.726) | 1.71; 1.76 ms | 2.26; 1.79 ms | 1.74; 1.73 ms | met within noise |

**Reported without a budget** (decision on Q-34), in every phase report for both modules: the total native growth per class and per member, the application share, and the fixed share from a fit over two sizes of the realistic module. There is no per-class native budget any more; the application share belongs to the scope decision of Q-2 in phase 6, with the realistic module as its measurement.

| Native growth (E-37) | Synthetic, standard | Synthetic, worst case | Realistic, 90 packages | Realistic, 45 packages |
|---|---|---|---|---|
| Classes; members | 1,112; 12,140 | 1,112; 12,140 | 1,088; 17,659 | 550; 8,849 |
| Growth per class (per member) | 11,957 to 11,975 (1,097) | 11,982 (1,098) | 26,266 (1,618) | 27,160 (1,688) |
| Application code made reachable per class (per member) | 7,772 (712) | 7,761 (711) | 19,644 (1,210) | 19,527 (1,214) |
| Metadata alone per class (per member) | 4,203 (385) | 4,221 (387) | 6,622 (408) | 7,633 (474) |

The two sizes of the realistic module give marginal costs of 25,352 bytes per class or 1,548 per member, of which the metadata alone is 341 bytes per member, and a fixed part of about 1.0 MB, made of about 1.1 MB of runtime code that only metadata makes reachable and the module class, while the application share has no fixed part **[V]** for the sizes, **[A]** that the cost is linear between them (E-37).

Phase 2 (E-40), against `master` before it, standard programs: the synthetic module grows by 11,982 bytes per class (1,098 per member), 7,757 (711) of it application code, 4,225 (387) metadata alone; the realistic module with 90 packages by 25,807 bytes per class (1,590 per member), 19,170 (1,181) application code, 6,637 (409) metadata alone. No two-size fit was made. The runtime code of phase 2, the decoder of the new records, the annotation views, the lookups of meta-annotations and defaults and the statics marker of Java classes, is a fixed cost of about 110 KB per executable, with or without metadata, so it cancels out of the growth figures **[V]**. The realistic program without metadata grew by 672 KB, the one with metadata by 164 KB; the difference, which lowers the unbudgeted growth and the application share but not the metadata alone, is not explained **[A]** (E-40).

Phase 3 (E-42), measured before (`master` with phase 2) and after on detached snapshots with nothing else building: it changes no generated code and of the runtime only the text of one exception, and the native figures say so. The synthetic module grows by 11,964 and 11,986 bytes per class, of which the metadata alone is 384 and 387 bytes per member; the realistic module by 25,833 bytes per class before and 25,800 and 25,781 in two builds after, of which the metadata alone is 392 before and 423 and 388 after **[V]**. On the realistic module the executable with metadata varied by 21 KB between the two builds of the same code and the executable with the application made reachable by 594 KB, against which the metadata alone is computed: one build is not enough to judge a change of under about 40 bytes per member there, while the synthetic figure is stable to a few bytes. Whether to report the realistic figure as the median of three builds, about 15 minutes more per measurement, is open **[Q-40]**.

Phase 5 (E-45), before (`master` at `cf90778`) and after, on detached snapshots with nothing else building, the realistic module in three builds each: a program without proxies pays almost nothing, the synthetic executables with metadata differing by 8 KB and the growth per class identical to the byte (11,956 bytes, 1,095 per member), the metadata alone moving by −1 byte per member; the proxy runtime is reachable only through `registry.proxies` and `proxyShape`. On the realistic module the metadata alone rose from 397.3 to 412.4 bytes per member in the median, while the executable with metadata grew by 12 KB, 0.7 bytes per member: the third executable, against which metadata alone is computed, moved by 102 KB and 410 KB between builds of one commit, a spread the median of three does not remove **[V]**. **[D]** The native budget stays on metadata alone, measured as the median of three builds of the realistic module, and a change between two commits is judged by the executables with metadata, which do not depend on the third executable (decision 7 of phase 5, which closes Q-40). Key records add about 28 bytes per key to a proxyable trait's class file, and the synthetic module's generated class files grew by 89 bytes in all; the realistic module class grew by 7.3 KB, nearly all of it the reason text of its 45 sealed traits (10.9). The generator's own time is 2.95 s against 2.88 s on a clean build.

Generated proxies (E-50) did not measure the budgets again: the synthetic and realistic modules have no proxy shapes, and their generated sources changed only in the ABI lines and in the `x b` keys that went with the key tables, so that the descriptor classes shrink by about 104 bytes per proxyable trait **[V]**. A program without proxies grew by 12 KB (synthetic registry dump) and 0 bytes (annotation checks), within the spread of builds of one commit **[V]** (E-50, 11.6). Proxy costs are in 11.8.

Phase 4 (E-51), before (`cbea661`, `master` with the generated proxies) and after (`ff2e371`), on snapshots with the processor affinity `0xFFFF` (the P-cores; without it compilation ran 2.3 times slower on this machine and the edit measured 5.34 s; the cause is not established): every budget met. Its first run, at `519e71d`, measured 450.4 bytes of metadata alone per synthetic member, over the budget, because the type algebra instantiated collection types new to the runtime (`Range` from `indices`, `View.DistinctBy` from `distinct`, `ArraySeq` from `Seq(...)`, and `lift`), and every described class compiled its collection calls larger: the effect of the reading "Runtime code is paid per class" below, which a build-report diff found **[V]**. `ff2e371` replaced those calls with loops and builders of types the runtime already instantiates; the synthetic packages' code is then byte-identical to the base, and what remains is phase 4's own code, a fixed 225 to 262 KB per program (21.6 bytes per synthetic member, 13 per realistic member, less in larger modules) **[V]**. The type document adds 537 bytes to the synthetic module (6 declarations). The generator's own time is 3.12 s against 3.18 s on a clean build.

Readings:

* **Class file.** What remains after ADR-024 is the constant pool of the dispatch code (2.1 KB: names and descriptors of every member it calls, class literals, cast targets, boxing helpers), the specification (0.95 KB), and line numbers, local variables and stack maps (about 0.5 KB), which cannot be switched off because Scala 3.9 has no `-g` option **[V]** (E-24, E-29). Dispatch on `AnyRef` removed the bridges (−558 bytes, E-29); the entry points of phase 1 added 3 bytes (E-34), phase 1b none, because its records are derived where they can be (10.9, E-37), phase 2 none on average: 20 bytes in one class, for the two defaults of the annotation class `Tag` (E-40). The margin to the re-based budget was 19 bytes. The rename of Q-1 took 24 of them and 5 more: every generated class named its superclass twice in its constant pool, as the class `com/anjunar/scalaee/reflection/spi/ClassMetadata` and in its `Signature` attribute, and each name is 12 characters longer than `anjunar/reflection/spi/ClassMetadata` **[V]** (E-39). Scala 3 writes that attribute for every class whose superclass is not `Object`, generic or not. **[D]** Generated code is compiled without generic signatures (`-Xno-generic-signatures` in the plugin's passes, 12.1; decision on Q-35): only Java compilers and Java reflection read them, and generated classes are no API (ADR-004). That removes the class's and its methods' `Signature` attributes, 107 bytes per class: 4,398 bytes, with the same registry dump **[V]** (E-39).
* **Clean build.** The second pass costs about 1.3 to 1.4 times plain compilation; it is mostly typer, about 9 ms per generated class, spent on the dispatch code rather than the encoded strings **[V]** (E-24). Until phase 3 the sbt task of the generator added 8 to 10 s to a clean build, which was taken for the storing of the generated sources in sbt's action cache. Phase 3 removed the store (12.1), and found that on this Windows machine about 7 s of it was the first read of the freshly written sources, which now appears in `managedSources`, so the clean build got no measurably faster there; removing the store took about 2 s off **[V]**, **[A]** for the split (E-42). Reports give the generator's own time, its task time and `managedSources` separately.
* **Native growth.** Most of a described class's native growth is application code that the dispatchers make reachable: in a closed world every described member is invocable, so the image must contain every member and what it reaches. That is three quarters of the growth on the realistic module, whose bodies sort, group and copy, against two thirds on the synthetic module, whose bodies concatenate strings; it depends on the application, and scope (Q-2) is what reduces it. The metadata alone costs about 400 bytes per member on both modules, so the budget is stated there **[V]** (E-37). On the synthetic module the metadata is about 4.2 MiB for 1,112 classes, of which 1.3 MiB is encoded text in the image heap and 2.3 KB per class machine code of the dispatchers (E-24).
* **Runtime code is paid per class.** A collection type that the runtime instantiates, even on a path that only metadata reaches, becomes a possible receiver of the collection calls in application code that the dispatchers inline: one `Vector.range` in the decoder cost about 1.2 KB per synthetic class, and the fix was to avoid it (E-37). In the same way the entry points of phase 1 broke the earlier per-class budget once, at 12,465 bytes, while `newArray` was generated for every class (E-34). Small changes to reachable code move a native image by tens of kilobytes through inlining, so a change to runtime or generated code is measured against a snapshot of `master` (E-37).
* **Other platforms.** Per-platform figures in 13.7.

Already measured and unproblematic: a no-op build runs neither generator nor compiler; time to first descriptor with members, 1.91 ms in a native image (first invocation 2.06 ms) and about 137 ms on a cold JVM, with a registry bootstrap of 92.7 to 103.8 ms with metadata **[V]** (E-24, E-29, E-34, E-37); a module with 10,000 classes bootstraps in 146 to 173 ms on the JVM (10.7); the proxy costs of 11.8. If a budget is missed, 4.5 says what follows.

**Invocation [V]** (E-29): static backend, monomorphic call sites, ns per operation, medians. HotSpot through JMH (one fork, 5 × 1 s warm-up and measurement); the native image through timed loops whose own overhead, about 4.6 ns, is included in every native row.

| Workload | Direct, Graal JIT | SPI, Graal JIT | Public API, Graal JIT | Public API, C2 | Public API, native image |
|---|---|---|---|---|---|
| construct `Target(Int, String)` | 2.56 | 2.50 | 4.73 | 5.29 | 9.01 |
| get `name` | 0.33 | 0.59 | 1.10 | 1.12 | 5.90 |
| set `name` (`setAny`) | 0.91 | 1.06 | 1.97 | 1.86 | 3.54 |
| invoke `zero()` | 0.43 | 0.58 | 1.23 | 1.96 | 6.59 |
| invoke `one(Int)` | 0.37 | 1.05 | 2.64 | 4.70 | 7.34 |
| invoke `four(Int, Int, Int, Int)` | 0.37 | 1.96 | 5.55 | 10.08 | 11.92 |
| hydrate `Order` from a row of four boxed values | 3.58 | 3.79 | 6.82 | 8.71 | 10.98 |

* The public API costs 0.5 to 7.5 ns above the SPI on HotSpot and at most 5.2 ns in the native image, and the descriptor layer allocates nothing: what a call allocates is the caller's varargs array and the result. Before the layer was rebuilt it cost 9 to 390 ns and 40 to 1,056 bytes per call.
* The two expectations of draft 0.5 hold. Warm invocation through the public API is faster than cached core reflection: `Method.invoke` from a cached `Method` costs 6 to 11 ns on HotSpot and 13 to 15 ns in a native image (E-25), and the dynamic backend of AP0-R, which adds validation, was 2.3 to 3.0 times slower than the static one through the public API on HotSpot and 1.8 to 2.0 times in the native image (E-29). Time to first descriptor grows with the number of classes only through index decoding.
* Not measured yet: megamorphic call sites (many described classes through one descriptor call site), the error path, and the AOT-cache configuration of 13.6; the first two are 6b (18).
* Memory: with every descriptor of the synthetic module materialised and one member of each class executed, the registry retains 29.4 MB of heap and metaspace on HotSpot, 26.5 KiB per class, most of it the generated classes in metaspace; the native executable's peak working set is 14.3 MiB **[V]** (E-27).

**Invocation budgets [D]** (decision on Q-14, as E-29 proposed them; static backend, warm, single-threaded, a monomorphic call site):

| Measure | Budget | Measured, worst workload (E-29) | How it is checked |
|---|---|---|---|
| Public API above the SPI, HotSpot (Graal JIT and C2) and native image | at most 10 ns per call | 7.5 ns (C2, invoke with 4 arguments); 5.2 ns in the native image | each phase report |
| Public API against the direct call, HotSpot | at most direct + 15 ns | +9.6 ns | each phase report |
| Allocation by the descriptor layer | none: per call at most the caller's varargs array (and its wrapper where the JIT keeps it), the result, and boxing | 0 bytes for get, setAny and invoke with 0, 1 and 4 arguments; `newInstance` exactly what `new` allocates, Graal JIT and C2 **[V]** (E-34) | allocation test in every CI run |
| Through the SPI, HotSpot | at most 5 ns for get, set and invoke with up to 4 arguments; at most direct + 2 ns for construct | 0.6 to 2.6 ns; construct +0.4 ns | each phase report |
| Error path | not budgeted: message text is built only when an exception is thrown | — | — |
| Megamorphic call sites | set when measured | not measured | — |

Time budgets are checked in each phase report until a quiet runner exists; there is no nightly job for now.

---

## 15. Architectural decision records

Each record states status, context, decision, consequences and the condition for revisiting. "Accepted" means accepted for implementation. Where AP0 or AP0-P verified a decision, the record says so; status notes of draft 0.9 record what phase 1 has implemented since. Verification ran on Windows, and in CI also on Linux (E-32).

**ADR-001 — Build-time generation by post-compilation TASTy analysis.** *Accepted; confirmed end to end by AP0 (E-21).*
Context: the framework needs whole-module discovery, full Scala types, compiler-checked output and stable APIs. Decision: analyse compiled output, generate Scala source, compile it in a second pass. A compiler plugin and macro-only derivation are rejected as backbone. Consequences: a build integration and a second compilation pass are required; types must be rendered as source. AP0 found the second pass too expensive when specifications are code; ADR-024 answers that. Revisit if the clean-build budget of 14.4 is still missed by more than a factor of two with ADR-024 and a narrowed scope.

**ADR-002 — TASTy Inspector as analysis front-end.** *Accepted; confirmed by AP0 (E-20, E-21).*
Context: two viable readers exist (3.3). Decision: `scala3-tasty-inspector` at the Scala version of the module being processed, used through `Quotes`. Extraction produces the canonical model and nothing else depends on the front-end. Consequences: the compiler JARs are needed at build time; the extractor is not thread-safe; the inspector version must match the module, an older inspector rejects newer TASTy. `Quotes` supplied everything AP0 needed. Revisit if start-up or memory cost is unacceptable, or `Quotes` lacks required information; tasty-query is the prepared alternative.

**ADR-003 — Scala source text as generation target for code.** *Accepted; narrowed by ADR-024.*
Decision: everything that executes is emitted as Scala source: dispatchers, class-token arrays, annotation instances, proxy classes and their creation switches (ADR-029). Data travels as encoded text inside that source (ADR-024). Native-image registrations were JSON resources; since the generated proxies (ABI 4, E-50) no module emits any. Type references are fully qualified and rooted. Consequences: generated code is readable, diffable and type-checked; a renderer for types and signatures must exist and its subset is explicit.

**ADR-004 — Application code never references generated code.** *Accepted.*
Decision: generated classes are reached only through `ServiceLoader` and the registry. They live in the package of the described class under names that cannot be written in ordinary source. Naming and placement are unspecified implementation detail. Consequences: no cyclic compilation, no IDE errors, freedom to change the layout.

**ADR-005 — Registry bootstrap through `java.util.ServiceLoader`.** *Accepted; verified with generated Scala modules in a native image (E-19, E-21). Status (draft 0.9): holds for the JVM and the native image, where the internal `Discovery` is the only `ServiceLoader` caller (E-29); on Scala.js and Scala Native a generated `spi.ModuleList` takes its place behind the same seam (9.3, E-26), generated from the manifests and linked by the link check since phase 3 (E-42). A registry error during assembly reaches a JVM caller as the cause of `ServiceConfigurationError`, because the runtime assembles while `ServiceLoader` instantiates its provider; since the follow-up of phase 3 `Reflection.registry` throws a registry error as it is, on every access (9.6, E-42).*
Context: generated modules in several JARs must be found without scanning and without a compile-time reference. Decision: one `MetadataModule` provider per module; the runtime itself is bound as a `ReflectionProvider`. The runtime also names an anchor provider for `MetadataModule`, so that a native image knows the service even when no module exists (13.2). Consequences: merged JARs must concatenate service files; `ServiceLoader` is the single allowed dynamic mechanism (until ABI 4 the JDK proxies of ADR-023 were a second one; ADR-029). Revisit if a native-image release requires explicit metadata: then the plugin emits it.

**ADR-006 — Indexed dispatch.** *Accepted; confirmed by AP0 (E-21). Status (draft 0.9): dispatch on `AnyRef` targets without bridges; one dispatch method with an operation code measured and not adopted (10.1, E-29); monomorphic invocation measured (14.4), megamorphic not yet; by-name arguments through `ByNameCall`, still without a lambda in generated code (E-34); the SPI shape is frozen (ADR-028).*
Decision: one generated class per described type with `construct`, `get`, `set`, `invoke` switching on a member index. No `invokedynamic` in generated code, enforced by a bytecode scan. Consequences: one class per type, no run-time class spinning by the JDK, boxing through `Array[Any]`, megamorphic wrapper call sites. Revisit with benchmark results (10.8).

**ADR-007 — Run-time guarantees and the use of `java.lang.reflect`.** *Accepted; revised by ADR-023 and after AP0-P, and again by ADR-029 (2026-12-03): with generated proxies there is no proxy boundary, and no `java.lang.reflect` reference is allowed outside compile-time-only code. Built in milestone 4 of the generated proxies: the scan's proxy allowances and its check of `Proxy.newProxyInstance` call sites are removed, and it reports 0 `java.lang.reflect` references for the API, the runtime and every generated module (E-50). The rest of this status note is historical. Status (draft 0.9): the proxy creation call sites, and with them the type `InvocationHandler`, move from `MetadataModule` into a JVM-only SPI class (10.1). On Scala.js and Scala Native the discovery seam would look up two fixed classes through `Reflect.lookupInstantiatableClass` (9.3), a mechanism this record did not list; since the Scala.js core it is the discovery seam's allowance on Scala.js and Scala Native, for the two fixed classes of 9.3 (N6, E-48). Built in phase 5 (E-45): the boundary allowances hold in the runtime's proxy package and in the generated `Proxies` classes only, and `InvocationHandler` appears in `spi.ProxyModule.newProxyInstance`, while `MetadataModule` is unchanged; the scan enforces both. `Method.getReturnType` is not allowed at the proxy boundary: decision 2 of phase 5 first chose to allow it, and was re-decided on 2026-12-03 after the follow-up showed that it cannot tell the two proxy methods of one key apart (11.3).*
Scope: `scala-ee-reflection-api`, `scala-ee-reflection-runtime` and all generated code. Guarantees: zero class-path scanning; zero reflective invocation of application methods; zero custom bytecode generation at build or run time; proxies only as generated Scala classes (ADR-029; until ABI 4, JDK interface proxies, ADR-023); no native-image metadata needed for generated code (until ABI 4, the proxy registrations were generated automatically); identical public API on every platform.
Forbidden everywhere: `Method.invoke`, `Constructor.newInstance`, `Field.get`/`set`, `InvocationHandler.invokeDefault`; `Class.forName`; `ClassLoader.loadClass`; the introspecting methods of `Class` (`getMethods`, `getDeclared…`, `getFields`, `getConstructors`, `getAnnotations`, `newInstance`); `java.lang.reflect.Array`; calls on `java.lang.invoke.MethodHandles.Lookup` and calls of `MethodHandles.lookup`, `privateLookupIn` and `publicLookup`; `sun.misc.Unsafe`; Java serialization; class-generation libraries; class-path, JAR and file-system scanning. A `Lookup` in the bootstrap signature of a lambda or of a string concatenation is not a lookup; framework code may use both, generated code contains no `invokedynamic` at all (13.1).
Forbidden since ABI 4 (ADR-029): every other reference to `java.lang.reflect`, `java.lang.reflect.Proxy` and `InvocationHandler` included, outside compile-time-only code **[V]** (E-50). Until ABI 4 these were allowed at the proxy boundary, that is in the runtime's proxy package and in the generated `Proxies` classes: `Proxy.newProxyInstance` with constant interface arrays, `Proxy.isProxyClass`, `Proxy.getInvocationHandler`, implementing `InvocationHandler`, and the read-only accessors `getName`, `getParameterTypes`, `getParameterCount` and `getDeclaringClass` on the `Method` objects a proxy passed in; the type `InvocationHandler` appeared in the SPI signature `ProxyModule.newProxyInstance` (historical; E-45).
Allowed everywhere: class literals; `Object.getClass`; `Class.getName`, `isInstance`, `cast`, `isAssignableFrom`; `java.util.ServiceLoader` for the framework's provider interfaces (`MetadataModule`, `ReflectionProvider`; `ProxyModule` was one in phase 5 and is returned by `MetadataModule.proxies` since ABI 4).
Until ABI 4 the JDK generated proxy classes at run time on HotSpot, which this record permitted as the platform mechanism; since ABI 4 nothing is generated at run time on any platform. Build-time code (generator, plugin) is not restricted. Enforced by the checks of 13.5 and the coding rules of 13.1.

**ADR-008 — Accessibility follows the language.** *Accepted; revised by ADR-027 (private access through companion-expanded derivation), which is implemented (E-31).*
Decision: accessors are generated only for members that generated code may legally call: public members, and qualified-private members by opt-in. `private` and `protected` members can appear as metadata without accessors. No mechanism bypasses access control. Consequences: frameworks that want private state need an opt-in by the class author (Q-10).

**ADR-009 — Symbolic, normalised, interned type model with a sound, incomplete algebra.** *Accepted.*
Decision: the `Type` model of 6.3; three knowledge levels (6.5); conformance answers `Yes`, `No` or `Unknown`, and `Yes`/`No` must never be wrong. Consequences: no run-time type checker; callers must handle `Unknown`.

**ADR-010 — `SymbolId` uses SemanticDB symbol syntax.** *Accepted.*
Decision: reuse the documented SemanticDB format for symbol identities instead of inventing one. No dependency on SemanticDB libraries. Consequences: unambiguous identities for classes, objects, members, overloads and type parameters; overload disambiguators depend on declaration order.

**ADR-011 — Annotations as structural data plus optional typed instances.** *Accepted. Status (draft 0.9): built in phase 2 for every argument form of 8.6, with sites, targets, known defaults and meta-annotations; a stable object stays an `EnumCase` within format 2 (8.1; E-40, decision on P1 of phase 2).*
Decision: section 8.1. Consequences: every annotation is queryable structurally; a typed instance exists for every occurrence whose arguments are in the supported subset (8.6). Since ADR-022 only Scala annotations are modelled.

**ADR-012 — Descriptors store declared members; inheritance is resolved at run time.** *Accepted. Status (draft 0.9): implemented (E-34); flattening and its limits stay as built and are stated in 7.4 (decision on Q-31). Phase 4 built skeleton types without members, for conformance (6.5, E-51); describing large library ancestors once with their members, as "library descriptors", is accepted as a design and built after 1.0 as an opt-in build setting; in 1.0 flattening stays the documented behaviour (decision P3 of 2026-12-03, 6.5, 18).*
Decision: a generated class describes the members its class declares. Inherited members are resolved through stored base types with type substitution and cached. Members of ancestors without a full descriptor are flattened into the first described subclass. Consequences: compact metadata; inherited methods dispatch through the declaring class's dispatcher, virtual dispatch selects overrides.

**ADR-013 — Proxies are generated at build time; interceptor chains are assembled at run time.** *Superseded by ADR-023 (2026-12-01); its direction is taken up again by ADR-029 (2026-12-03).*
Former decision: generated interception subclasses and trait proxies. Replaced by JDK interface proxies; interceptor chains are still assembled at run time. ADR-029 returns to generated trait proxies and interception subclasses, as Scala source on every platform, with delegating class proxies only where construction is proven inert.

**ADR-014 — Exceptions propagate unchanged; arguments are validated before the call.** *Accepted. Status (draft 0.9): every exception phase 1 can raise is tested with its message (7.5, E-29, E-34).*
Decision: no wrapper exception around invoked code. Arity and run-time classes of arguments are checked by the runtime wrapper before dispatch. Consequences: natural stack traces; a `ClassCastException` after validation is always user code.

**ADR-015 — Baseline versions.** *Accepted.*
Decision: Scala 3.9 LTS minimum, artifacts compiled with it; JDK 25; sbt 2.1.x; GraalVM 25.x. Scala 3.3 LTS is not supported. Consequences: the framework can rely on the Scala-3-compiled standard library, `VarHandle`-based lazy vals in user code and stable `Symbol.newClass`. The reflection runtime uses no API newer than Java 17, so the JDK baseline could be lowered later without redesign.

**ADR-016 — JDK Class-File API for details of Java-defined classes.** *Superseded by ADR-022.*
Context: the Scala compiler does not read Java annotation default values or parameter annotations (E-8). Former decision: the generator reads these from class files with `java.lang.classfile`. With Java annotations excluded from the model, the generator reads no class files and needs no JDK newer than its compiler requires.

**ADR-017 — Metadata as generated code; module index as embedded strings.** *Superseded by ADR-024.*
Former decision: class metadata is constructed by generated code from the canonical data classes. AP0 implemented it and measured its cost: about 280 lines of source and 10 KB of bytecode per class, a second pass of about seven times plain compilation, 41 KB of native executable per class (E-21). Its own revisit condition is met. The embedded-string index it also decided is kept in ADR-024.

**ADR-018 — Discovery scope is a policy with default `All`.** *Accepted; default subject to Q-2. Status (draft 0.9): a described class costs 12.0 KB of native executable on the synthetic module and 26.3 KB on the realistic module, of which 7.8 and 19.6 KB is application code the dispatchers make reachable; the metadata alone costs about 400 bytes per member, and the native budget is stated on it (14.4, E-24, E-37; decision on Q-34). The policy is built in phase 3: `ReflectionScope.All` and `Annotated`, include and exclude globs, `@unreflected` on classes, R122 for what is left out (9.1, E-42).*
Decision: all public owned types are described by default; narrowing by globs, `@unreflected` and a root-driven `Annotated` scope. Consequences: zero configuration by default; larger native executables until scope is narrowed. Every described class and member becomes reachable in a native image; AP0 measured this together with the code-based layout (E-21). The default is re-examined with the numbers of the encoded layout.

**ADR-019 — Macros are limited to call-site types.** *Accepted. Status (draft 0.9): ADR-027 adds a second macro to the main path, `PrivateAccess.derived`, which expands in the class author's companion, and its compile-time layout check `PrivateAccess.checked` in generated code (10.6).*
Decision: the only macro in the main path derives `TypeToken[T]`. It shares the `TypeRepr → Type` conversion with the generator. Further macros (typed handles) are optional and experimental.

**ADR-020 — API and runtime are separate artifacts bound by a provider.** *Accepted.*
Decision: user code compiles against `scala-ee-reflection-api`; `scala-ee-reflection-runtime` is discovered as `ReflectionProvider`. Consequences: no split packages, a small and stable compile-time surface, a replaceable runtime for tests.

**ADR-021 — Contextual references are explicit; no client proxies.** *Superseded by ADR-023 (2026-12-01).*
Withdrawn: `Context[T]` is not part of the platform API; contextual references are transparent again, through JDK interface proxies (ADR-023), since 2026-12-03 through generated proxies (ADR-029). Still valid: lazy loading of entities is not a Reflection proxy case. The original record follows.
Context: Jakarta CDI injects normal-scoped beans through client proxies, generated subclasses that resolve the current instance on every call. In Scala these require subclassing arbitrary classes, forwarding `val` accessors and bypassing constructors, and they cannot exist for final classes, case classes or sealed hierarchies. The platform adopts Jakarta EE concepts, not its historical mechanisms, and prefers explicit Scala abstractions over transparent ones (G11, N10).
Decision: contextual references are explicit values of type `Context[T]` with `get: T` and `getOption: Option[T]`, resolved against the active scope on each access. `Context[T]` and the scope SPI belong to the platform (dependency injection or a shared platform module), not to Reflection, which stays domain neutral (G9). Reflection generates no proxy for contextual references and provides no delegating proxies for classes. ORM lazy loading uses explicit references of the persistence layer instead of entity proxies.
Consequences for Reflection: proxies are limited to interception subclasses and trait proxies (11.2); bytecode generation is off the table (3.4); Q-5 and R11 are closed. No new metadata is needed: an injection point such as the constructor parameter `session: Context[UserSession]` keeps its full applied type (verified for parameterized types, E-3), so a container reads the bean type from `Parameter.tpe`, and `TypeToken[Context[UserSession]]` serves programmatic lookup. The bean class `UserSession` may be final or a case class.
Consequences for the platform, recorded here for the dependency-injection design:
(a) A bean can store `context.get` in a field and keep a stale instance, which client proxies prevented. The container can reject the risky case at bootstrap from Reflection metadata: a bean of a narrower normal scope injected directly, not as `Context[T]`, into a bean of a wider scope.
(b) Cycles between normal-scoped beans stay resolvable when they are injected as `Context[T]`, because resolution is deferred to `get`.
(c) Context propagation across asynchronous boundaries cannot rely on `ThreadLocal` alone. Candidates are explicit context values, `ScopedValue` (final in JDK 25, JEP 506) and the local state of effect systems.
(d) Libraries that expect Jakarta client-proxy semantics are not supported.

**ADR-022 — Scala annotations only.** *Accepted (2026-12-01); inheritance revised by ADR-025. Status (draft 0.9): in phase 2 Java annotations stay out of the model and the generator lists them, as R103 and in its `--report` output, for `reflectionReport` (phase 3); Java classes are described as types, and Java annotation interfaces are not described (7.4, 8; E-40).*
Context: annotations are read at build time from TASTy, where Scala annotations are complete: arguments, named arguments and defaults through default getters (E-2). For Java annotations the compiler skips default values and annotations on parameters of Java methods (E-4, E-8); supporting them would need a class-file reader (ADR-016) and generated implementations of annotation interfaces for typed instances (former Q-9). Their main use, compatibility with Jakarta annotations, is not a goal (N10).
Decision: only Scala annotations are part of the model. Framework annotations are Scala classes extending `StaticAnnotation` with `val` parameters; for annotation classes marked `@reflect` the generator enforces this and the argument subset of 8.6. Java annotations on described elements are not extracted and are listed in `reflectionReport`. Annotation inheritance does not use `java.lang.annotation.Inherited`; ADR-025 defines it. Repetition needs no container annotation.
Consequences: bytecode analysis disappears from the architecture, the hybrid is TASTy analysis plus one macro; ADR-016 is superseded; A-9, A-10, R5, Q-4 and Q-9 are closed; phase 2 shrinks. Limitation: Java source cannot apply Scala annotations, because `javac` accepts only annotation interfaces. Classes written in Java can still be described as types and invoked, but cannot be declared beans, entities or resources by annotation; a framework that wants them needs an explicit registration of its own (G11).

**ADR-023 — JDK interface proxies as the only proxy mechanism.** *Superseded by ADR-029 (2026-12-03); the record below is historical and describes phase 5 as it was built. Was: accepted (platform decision, 2026-12-01); supersedes ADR-013 and ADR-021. Confirmed by AP0-P with the additions below (E-22); the Linux run is pending. Status (draft 0.9): AP0-P is not part of CI and still runs on ABI 1; the creation call sites go into a JVM-only SPI class instead of `MetadataModule` (10.1, E-26). Implemented in phase 5 on ABI 3 with generated key tables, call sites and registrations: every check of AP0-P and four new ones pass on the JVM and in native images built with exact reachability metadata only (section 11, E-45); the owner's decisions on phase 5 of 2026-12-03 add three request meta-annotation forms, `@proxiedResult`, `@proxiedParameter` and `@proxied(optional = true)`, built in its follow-up (11.4, 11.5).*
Context: Anjunar CDI keeps the transparent contextual references of Jakarta CDI. Generating proxy classes (subclasses, delegation classes, bytecode) would mean a proxy compiler of our own, with all of Scala's restrictions on subclassing. The Java platform provides interface proxies, and the native-image builder prepares them at build time for registered interface lists.
Decision: Reflection uses only `java.lang.reflect.Proxy`. Beans that need contextual resolution or interception expose a Scala trait or Java interface; other classes are injected directly. The generator emits the tables from `java.lang.reflect.Method` to dispatcher index (11.3), constant-array creation call sites and native-image registrations for every proxy shape (11.4, 13.2). The runtime provides a domain-neutral handler that maps the method, resolves the target through a `TargetSource`, runs the interceptor chain and calls the generated dispatcher (11.2). Excluded: generated subclass proxies, generated delegation classes, custom bytecode generation, Byte Buddy, CGLIB, Javassist, GraalVM's experimental run-time class loading.
Verification (E-18, Scala 3.9.0, JDK 25, Oracle GraalVM 25.3.4.1, `--exact-reachability-metadata`): overloads, inherited methods, generic erasure, concrete trait methods, `val` accessors, two interfaces in one shape, `equals`/`hashCode`/`toString`, unchecked exceptions and `Future` results behave identically on JVM and native image; constant-array call sites need no metadata; dynamic interface arrays work with a generated registration and fail without one. AP0-P then ran eleven checks against the real SPI and runtime (E-22): method mapping for 40 methods of three proxy classes, contextual targets, every `proceed` variant including another thread, asynchronous results, object methods, exceptions, target-less proxies, the closed world, both registrations each on its own, a bytecode scan and an agent trace. All pass on the JVM and in native images with identical output.
Additions from AP0-P:
(a) Representation at the proxy boundary: value classes are converted through their generated metadata, by-name arguments pass as `Function0`, generic arrays are never cast to `Array[Any]` (11.2, 10.5).
(b) Member model: proxied `val`, `var` and parameterless `def` are `Property` members; the context carries a `Member` (11.6).
(c) Key tables and shapes: derivation rules for JVM keys; tables hold declared members plus overridden keys and are merged per shape; canonical order by binary name; minimal interface set per class (11.3, 11.4).
(d) ADR-007 allows `Proxy.getInvocationHandler` and the `InvocationHandler` type in the SPI.
(e) `invokeDefault` cannot be made to work in a native image of GraalVM 25.3.4.1; Q-16 is closed. Scala's static forwarders for concrete trait methods would allow executing trait bodies of target-less proxies without reflection, but only from generated Java source and by relying on a compiler encoding; not adopted.
Consequences, positive: no proxy generator and no signature rendering for proxies; final classes and case classes can be contextual or intercepted behind a trait; one mechanism on both platforms; phase 5 shrinks. Measured cost: 7 to 11 ns per call on HotSpot, 10 ns in a native image, no allocation by the handler beyond the JDK proxy's own (11.8).
Consequences, negative, all confirmed as stated: a trait per contextual or intercepted bean; self-invocation and methods declared only in the class are not intercepted; checked exceptions not declared with `@throws` arrive wrapped in `UndeclaredThrowableException`; concrete trait methods of target-less proxies are not executed; the JDK proxy allocates an argument array and boxes primitives on every call unless the JIT removes it.
Revisit if the trait requirement proves unacceptable for the platform's users, or if a later JDK offers a better standard mechanism. *Revisited on 2026-12-03:* the owner chose one proxy mechanism on every platform, generated classes (ADR-029); "a trait per contextual or intercepted bean" no longer holds for interception (S4) or for inert classes (S5).

**ADR-024 — Specifications as encoded text; code only for what executes.** *Accepted (2026-12-01); supersedes ADR-017. To be verified against the budgets of 14.4 at the start of phase 1. Status (draft 0.9): implemented as ABI 2 and measured (E-24): it describes exactly what ABI 1 described; five of the seven budgets of 14.4 were met at first; with the class-file budget re-based on 4.5 KB and the clean-build budget defined on the generator's own time (decisions on Q-21 and Q-22), all seven are met at the end of phase 1 (E-34). The native budget has since been stated per described member on the metadata alone and is met on both measuring modules (decision on Q-34, E-37). Format 2 has since gained extension records (10.9, E-31, E-34, E-37).*
Context: AP0 generated each class specification as code, as ADR-017 decided. For a synthetic module of 1,112 classes that meant 313,000 lines of generated source against 14,000 lines of application source, a second compilation pass of about seven times plain compilation, and 45.6 MiB more native executable (E-21). Almost all of it was the construction of specification objects, not the dispatchers.
Decision: a generated class contains the dispatch methods, the array of class tokens, annotation and object instances as code, and the specification as versioned, line-oriented text in string constants. The module index and the proxy data are encoded the same way (the key tables of phase 5; since ABI 4 the shapes' member lists, 11.3). One codec in `com.anjunar.scalaee.reflection.spi` writes the text in the generator and reads it in the runtime; the model it reads and writes is the shared specification model (10.9). This is ABI 2.
Consequences: the generated-code ABI shrinks to the dispatch contracts and the format version; generator and runtime cannot disagree about the format, because they share its implementation; specifications are no longer type-checked by the compiler, so the codec carries round-trip tests and golden files compare the decoded form; the readable generated specification of AP0 is replaced by a report that prints the decoded model. The golden oracle of AP0 is regenerated for ABI 2.
Alternatives rejected: a binary encoding (no benefit for the measured problem, loses inspectability; possible later behind the same methods); resource files (need resource registration in native images and I/O at run time, 13.1); keeping code and only shortening its layout (the compiler would still type-check every constructor call).
Revisit if decoding shows up in start-up measurements, or if the budgets of 14.4 are missed (4.5).

**ADR-025 — Effective annotations across the hierarchy, with provenance.** *Accepted (2026-12-01); revises the inheritance rule of ADR-022 and 8.5. Status (draft 0.9): implemented and verified on the JVM and in a native image (E-31); Q-20 closed. Annotation sites and meta-annotations built in phase 2, with copies taking the site of the element they are copied into (8.4, 8.5, 8.7; E-40). Setter override chains are not followed (Q-27).*
Context: draft 0.6 inherited only class annotations whose class carried `@inherited`, along the superclass chain, and left traits and overridden methods to each framework through `Method.overridden`. Downstream frameworks (interceptor bindings, validation, REST resources) need annotations from traits and from overridden methods and parameters; every framework would otherwise implement its own rule, differently. The compiler provides the facts: the linearisation, and the override chain across traits, generic substitution and several parameter lists (E-23).
Decision: every annotated element has `declaredAnnotations` and the effective `annotations`. The effective view collects class annotations along the linearisation and member and parameter annotations along the override chain, parameters matched by position; the nearest declaration comes first; nothing is merged; every occurrence records its source. Annotation classes marked `@notInherited` stay declared-only. The rule is part of the shared model and independent of execution backend and platform. Section 8.7.
Consequences: `@inherited` is replaced by `@notInherited`, inverting the default; `annotations` changes its meaning from declared to effective; the encoded specification gains references to overridden members; `annotatedWith` follows the effective view and `declaredAnnotatedWith` is added; annotations of ancestors without a descriptor are copied at build time and can go stale (R23).
Alternatives rejected: Java's `@Inherited` semantics (classes only, superclasses only); merging argument values across levels (no rule that suits every framework); aggregation entirely at build time (copies everything into every subclass and goes stale across modules).

**ADR-026 — One execution backend: generated dispatchers.** *Accepted (2026-12-01), decided by the project owner after AP0-R (E-28). Status (draft 0.9): implemented; the dynamic backend is removed and every static result is unchanged (E-31).*
Context: two proposals of 2026-12-01 questioned execution through generated dispatchers: executing through Java reflection instead, or keeping both behind the SPI as development and production backends. A pre-study (`docs/ap0r/prestudy.md`), a reflective implementation of the SPI with verified parity (`docs/ap0r/prototype.md`), the SPI finalisation with a fixed descriptor layer (`docs/phase1/spi-finalisation.md`) and the Q-10 spike (`docs/ap0r/q10-private-access.md`) compared them on functional scope, Persistence, the JVM development build, and run-time cost and memory (`docs/ap0r/decision-rule.md`).
Decision: the generated dispatchers of ABI 2 are the only execution backend. No reflective backend is offered. G3 and ADR-007 stay as written.
Evidence: through the public API the static backend is 2.3 to 3.0 times as fast on HotSpot and 1.8 to 2.0 times in a native image; its native executable is 13 % smaller; it needs no reflection registration in a native image; it runs on Scala.js and Scala Native; private state is reachable without reflection (ADR-027). The reflective backend shortened the edit cycle by about 10 to 20 % and the backend's share of a clean build from 2.2 to 0.5 times plain compilation.
Consequences: the dynamic backend is removed from the build: the module `reflection-backend-dynamic`, the setting `reflectionBackend`, the generator's dynamic mode with its class-file verifier and resources, the scoped exception in the forbidden-API scan, and the differential CI steps. Its reports and evidence remain. The renderer's "at first" limits (opaque types in signatures, F-bounded and higher-kinded type parameters, refinements, top-level definitions; 10.5, 16.6) are closed in the static backend in phase 1 and, as phase 4's milestone 6, in 6a-T before the freeze; refinements stay unsupported (decision P7 of 2026-12-03, 18). The cost of the second pass remains the subject of 14.4, phase 3 and Q-13.
Revisit if the second pass becomes the dominant cost of development builds after phase 3 and Q-13, or a downstream framework needs a capability that generated code cannot provide.

**ADR-027 — Private access through companion-expanded derivation.** *Accepted (2026-12-01); revises ADR-008 and 10.6; closes Q-10. Status (draft 0.9): implemented and verified on the JVM and in a native image (E-31; spike E-30), with diagnostic R108 and scenario 11 of 14.3; its contract is part of the ABI every module declares under ADR-028, ABI 3 until the generated proxies and ABI 4 since (E-50).*
Context: generated code reaches only what its package can see (ADR-008), but Persistence hydrates entities through private constructors and private fields. In the Q-10 spike, a macro expanding in the companion object reached private and protected members through the language's own companion access, without reflection, with identical results on the JVM, in a native image without registrations, on Scala.js and on Scala Native; scenario (b) cost 6.2 to 8.3 ns per row on HotSpot (`docs/ap0r/q10-private-access.md`).
Decision: a class author opts in per class with `derives PrivateAccess`; a generic class declares the accessor as a `val` in its companion instead. The macro expands an index-based accessor in the companion. The generator finds it in TASTy by its type, gives the class's private and protected members ordinary dispatch indices, and the generated class delegates those cases to the accessor, which it holds in a field. Macro and generator compute the member indices with one shared function. The specification records the accessor's layout per class; the runtime compares it once per class, and the generated class repeats the comparison at compile time, so that a stale pair fails with a message instead of returning a wrong value. Reached: private and protected constructors, private `val`s (read only), private `var`s (read and written), private and protected methods and parameterless `def`s, private `lazy val`s. Not reached: constructor parameters without `val` or `var`, and private members of a superclass, which use the superclass's own accessor. Final fields are never written.
Scope of 13.1 and ADR-007: `derives` compiles the given to a `lazy val` whose initialiser uses the compiler's lazy-val support. That is compiler output in the author's companion, not framework or generated code, and it is accepted; the macro's own output follows 13.1. The `val` form is documented for authors who prefer it.
Consequences: private and protected members become invocable only through this opt-in, which the specification records per member as its visibility. The bytecode makes the private members the accessor uses public under mangled names, as for any companion access in Scala; Java code could call them. Zinc does not recompile the generated class when only a private member changes; the layout check covers that (scenario to be added to 14.3). Rejected: a macro annotation (experimental in Scala 3.9.0; its member is missing from TASTy, so the second pass cannot name it) and the reflective route (ADR-026).

**ADR-028 — One ABI version per generator release; the SPI shape is frozen.** *Accepted (2026-12-02), decided by the project owner on Q-23 and Q-28. Status: implemented in phase 1's second round; the ABI compatibility run shows the runtime rejecting an ABI 2 module of an earlier build, and an earlier runtime rejecting the ABI 3 modules (E-34). Phase 2 kept the SPI shape and ABI 3, with additive changes to the specification model and the public API only (10.1, E-40).*
Context: phase 1 made the version a module declares depend on what its generated code contains: 2, 3 with a private accessor, 4 with a by-name case; the runtime accepted 2 to 4 (E-31, E-34). The reports recommended keeping that rule; the SPI finalisation recommended freezing the SPI shape (E-29). Nothing is published yet.
Decision: the generated-code ABI has one version per generator release, not per module content. Every module that the current generator writes declares one version, ABI 3 when this was decided and ABI 4 since the generated proxies (below), and the runtime accepts exactly that version until 1.0. The SPI shape of 10.1 is frozen: from now on it changes only additively, by members with defaults that older generated code need not override; a change to the dispatch contract needs a new ABI version, also before 1.0.
Consequences: a runtime and the modules of one generator release match or are rejected at start-up with the ABI message (5.4); the content-dependent versions 2 and 4 of E-31 and E-34 and the runtime range 2 to 4 are replaced; an ABI 2 module of an earlier build is rejected. Format extensions stay `x` records within format 2 (10.9).
Revisit at 1.0, when published JARs make a range of accepted versions necessary (R9).
Status (revision 11): the generated proxies changed the dispatch contract at the proxy boundary, so the current generator writes ABI 4 and the runtime accepts exactly 4 (decision D5, ADR-029); `spi.Abi.Version` is 4, and the ABI compatibility run shows this build and the last ABI 3 build (`607d1e6`) rejecting each other's modules (E-50). Phase 4's type document is an additive member of `MetadataModule` under ABI 4 (10.1, E-51).

**ADR-029 — Generated proxies for traits and classes on every platform.** *Accepted (2026-12-03), decided by the project owner; supersedes ADR-023. Built and verified on Windows on the JVM, in a native image, on Scala.js and on Scala Native (E-50); in CI on Linux and Windows, green (E-52).*
Context: ADR-023 allowed only JDK interface proxies. They exist on the JVM and in a native image only, require a trait for every contextual or intercepted bean, cannot intercept self-invocation, wrap undeclared checked exceptions, and need key tables from `java.lang.reflect.Method` to dispatcher index, value-class conversion at the boundary and a native-image registration per shape (E-45). The owner decided on 2026-12-03: "Ja, Klassen-Proxies! damit wir auf jeder Plattform den gleichen Mechanismus haben." Milestone 1 of that work settled what a generated Scala class can do (E-50, milestone 1, on all four platforms): every subclass runs the superclass's primary constructor and class body, so a delegating proxy of the idiomatic constructor-injected class can only be built with placeholder arguments, which either throws or silently corrupts state (S1), and an author's proxy constructor (S2) or companion opt-in (S3) only moves the failure to stand-in values. A `val` cannot be delegated per call by Scala source. The owner decided D1 to D5 as recommended ("Ja, wie empfohlen").
Decision: the generator writes proxies as Scala source, one class per proxy shape and per intercepted class, into the module's `Proxies.scala`, with a `spi.ProxyModule` that creates them and that `MetadataModule.proxies` returns (11.3).
(D1) **Interception: the proxy is the instance (S4).** For every class the framework constructs and that can be extended, a generated subclass `Intercepted$<n>` is constructed once with the class's own primary-constructor arguments; its overrides run the interceptor chain and end in `super`. Its handle is a body `val`, so calls made by the class's own constructor are not intercepted. Self-invocation is intercepted; `InvocationContext.proceedToTarget()` lets a framework suppress it with its own state (CDI's RR-27). Reflection keeps no thread state. Instances made elsewhere, and final classes and case classes behind traits, use a delegating proxy with a fixed target.
(D2) **Client proxies of classes: verified inert construction (S5).** A delegating class proxy is generated only when a build-time check of the class's TASTy proves that constructing it with placeholders only stores them, and every member a caller can reach is a delegable `def`; otherwise an info (R138) names the reason, and the bean needs a trait. The trait route stays.
(D3) **A reachable `val` blocks a delegating proxy.** A `val`, `lazy val` or concrete `var` makes a trait not proxyable (R131) and a class ineligible for S5; the diagnostic says to declare it as `def`. Abstract `var` pairs and parameterless `def`s stay `Property` members. S4 does not intercept `val` reads.
(D4) **A syntactic inertness rule with a fixed allowlist**, for S5 classes and for the initialisers of proxied traits: literals, constructor parameters and allocations of empty standard collections, atomics and locks; ancestors without TASTy other than `Object` count as not inert. No author's assertion, because an assertion is S2 again.
(D5) **ABI 4** (ADR-028).
Excluded, as before: run-time bytecode generation, Byte Buddy, CGLIB, Javassist, GraalVM's run-time class loading, `sun.misc.Unsafe`; and now also `java.lang.reflect.Proxy` and every other `java.lang.reflect` reference outside compile-time-only code (ADR-007). Rejected: unchecked placeholders (S1, S2, S3: shown to fail or corrupt state silently, E-50); proxies generated as Java source (JVM and native image only, against "the same mechanism on every platform", and relying on Scala's trait encoding); bytecode or IR generation at build time (per platform, and outside ADR-003); the `StableRealizable` macro for delegating `val`s (a flag `-Xcheck-macros` rejects as invalid); a compiler plugin that adds a body-skipping constructor to user classes (it changes the user's classes, which Reflection has never done); keeping JDK proxies beside generated ones (two mechanisms, the second JVM-only).
Consequences, positive: one mechanism on four platforms, without `java.lang.reflect`, key tables, value-class conversion, reachability metadata or a service file; classes without traits can be intercepted (S4) and, where inert, client-proxied (S5); checked exceptions propagate unchanged and R16 is retired; faster and smaller than the JDK proxies but for three interceptors in a native image (11.8); trait proxies of a value-class result under a generic member's erasure, not proxyable in phase 5, are proxyable.
Consequences, negative: generated proxy classes cost class files (8.7 KB per shape against 5.8 KB, 15.1 KB per open class with three forms, 11.8); trait initialisers run when a trait proxy is created and must be inert; `val` members cannot be delegated per call, so the phase-5 fixture's `val`s became `def`s; `getClass` of a proxy is the generated class; a class whose body uses its dependencies, the idiomatic constructor-injected class, is a client-proxy target only through a trait, which CDI's RR-26 records as "letter not attainable, intent met"; the soundness of the inertness rule is reasoned, not proven (11.10).
Revisit if the inertness rule is shown unsound, or if a later Scala offers a contract for constructing a subclass without running the superclass's body.

---

## 16. Technical risks and limitations

### 16.1 Risks

| # | Risk | Likelihood | Impact | Mitigation | Checked in |
|---|---|---|---|---|---|
| R1 | Build time: the second compilation pass and whole-module extraction make builds of large modules slow | Reduced by ABI 2: within the budget as decided on Q-22, a clean build costs about 1.6 times plain compilation, an edit of one class 2.3 s at 1,112 classes since phase 3 removed the synchronous store of the generated sources (14.4; E-24, E-34, E-42). On Windows with on-access scanning the first read of the generated sources costs about 7 s of a clean build of that module, whichever task reads first (12.1) | Medium | Generated sources stored as one archive (12.1, done); no partial extraction in 1.0 (decided on Q-13), revisited when a measured module approaches the edit budget; a parallel first read (Q-39); fewer typed expressions per dispatch case; scope narrowing (9.1) | Every phase report |
| R2 | Real-world signatures fall outside the renderable subset, leaving many members non-invocable | Medium. Corpus run over scala-library, scala3-compiler and scalatest-core: 4,710 classes described, generated code compiles; per library 140 to 432 members outside the subset, 57 to 101 inline methods, 5 to 135 generic members of undescribed ancestors (E-34) | Medium | Validation before emission, per-member fallback with a recorded reason, report; the corpus run in CI (E-34); widen the subset by evidence: phase 4 milestones 1 to 4 widened the type model, not the renderer; F-bounds, higher-kinded members, opaque-type parameters (RR-20) and top-level definitions are milestone 6, in 6a-T before the freeze (P7 of phase 4, decided 2026-12-03; E-51) | 6a-T |
| R3 | sbt 2 behaviour: the action cache makes a stale output persistent and, with a remote cache, shared, and replays cached compile failures; a cached task ignores values its body captures; bare settings apply to every subproject; Windows JAR locking costs seconds per command; only `clean` invalidates a scope; sbt does not fail a command for a failed triggered task, which is why `compile` runs the pass itself since the follow-up of phase 3 (12.1). `exportJars := false`, publishing, a second cache store and BSP are tested since phase 3 (E-42); the gRPC remote store is not | Medium | Medium | Scenario tests that compare incremental with clean builds; `Def.uncached` where a task is set from parameters; scripted tests of every build mode (14.1); upstream reports | Every phase |
| R4 | TASTy Inspector limits: one failing class stops the whole module; memory and speed on very large modules | Low for the first: a class whose extraction fails is reported (R111) and left out, and if the inspector fails for the module, the unreadable files are found by bisection **[V]** (E-34). Medium for memory and speed | Medium | Error isolation per class (built); tasty-query seam | Phase 6 |
| R6 | Strategic direction of GraalVM Native Image | Medium | Medium | Architecture independent of it; HotSpot with AOT cache tested as second closed-world target (13.6) | Ongoing |
| R7 | Executable size with scope `All`: every described class and member becomes reachable | The metadata is within its budget at the end of phase 1b: 385 bytes per described member on the synthetic module (387 in the worst case) and 408 on the realistic module, against 450 (14.4, E-37). The total growth is larger and has no budget (decision on Q-34): 12.0 KB per synthetic class and 26.3 KB per realistic class, two thirds to three quarters of it application code the dispatchers make reachable, which depends on the application. Runtime code is paid per class: a collection type the runtime instantiated on a metadata path cost about 1.2 KB per class (E-37), `newArray` for every class broke the earlier per-class budget (E-34), and phase 4's type algebra, with `indices`, `distinct`, `Seq(...)` and `lift`, cost 46 bytes per synthetic member, 450.4 bytes of metadata alone against the budget of 450, until a build-report diff found it and loops replaced them (E-51) | Medium to high | Measure each change to runtime or generated code against a snapshot of `master`, on both measuring modules, against the per-member budget (14.4); no new collection types in runtime code that metadata reaches; `newArray` only where needed (7.2); the application share is the scope decision of Q-2 in phase 6, measured on the realistic module; `Annotated` scope | Every phase report, phase 6 |
| R8 | Zinc misses a change across the two configurations and generated bytecode goes stale, or a generated form makes an incremental build differ from a clean one | Low with the amended wiring; the first wiring failed exactly this way (E-20), and a generated form with a block-local value did the second (s5a, E-29) | High | Class directory with attached analysis (12.1); generated forms that do not widen paths (4.4); scenarios 5 and 6 of 14.3, in CI since phase 1 (`scenarios`, E-36); fallback: embed erased signatures in generated text | Every phase |
| R9 | ABI evolution breaks published JARs that contain old generated code | Low before 1.0: nothing is published, and ADR-028 makes runtime and modules of one generator release match exactly. Medium from 1.0 on | Medium | ADR-028: one version per release, frozen SPI shape, additive changes only; format version and extension records in the encoded text; the ABI compatibility script against archived generated JARs (E-34); a range of accepted versions at 1.0 | Phase 6 |
| R10 | Language evolution: new type forms, capture checking, new TASTy versions | Medium | Low to medium | `Unsupported` node, CI on Scala Next, stable APIs only | Ongoing |
| R12 | IDE workflows bypass generation | Medium | Low | Documentation; through BSP a compile runs the generator and no generated code is indexed (12.4, E-42); a failed lookup on an empty registry says that no metadata module was found and names the plugin, built and in CI (9.4, E-42); a stale private accessor fails with the layout message (10.6); IDEs themselves untested (A-11) | Phase 6 |
| R13 | A generator defect surfaces as a compile error in generated code. It happened twice in AP0, in edge cases only (E-21); the first corpus run over three large libraries left 520 compile errors, all fixed, and the final run found three more defects, also fixed (E-34). | Medium | Medium | Edge-case corpus in the generator tests; the corpus run in CI; validation before emitting; the codec's round trip before writing (10.9); wrapping such errors with the diagnostic code, the affected class and the exclusion hint | Ongoing |
| R14 | The trait requirement for contextual beans is felt as a burden, compared with Jakarta CDI where classes suffice | Low since ABI 4: intercepted beans need no trait (S4), and client proxies of normal scopes take a class whenever S5's build-time inertness check accepts it; a trait stays necessary only for a class with a `val`, `lazy val` or concrete `var`, or with a constructor that is not inert (11.4, D3, D4; E-50). Was High with JDK proxies (ADR-023, superseded) | Medium | Diagnostics R130 to R133 naming the bean and the request, R130 only when a class gets no proxy at all (12.5); R138 and R139 as infos for classes without a trait shape (decision (1a) of 2026-12-03); the allowlist of D4 widened by evidence; documentation | Downstream; 6a-P |
| R15 | Proxies differ semantically from Jakarta interceptors: self-invocation, class-only methods | Low since ABI 4: S4 intercepts self-invocation and methods declared only in the class, as Weld's subclasses do; delegating proxies (trait proxies, S5) do not, by design (11.5; E-50). Was Certain with JDK proxies (E-22) | Medium | S4 for interception; R133 for interceptor annotations on members no proxy can intercept (built, E-45); `proceedToTarget` for RR-27; CDI's RR-19 (a build-time report of self-invocations on delegating proxies) in 6a-P (11.9) | Downstream; 6a-P |
| R17 | The order of a member list differs between the generator and the generated proxy for a signature form outside the tested corpus | Low: since ABI 4 the generator writes the member list (`x t`) and the proxy class from one model, and no JVM key is derived any more; the key-derivation risk of phase 5 (`Array[V]` of a value class, E-45) went with the key tables (E-50) | Medium | The phase-5 suite over every proxyable trait of the fixture corpus on the JVM, in a native image, on Scala.js and on Scala Native; the corpus run | Every phase |
| R19 | Per-call cost of proxies and first-use cost per shape | Low; measured (11.8): S4 at or below the 14.4 baseline; three interceptors 22 to 24 ns on C2 and 200 to 208 bytes per call; in a native image three interceptors 1.7 ns more than phase 5's (E-50) | Low | Profiling of the native three-interceptor path and of the first call on HotSpot in 6b (decision (4) of 2026-12-03); a context form that C2 can scalar-replace through a recursive chain (decision 8(b) of phase 5) | 6b |
| R20 | Stale TASTy after a change to an annotation class: Zinc does not recompile the classes that use the annotation. The generator then reports the stale class (R111) and leaves it out; variants in which it would read stale arguments silently are plausible and untested. | Certain for the tested case (E-21, E-31, E-34, E-42) | Medium | Defined behaviour since phase 3: R111 for every unreadable file with the repair, nothing stale described, `clean` repairs (14.3, scenario 9; E-42). **[D]** An unreadable TASTy file in the module's own class directory is an error of the generator task by default, which stops the build, so that `package`, `run`, `test` and downstream builds do not run with a registry that lacks classes; R111 stays a warning for library classes; the generator still describes the rest (R4) (decision on Q-17; built in the follow-up of phase 3, E-42). Not possible: automatic recompilation from a plugin, because sbt 2 restores the stale output from its action cache until `clean`; degradation per annotation, because the inspector rejects the whole file and every file that refers to its classes (E-42). An upstream report to Zinc is the owner's to file | Done in the follow-up of phase 3; the upstream report open |
| R21 | What was verified on Windows does not hold on Linux | Low for what CI covers: every check and scenario of phases 1 to 3, the ABI compatibility run, the 10,000-class module, the corpus run, the scripted tests and the link check pass on Linux, and generated sources and resources are identical on both systems (E-36, E-38, E-41, E-43, E-44); since phase 5 the proxy checks, AP0-P's among them, as well (E-46). Not run on Linux: the measurements, the spikes, the generated proxies' and phase 4's measurements; their checks pass in CI on Linux since E-52 (14.2). Second-pass class files differ in 16 cases, not investigated (14.2) | Medium | Repeat the measurements in CI or on a quiet Linux machine; AP0-P's checks are in CI since phase 5 (E-46) | Phase 6 |
| R22 | Encoded specifications are not checked by the compiler; a codec defect would yield wrong metadata | Low: every build decodes every text again and compares it with the model; an end record with a checksum rejects damaged text; the codec suite covers every record and every single-character change (10.9; E-24) | High | One shared codec for writing and reading; round trip before writing; golden files of the decoded form; the conformance suite and registry dumps | Phase 1 |
| R23 | Annotations copied from an ancestor without a descriptor (8.7) go stale, the cross-module form of R20 | Low within an sbt build with the plugin: the dependent module's generator runs again on every upstream change (E-31). Residual: the run-time class path holds another version of the ancestor than the one the module was generated against (dependency eviction), or a build skips the generator (R12); the run time cannot detect it | Medium | A hash of each ancestor's copied annotations in the build manifest, compared by downstream generators (decided on Q-24): built, warning R120 with both hashes, an error with `reflectionStrict` (8.7; E-42). A downstream module whose generator does not run does not compare **[A]** | Done in phase 3 |
| R24 | Semantics on Scala.js and Scala Native differ where the platform cannot express a check: numeric arguments, unchecked casts in `fullLinkJS`, array element types, class names in messages (13.7) | Certain **[V]** (E-26, E-48) | Low to medium | Written down in 13.7; validation complete before every dispatch (13.1 rule 10); conformance lines that avoid platform-dependent text, and the seven that print it pinned per platform, a pin that does not occur failing the run (14.1, E-48) | Every Scala.js run of `jsConformance`; after 1.0 for Scala Native (N6) |
| R25 | A JVM-only API enters the shared core unnoticed and closes the door to Scala.js and Scala Native (N6): compile-only checks cannot find it | Medium | Medium | Discovery seam (9.3); a link check per platform, built in phase 3 (decided on Q-29), extended in phase 5 to keep the proxy runtime off both (E-42, E-45) and since ABI 4 to require that no JDK proxy reference and no native-image metadata is present (E-50); conformance tests on Node.js with the Scala.js core, the phase-5 and phase-4 suites included, and the phase-5 suite on Scala Native (E-50, E-51). Phase 5 had kept proxy call sites in a JVM-only SPI class (10.1); since ABI 4 proxies are shared code. The phase-5 suite on Node.js found the one JVM-only type the link check missed, `TrieMap` (13.7) | Every phase; the Scala.js core (18) |
| R26 | The inertness rule of S5 (11.4, D2, D4) is unsound for a class it accepts: a constructor or initialiser that the check reads as inert has an effect, which then runs once more for the placeholder instance of every delegating class proxy | Low: the check accepts only constructors whose initialisers are literals, parameters, `null` and the allowlist of D4 (empty Java and Scala collections, atomics, locks, `TrieMap`, `Nil`, `None`), and a `val`, `lazy val` or concrete `var` blocks S5 (D3) **[V]** for the fixture corpus (E-50). Untested against real CDI beans **[A]** | Medium: a duplicated side effect per proxy | The rule stays conservative: a member outside it blocks S5 with a reason (11.4); widening the allowlist only with a test per entry; the trait form remains available; CDI's beans through 6a-P | 6a-P; Downstream |

Retired: R5 (front-end gaps for Java annotations; ADR-022); R11 (generated proxy classes; retired with ADR-023, which ADR-029 supersedes: the generated proxy classes are built, their remaining risk is R26); R16 (undeclared checked exceptions arrive as `UndeclaredThrowableException`; gone with the JDK proxies, a generated override rethrows them unchanged, E-50); R18 (a GraalVM release changes how proxies are registered; nothing is registered since ABI 4, E-50).

### 16.2 Verified capabilities

All on Windows 11 with Scala 3.9.0, JDK 25.0.4.1 and Oracle GraalVM 25.3.4.1, except where the evidence is a CI run (E-32, E-33, E-35, E-36, E-38, and later E-41 to E-52 where cited), which also ran on Linux, or where a row names Scala 3.10.1.

| Statement | Evidence |
|---|---|
| TASTy Inspector reads a compiled module after compilation through a non-experimental API | E-1, E-9 |
| Local classes can be skipped; synthetic companions are identifiable | E-1, E-21 |
| Annotation types and arguments are available for classes and constructor parameters | E-2 |
| Constructor-parameter annotations sit on the parameter symbol, not on the field | E-2 |
| Default parameters are detectable; omitted annotation arguments appear as default-getter calls | E-2, E-21 |
| Generic types keep their full structure; union types are represented | E-3 |
| The compiler resolves `UserRepository` to `Repository[User]` | E-3 |
| Java classes and their meta-annotations can be loaded by name | E-4 |
| Java annotation defaults and parameter annotations are not available from the compiler | E-4, E-8 |
| Source positions are available for diagnostics | E-5 |
| Aliases such as `String` must be dealiased explicitly | E-6 |
| `Symbol.newClass` and `ClassDef.apply` are not experimental in Scala 3.9.0 | E-10 |
| The generator reproduces a hand-written metadata oracle byte for byte; ten conformance checks pass on the JVM and in a native image with identical output | E-19, E-21 |
| `ServiceLoader` finds generated Scala modules in a native image under exact reachability metadata, without metadata files (former A-1) | E-15, E-19, E-21 |
| Generated Scala code (switch dispatch, class literals, typed array literals) behaves identically on JVM and native image (former A-2) | E-21 |
| A hidden sbt configuration with a cached generator task integrates with sbt 2.1 packaging and classpaths (former A-3) | E-20, E-21 |
| With the base configuration's analysis attached, Zinc recompiles generated code whose bytecode must change although its text did not; without it, it does not (former A-4) | E-20, E-21 |
| Whole-module extraction costs about 2.9 ms per class (former A-5) | E-21 |
| A generator compiled against Scala 3.9.0 runs on the 3.10.1 inspector, and the matching inspector is required (former A-6, for the spike's generator) | E-20 |
| A no-op build runs neither generator nor compiler; regeneration after `clean` is byte-identical | E-20, E-21 |
| Neither framework nor generated code accesses anything reflectively: bytecode scan and agent trace | E-19, E-21, E-22 |
| Registry bootstrap and first descriptor take about 1.5 ms in a native image, also with 1,112 classes | E-21 |
| JDK proxies combined with the real dispatcher and runtime pass eleven checks on JVM and native image with identical output (JDK proxies; historical since ADR-029) | E-18, E-22 |
| JVM keys derived from TASTy signatures match `Class.getMethods()` for every tested member form (former A-13) (JDK proxies; historical since ADR-029) | E-22 |
| Constant-array proxy call sites are recognised inside a generated switch, also with 100 shapes; the JSON registration works on its own (former A-14) (JDK proxies; historical since ADR-029) | E-22 |
| `proceed` can be called from another thread (former A-15) | E-22 |
| Undeclared checked exceptions are wrapped in `UndeclaredThrowableException`; `@throws` prevents it (JDK proxies; historical since ADR-029) | E-18, E-22 |
| `InvocationHandler.invokeDefault` fails in a native image under every registration tried (JDK proxies; historical since ADR-029) | E-22 |
| Encoded specifications (ABI 2) describe exactly what generated code described in ABI 1: registry dumps identical on the JVM and in a native image | E-24 |
| The codec rejects truncated, partly lost, duplicated, reordered and altered text before decoding; the generator proves the round trip for every class on every build | E-24 |
| A class with 1,000 members and a module with 10,000 classes build and run on the JVM with range-split dispatch | E-24 |
| The AP0 checks pass on Linux and Windows in CI; generated sources and decoded models of the fixture are byte-identical on both (former A-16, in part) | E-32 |
| On Linux, private access and effective annotations pass on the JVM and in a native image, and an annotation change in another module is visible after an incremental build | E-33 |
| The incremental scenarios of private access and of annotations across modules pass in CI on Linux and Windows, with one sbt process per call | E-35 |
| Defaults (also depending on earlier clauses), copy-based update, array creation, by-name parameters and enum cases dispatch without a lambda or reflection, on the JVM and in a native image | E-34 |
| Inherited members resolve at run time with substituted types, and members of undescribed ancestors are flattened by the generator | E-34 |
| Registry queries are deterministic; 32 threads at first access see one registry and one descriptor per class | E-34 |
| A class the inspector cannot read is reported and left out; the rest of the module is described | E-34 |
| The generator describes scala-library, scala3-compiler and scalatest-core as adopted types, and the generated code compiles | E-34 |
| The descriptor layer allocates nothing of its own per call, under the Graal JIT and C2 | E-34 |
| Every check and scenario of phase 1, the ABI compatibility run, the 10,000-class module and the corpus run pass in CI on Linux and Windows (Linux only for the last two) | E-36 |
| Dispatch on `AnyRef` without bridges is binary compatible with generated code of the generic form, in both directions | E-29 |
| A call through the public API costs at most 7.5 ns above the dispatcher on HotSpot and 5.2 ns in a native image, and the descriptor layer allocates nothing | E-29 |
| Through the public API generated dispatchers are 2.3 to 3.0 times as fast as cached Java reflection on HotSpot and 1.8 to 2.0 times in a native image | E-27, E-29 |
| Method handles are not an execution path in a native image: 379 to 2,025 ns per call for a cached generic handle | E-25 |
| ABI 2's generated code compiles, links and runs unchanged on Scala.js and Scala Native; the AP0 conformance main passes there with a discovery seam | E-26 |
| One generator, on the JVM, writes identical metadata for the JVM, Scala.js and Scala Native compilations of a module | E-26 |
| Private and protected members are reached without reflection through a macro expanded in the companion, on the JVM, in a native image, on Scala.js and on Scala Native (former Q-10) | E-30, E-31 |
| A stale pair of generated class and private accessor fails with the layout message at compile time and at run time | E-30, E-31 |
| Effective annotations across classes, traits, override chains and parameters give identical results on the JVM and in a native image | E-23, E-31 |
| A change to annotations on an ancestor in another module is visible after an incremental build (former Q-20) | E-31 |
| `fields`, `sealedChildren`, `TraitDescriptor`, `Property.constructorParameter` and `typed[W]` give identical results on the JVM and in a native image, over the fixture, the synthetic and the realistic module | E-37 |
| The generator, compiled against Scala 3.9, runs on the inspector and compiler of Scala 3.10.1 and extracts exactly what it extracts on 3.9.0: the golden output is byte-identical, and the static checks pass on the JVM and in a native image (on Windows) | E-37 |
| The metadata alone costs about 400 bytes of native executable per described member, on a synthetic and on a realistic module | E-37 |
| Every check of phase 1b and the realistic module's registry dump pass in CI on Linux and Windows (the dump on Linux), and the static checks pass with Scala 3.10.1 in CI on Linux | E-38 |
| Annotation sites, targets, every argument form of 8.6 with structural value and typed instance, known defaults, nested, repeated and meta-annotations, annotations of type parameters and `metaAnnotatedWith` give identical results on the JVM and in a native image, with Scala 3.9.0 and 3.10.1 | E-40 |
| Scala's target meta-annotations are recoverable from TASTy (former A-8) | E-40 |
| A malformed `@reflect` annotation class, or an argument outside the subset of a `@reflect` annotation, fails the build with positioned errors and no generated source | E-40 |
| Java classes, interfaces, enums and records are described and invocable from their class files through the TASTy inspector's class-file reader: constructors, methods, bean properties, record components, fields and static members, on the JVM and in a native image | E-40 |
| The phase-2 extension records leave the generated-code SPI, the ABI (3) and the format version (2) unchanged, and a reader without them reads the model of before | E-40 |
| Every check and scenario of phases 1, 1b and 2, the corpus run and the realistic module pass in CI on Linux and Windows (the last two on Linux), and the static and phase-2 checks with Scala 3.10.1 on Linux, with the constructor rule of 8.2 | E-41 |
| The plugin as a published module: an external build with one `addSbtPlugin` line and `enablePlugins` finds its module through `ServiceLoader` and operates through generated code; eight scripted tests | E-42 |
| Generated output stored as one archive keeps sbt 2's cache-restore behaviour: restores of earlier states equal clean builds, a second store restores everything into an empty build | E-42 |
| `exportJars := false`, `publishLocal`, `publish` to a Maven repository and a second disk cache store work with the wiring of 12.1 (former A-18) | E-42 |
| sbt's BSP server shows no build target for the hidden configurations and no generated source, and its compile runs the generator and the second pass | E-42 |
| Build manifests replace the `$$Reflection` probe; hashes of copied annotations detect another version of an ancestor (R120) | E-42 |
| A generated module list links and runs on Scala.js and Scala Native: 164 lines identical on the JVM, Node.js and natively | E-42 |
| Every scenario of 14.3 passes, scenario 4 across modules included, and scenario 9 as defined | E-42 |
| A three-level build and adopted dependency classes work on the JVM; the `Annotated` scope describes exactly its roots and the classes their signatures reach | E-42 |
| An unreadable TASTy file of the module's own class directory fails `compile` with R111 errors, after the generator has described the rest; the `$$Reflection` TASTy files stay out of the JAR | E-42 |
| The run-time duplicate rules of 9.6, on the JVM and in a native image: owning over adopted, adopted descriptors with equal fingerprints shared, different ones warned or, in strict mode, rejected | E-42 |
| Generated sources and resources are identical on Linux and Windows; every job and step of phase 3 and its follow-up passes on Linux and Windows | E-43, E-44 |
| AP0-P's checks pass with generated key tables, call sites and `reachability-metadata.json` on ABI 3, with four new checks: 14 of 14 on the JVM and in a native image with identical lines (JDK proxies; historical since ADR-029) | E-45 |
| Each of the two registrations of a shape works alone in a native image built with exact reachability metadata, and an image with neither fails (JDK proxies; historical since ADR-029) | E-45 |
| The generated key tables match `Class.getMethods()` for every trait and Java interface of the fixture corpus, and every method of the registered proxy classes resolves (JDK proxies; historical since ADR-029) | E-45 |
| Shapes combining traits of two modules and shapes declared with `reflectionProxyShapes` work in a native image of the assembled application | E-45 |
| Java interfaces work as members of proxy shapes (former A-19) | E-45 |
| The proxy runtime and its call sites stay off Scala.js and Scala Native; the link check passes with a proxied trait (JDK proxies; historical since ADR-029) | E-45 |
| Modules generated before and after phase 5 run on the runtime of either side, without proxy data where one side lacks it | E-45 |
| The proxy diagnostics, the key tables and the proxy conformance in native images pass in CI on Linux and Windows and with Scala 3.10.1 (the key tables historical since ADR-029) | E-46 |
| Shapes requested by a member's result type (`@proxiedResult`) and by a parameter's type (`@proxiedParameter`), and requests that are all optional, on the JVM and in native images; a value-class result under a shared generic key cannot be told apart at the proxy boundary | E-45, E-47 |
| The core runs on Scala.js: seven conformance suites, linked with `fastLinkJS` and with `fullLinkJS`, print the JVM's lines on Node.js but for seven pinned lines, and every registry dump is identical; the plugin builds Scala.js projects, the sample `samples/hello-js` and the scripted test `reflection/scalajs` included, in CI on Linux as well | E-48, E-49 |
| Constant types of every kind stay distinct on Scala.js (former A-20) | E-48 |
| Members whose type is a property container of the application, `val name: Property[String]` and its variants, are described like any other on the JVM and on Scala.js | E-48 |
| A `@static` field is unreadable from outside its class on Scala.js because of Scala 3's Scala.js back end, with Scala 3.9.0 and 3.10.1 | E-48 |
| Proxies generated at build time for traits (`Proxy$<n>`), for open classes as subclasses (S4, `Intercepted$<n>`) and as delegating proxies (S5), with no JDK proxy, no key table and no reachability metadata: the phase-5 suite passes, 20 of 20, on the JVM and in a native image built without any metadata, with identical lines | E-50 |
| S4 intercepts self-invocation and methods declared only in the class; `proceedToTarget` reaches the target without the remaining chain; checked exceptions propagate unchanged | E-50 |
| The same generated proxies run on Scala.js and on Scala Native: the phase-5 suite on Node.js (`fastLinkJS`, `fullLinkJS`) and natively passes 19 checks, check 12 skipped because neither platform compiles Java sources, and differs from the JVM only in declared lines (checks 09 and 12, the result line, and check 03 on Scala.js for want of threads); its registry dump of 1,516 lines is identical on Node.js | E-50 |
| Generated modules of ABI 3 and ABI 4 reject each other's runtime with the ABI message, in both directions | E-50 |
| Trait proxies are 20 to 30 % faster per call than phase 5's JDK proxies on the Graal JIT, S4 at or below the cost of a JDK proxy with `Method.invoke`; a program without proxies pays nothing measurable | E-50 |
| The conformance algebra agrees with the compiler's subtype check on 52,900 ordered type pairs: no `Yes` or `No` disagrees, `Unknown` 3.6 % with every corpus class's type information; identical on the JVM and on Node.js | E-51 |
| `TypeToken[T]` equals the generator's `Type` for all 16 forms of 6.3, `Lambda` and `Annotated` included, on the JVM, in a native image and on Node.js | E-51 |
| `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates` and `unify` answer over the type document, with `Unknown` and `Undecided` reported instead of guessed; signature skeletons turn the `Unknown` of library classes into answers | E-51 |
| The generated proxies and phase 4 pass every CI step on Linux and Windows: the proxy conformance in a native image without reachability metadata, the phase-5 suite on Scala.js and Scala Native, the phase-4 checks and oracle, the ABI run against ABI 3, and the phase-5 checks with Scala 3.10.1 | E-52 |

### 16.3 Assumptions

| Id | Assumption | Verified in |
|---|---|---|
| A-6 | The real generator, which uses more of `Quotes` than the spike's, runs unchanged on the inspector of later Scala versions. *Holds for Scala 3.10.1 in the static checks, locally on Windows and in CI on Linux: the extraction is unchanged; the emitted code needed one change for 3.10.1's ASM (10.7) (E-37, E-38).* | Phase 1 (the incremental scenarios with Scala Next) |
| A-7 | The default-getter naming convention stays stable across Scala versions. *Holds for Scala 3.10.1: the golden output is byte-identical and the phase-1 checks, which fill defaults, pass, locally and in CI (E-37, E-38).* | Each Scala Next release (the `scala-next` job) |
| A-11 | IDE-native builders skip generation, while sbt shell and BSP run it; how IDEs present the hidden configurations. *Narrowed by phase 3: at the protocol level sbt's BSP server hides the configurations and the generated sources and runs the generator on compile (12.4, E-42); IntelliJ IDEA and Metals themselves untested.* | Phase 6 (documentation) |
| A-12 | The registry can be initialised at image build time | Phase 6 |
| A-16 | Everything verified on Windows holds on Linux. Verified in CI for every check and scenario of phases 1, 1b and 2, the ABI compatibility run, the 10,000-class module, the corpus run and the realistic module (E-32, E-35, E-36, E-38, E-41), and for phase 3 with its follow-up, every job, with generated sources and resources identical (E-43, E-44), and for phase 5, AP0-P's checks included (E-46); open for the measurements | Phase 6 (measurements) |
| A-22 | The companion of a class that derives `PrivateAccess` is initialised only on first access to the class's members, never at registry assembly (10.6, 13.1 rule 6); stated by E-31, not separately logged | Phase 1 |
| A-23 | Object initialisation and the registry behave under Scala Native's multithreading as on the JVM (9.7) | After 1.0 (N6) |

Resolved and moved to 16.2: A-1 to A-5, A-8 (E-40), A-13 to A-15, A-18 (E-42; the gRPC remote store untested), A-19 (E-45; described Java interfaces, JDK interfaces open, Q-43), A-20 (E-48). A-17 (the encoded layout reaches the budgets of 14.4) is resolved by measurement: five budgets met, two missed (E-24, E-31), and all seven met after the decisions on Q-21 and Q-22 (14.4, E-34). A-21 (ABI 2 code written before E-31 runs on the later runtime) is verified for the runtime of E-34 by its ABI compatibility run, and made moot by ADR-028, under which the runtime accepts exactly ABI 3. Retired by ADR-022: A-9, A-10.

### 16.4 Open questions

| Id | Question | Needed by |
|---|---|---|
| Q-2 | Default discovery scope, given its effect on native executable size. At the end of phase 1b a described class costs 12.0 KB of native executable on the synthetic module and 26.3 KB on the realistic module, 7.8 and 19.6 KB of it application code that the dispatchers make reachable (14.4, E-37). The native budget covers only the metadata; the application share is left to this decision (decision on Q-34), measured on the realistic module of phase 1b, which has the annotated overrides and `derives PrivateAccess` that E-31 asked for | 6b, from its measurements (18) |
| Q-6 | Whether downstream frameworks need a build-time extension point in the generator | Phase 3; not taken up there, still open; 6c at the latest, as part of the framework-author guide |
| Q-36 | `ClassKind.JavaAnnotation`, which is never produced because Java annotation interfaces are not described (7.2; E-40, D13). The report proposes to remove the case or to state that it is unused | 6c (API freeze) |
| Q-37 | Deprecation warnings in generated code: generated code that names a deprecated class or member compiles with deprecation warnings, noise in a user's build. The report names `@nowarn("cat=deprecation")` on generated classes, at the cost of an annotation in each generated TASTy file, not in the class file (E-40, open issue 4) | Phase 3; not taken up there, still open; 6c |
| Q-38 | Whether R115 applies only to annotation classes, those that extend `scala.annotation.Annotation`, so that `@reflect` on any other class makes it a discovery root of the `Annotated` scope (9.1). Built so in the merge of phases 2 and 3, reading 8.2 and 9.1 together; the report asks the owner to confirm (E-42) | Now |
| Q-39 | A parallel first read of the generated sources before sbt stamps them: on Windows with on-access scanning it took 2.9 s instead of 7.3 s for the synthetic module's 1,014 new files, so about 4 s of a clean build; a measure against a property of the machine, not of sbt (12.1; E-42) | 6b |
| Q-41 | Whether "one line of configuration" (19) asks for a second AutoPlugin with an `allRequirements` trigger for single-project builds; the plugin needs `addSbtPlugin` and `enablePlugins`, because a triggered plugin would describe every project of a build (12.2; E-42) | 6c |
| Q-42 | Whether the registry's diagnostics, such as the `RegistryConflict` warning of 9.6, should be exposed through the API; the runtime has no logger and writes the warning to standard error (9.6; E-42, section 16) | 6c |
| Q-43 | Whether the generator may describe JDK interfaces, such as `java.sql.Connection`, from their class files, so that they can be members of proxy shapes (CDI's RR-15). Since ABI 4 a shape needs a member list (`x t`) and a generated override per member, written from described members, and JDK classes have no TASTy (11.3, 11.4, 11.9; E-45, E-50). A Java interface in a shape works on the JVM and in a native image only (13.7) | 6a-P, with RR-15 |

Closed: Q-4 and Q-9 by ADR-022; Q-5, Q-11, Q-12 and Q-15 by ADR-023 (superseded by ADR-029 on 2026-12-03; the questions stay closed, section 11 answers them for generated proxies); Q-16 by AP0-P (11.5); Q-10 by ADR-027; Q-19 (version control and CI) by the repository on GitHub and its CI workflow on Linux and Windows (E-32); Q-20 (does a dependent module follow an annotation change on an ancestor in another module) by E-31: yes, because the generator's cache key covers the dependency classpath (8.7, 12.1), with the residual case moved to Q-24.

Decided by the project owner on 2026-12-02, on the proposals of the reports (`docs/architecture-0.9-decisions.md`), Q-1 and Q-35 the same day (`docs/rename-q1.md`), and Q-3, Q-13, Q-17 and Q-18 on the proposals of the phase-3 report (`docs/phase3/report.md`, section 10; E-42):

| Id | Question | Decision | Where |
|---|---|---|---|
| Q-1 | Group id, root package and artifact names, placeholders since AP0 (`com.anjunar`, `anjunar.reflection`, `reflection-api`, …) | Organisation `com.anjunar` stays (the owner's other libraries use it); root package `com.anjunar.scalaee.reflection`, and sibling frameworks follow the scheme (`com.anjunar.scalaee.cdi`); artifacts `scala-ee-reflection-api`, `scala-ee-reflection-runtime`, `scala-ee-reflection-compiler`; the sbt plugin, when phase 3 extracts it, `sbt-scala-ee-reflection`. Applied before phases 2 to 5 by the rename of `docs/rename-q1.md`, with no change of behaviour; ABI stays 3; format headers `anjunar-spec 2` and `anjunar-index 2` unchanged **[V]** (E-39) | Header, 5.1 to 5.4, 9.2, 9.3, 10.1, 13.5 |
| Q-3 | Support for sbt 1.x | No sbt 1 support in 1.0. The generator's command line is the integration point for other build tools; a thin sbt 1 plugin comes only on demand | 5.5, 12.4 |
| Q-13 | Partial extraction limited to recompiled classes | No partial extraction in 1.0; revisit when a measured module's edit cycle approaches the budget, with the conditions of section 10.2 of the phase-3 report: the previous model kept next to the archive, re-extraction of the recompiled classes, their subclasses and the array element types they name, a full run whenever the dependency classpath or the selection changed or a TASTy file is unreadable, and acceptance only if 14.3 still gives incremental equal to clean | 12.3, R1 |
| Q-14 | Invocation budgets | Adopted as E-29 proposed them. The allocation budget is gated in every CI run by the allocation test of E-34; the time budgets are checked in each phase report until a quiet runner exists; no nightly job for now | 14.4 |
| Q-17 | Mitigation for R20 | An unreadable TASTy file in the module's own class directory is an error of the generator task by default, which stops the build; R111 stays a warning for library classes; the generator still describes the rest (R4); an upstream report to Zinc is the owner's to file. Built in the follow-up of phase 3, with the generator option `--own-unreadable` for the corpus run (E-42, section 16) | 12.3, 14.3, R20 |
| Q-18 | TASTy files of generated classes in the JAR | The `$$Reflection` TASTy files are left out of the JAR; `Module.tasty` stays. Built in the follow-up of phase 3: the synthetic module's JAR 37 % smaller (E-42, section 16) | 12.1 |
| Q-21 | Class-file budget | Re-based on 4.5 KB per generated class | 14.4 |
| Q-22 | How the clean-build budget is judged | On the generator's own time plus the second pass; storing the generated sources in sbt's action cache becomes a phase-3 goal, not part of the budget; reports give task time and own time separately | 12.1, 14.4 |
| Q-23 | Content-dependent ABI version | Against the report's recommendation: one ABI version per generator release; every module of the current generator declares ABI 3; the runtime accepts exactly 3 until 1.0. Since the generated proxies (D5, 2026-12-03) the version is 4, accepted exactly (E-50) | ADR-028, 5.4, 10.1 |
| Q-24 | Stale copies of annotations across versions (R23) | Build-manifest hashes of copied annotations, compared by downstream generators, in phase 3 | 8.7, 18 |
| Q-25 | The caller's argument array | Not copied; the rule is documented | 7.3, 10.3 |
| Q-26 | `Member.isAccessible` | Dropped | 7.3 |
| Q-27 | Setter override chains | Not followed for now; setters dropped from the property row of 8.7, to be revisited when a framework needs them | 8.7 |
| Q-28 | Freezing the SPI shape | Frozen now; only additive changes from here on; a change to the dispatch contract needs a new ABI version, also before 1.0 | ADR-028, 10.1 |
| Q-29 | Link check for Scala.js and Scala Native | Built with phase 3's plugin extraction | 13.7, 18 |
| Q-30 | `InaccessibleMemberException` | Removed from the error model of 7.5; phase 1b removes the class (it found none in the framework, only in the AP0-R spike, and pins the absence, E-37) | 7.5, 18 |
| Q-31 | Members of ancestors without descriptor | The flattening rule stays as built and is stated, with its limits (generic flattened members not invocable, defaults not filled, the conservative overload rule); phase 4 replaces the copies of large library ancestors by skeleton types, described once and resolved like described bases, after measuring on the corpus. Revised on 2026-12-03 (P3 of phase 4): the term is "library descriptor", and they come after 1.0 as an opt-in; flattening is final for 1.0 | 7.4, ADR-012, 18 |
| Q-32 | `newArray` across modules | Stays with the `@arrays` opt-in; a build setting comes only on demand, in phase 3 | 7.2, 9.1, 18 |
| Q-33 | Phases for what phase 1 left out | A short phase 1b before phase 2: `fields` and `Field`, `sealedChildren`, `TraitDescriptor`, `Property.constructorParameter`, `typed[W]`, the removal of the `InaccessibleMemberException` class; `metaAnnotatedWith` in phase 2; `typeInfo` and the conformance-based `subtypesOf` in phase 4 | 7.2, 9.4, 18, 19 |
| Q-34 | Native size budget | On the measurement of phase 1b (E-37): stated per described member on the metadata alone (the executable with metadata minus the executable with the application made reachable), at most 450 bytes per member, measured on the synthetic and on the realistic module in every phase report. The total growth per class and per member, the application share and the fixed share from the two-size fit are reported without a budget; there is no per-class native budget any more. The application share is left to the scope decision of Q-2 in phase 6, with the realistic module as its measurement | 14.4, R7, Q-2 |
| Q-35 | The class-file budget after the rename of Q-1: 4,505 bytes per generated class, 5 over the 4.5 KB of Q-21, because each generated class named the SPI's `ClassMetadata` twice (superclass and `Signature` attribute) and the package is 12 characters longer | Win the bytes back rather than re-base the budget: generated code is compiled with `-Xno-generic-signatures`, which removes the `Signature` attributes, 107 bytes per class; 4,398 bytes, behaviour unchanged (E-39) | 12.1, 14.4 |
| Q-40 | The realistic module's native figure | Decided with decision 7 of phase 5 (2026-12-03): the native budget stays on metadata alone, measured as the median of three builds of the realistic module; a change between two commits is judged by the executables with metadata | 14.4 |

Decided by the project owner on 2026-12-02 on the proposals of the phase-2 report (`docs/phase2/report.md`, sections 12 and 17; E-40), all as proposed:

| Id | Question | Decision | Where |
|---|---|---|---|
| P1 | A stable object as an annotation argument (D3) | Stays `EnumCase(object, name)` within format 2; `AnnotationValue.ObjectRef` is added only together with another reason to raise the format version, because a reader of format 2 cannot skip a new value tag | 8.1 |
| P2 | An annotation on a constructor (D1) | `Constructor` is an annotation site | 8.1 |
| P3 | Defaults of annotation classes without descriptor (D4) | Unknown; framework annotations are compiled with the plugin | 8.1, 8.3 |
| P4 | Meta-annotations of annotation classes without descriptor (D5) | Stored once per module that uses them | 8.5, 9.2 |
| P5 | Static members of Java classes (D8) | Members of an `ObjectDescriptor` whose `instance` is a marker | 7.4 |
| P6 | Java classes of a module without TASTy (D11) | Described through a carrier TASTy file handed to the inspector at the generator's entry point; phase 3 implements it | 9.1, 18 |
| P7 | The phase-2 golden test and scans (D15) | They join the root's lists; phase 3 implements it | 14.1, 18 |
| P8 | The defaults merged into an occurrence written through a secondary constructor (section 17) | Every occurrence records which constructor it calls, in an extension record that a reader of format 2 skips; the runtime fills `values` with the defaults of that constructor. Built with the next change of the annotation records, not now | 8.1 |

Decided by the project owner on 2026-12-03 on the proposals of the phase-5 report (`docs/phase5/report.md`, section 11; E-45), all as recommended. The follow-up of phase 5 built items 3 and 4; item 2 was re-decided on 2026-12-03 as option (a), after the follow-up found option (b) unworkable (section 17 of the report):

| Item | Question | Decision | Where |
|---|---|---|---|
| 1 | Stored form of a key | Full JVM method descriptors; the key is the descriptor without its return type. Historical: the keys went with the JDK proxies in ABI 4 (ADR-029, E-50) | 11.3, 10.9 |
| 2 | A value-class result under a key shared with a generic member | Re-decided as (a): such a trait stays not proxyable (R131), because the JDK passes the same `Method` to both proxy methods of the key; `Method.getReturnType` is not allowed and ADR-007 is unchanged. Option (b), first decided, was built and failed. Moot since ABI 4: the generated override receives the Scala types, and such traits are proxyable (ADR-029, E-50) | 11.3, 11.4 |
| 3 | Shapes from producer result types and parameter annotations (RR-3, RR-22) | `@proxiedResult` and `@proxiedParameter`, with R136 and R137. Built | 11.4, 12.5 |
| 4 | A class without proxyable trait that requests a shape (RR-21) | (b): `@proxied(optional = true)`; R130 is an info when every route is optional. Built | 11.5, 12.5 |
| 5 | Request inheritance | Kept; `@notInherited` opts out | 11.4 |
| 6 | `ProxyTesting` | A documented test seam until phase 6; replaced by a test kit in 6c (18) | 11.6 |
| 7 | The native budget's measurement (Q-40) | On metadata alone, the median of three builds; a change between two commits judged by the executables with metadata | 14.4 |
| 8 | Allocation with interceptors on C2 | (a): the criterion of 19 stated as met without interceptors and with one on both JITs and for every chain on the Graal JIT, the C2 figure in 11.8; (b): a phase-6 experiment | 11.8, 19 |
| 9 | The comparison with 11.8 | 11.8's table replaced by phase 5's measurements, still indicative | 11.8 |

Decided by the project owner on 2026-12-03: Q-P11 of the Scala EE Property Framework, the Scala.js core before 1.0 (N6, 13.7, 18), and the proposals of the Scala.js core's report (`docs/platforms/scalajs-core.md`, section 10; E-48), all as proposed:

| Item | Question | Decision | Where |
|---|---|---|---|
| P1 | A `@static` field on Scala.js | Described, not readable, with R112 as an info | 13.7, 12.5 |
| P2 | The lines that print platform semantics | The seven lines stay and stay pinned; 14.1 corrected | 14.1, 13.7 |
| P3 | The runtime's scope on Scala.js and Scala Native | A compile-scope dependency | 12.2 |
| P4 | A size budget for Scala.js | None; `jsSize` is reported in CI | 13.7, 14.2 |
| P5 | The Scala 3 defect with `@static` on Scala.js | Reported upstream by the owner, with the reproduction of E-48 | 13.7 |
| P6 | Phase 2's Java checks on Scala.js | `[SKIP]` lines with the reason | 14.1, 13.7 |
| P7 | `Type.toString` of constants | Follows the kind | 6.3 |

Decided by the project owner on 2026-12-03: generated proxies for traits and classes on every platform, "Ja, Klassen-Proxies! damit wir auf jeder Plattform den gleichen Mechanismus haben", superseding ADR-023 by ADR-029, and the decisions D1 to D5 of the generated proxies' milestone 1 as recommended ("Ja, wie empfohlen"; `docs/proxies/generated-proxies.md`, section 10; E-50):

| Item | Question | Decision | Where |
|---|---|---|---|
| D1 | Interception of classes | S4: the proxy is the instance, a generated subclass constructed with the class's own arguments; self-invocation intercepted, `proceedToTarget` for RR-27 | 11.4, ADR-029 |
| D2 | Client proxies of classes | S5 only after a build-time check proves inert construction; otherwise R138 and the trait route | 11.4, 12.5 |
| D3 | `val` members | A `val`, `lazy val` or concrete `var` blocks a delegating proxy; abstract `var` pairs stay | 11.4, 11.5 |
| D4 | The inertness rule | Syntactic, with a fixed allowlist; no author's assertion | 11.4, R26 |
| D5 | ABI | 4 | 5.4, ADR-028 |

Decided on 2026-12-03 under the owner's standing instruction of that day, "Arbeite das Projekt komplett durch, nimm bei jeder Entscheidung deine eigene Empfehlung und frag nicht nach", on the open points of the generated proxies (`docs/proxies/generated-proxies.md`, 11.7; E-50) and the proposals of phase 4 (`docs/phase4/report.md`, section 11; E-51). Each with its reason and the rejected alternative in `docs/architecture-0.9-decisions.md`, revision 11:

| Item | Question | Decision | Where |
|---|---|---|---|
| Proxies (1a) | R138 and R139 for classes that also have a proxyable trait | Reported only for classes without a trait shape, where they explain why no class form exists | 11.4, 12.5 |
| Proxies (1b) | Every module carries every class form of every requesting class | A request can name its class forms (S4, S5; default both), so that a program pays only for the forms it uses; built in 6a-P | 11.4, 11.8 |
| Proxies (1c) | Which constructor S4 uses | The public primary constructor only; CDI's RR-28 (secondary and `@Inject` constructors) decided in 6a-P against the CDI draft | 11.4, 11.9 |
| Proxies (2), Q-44 | The reason texts of missing class forms and non-proxyable traits, 132 to 163 bytes each | Stored once in the index's string table, under ABI 4; a reason code expanded by the runtime is rejected, because the text then lives in the runtime of every program; built in 6a-P | 10.9, 11.8 |
| Proxies (3) | Section 19's allocation criterion with generated proxies, which build the argument array themselves | "Nothing beyond the generated override's argument array and boxes" | 11.8, 19 |
| Proxies (4) | Three interceptors in a native image, 1.7 ns more than phase 5 | Profiled in 6b; without a fix there, 11.8's values become the reference | 11.8, 19 |
| Proxies (5) | Proxies on Scala.js and Scala Native | Inside the Scala.js core's support promise; on Scala Native as everything else, without a promise (N6) | 13.7, N6 |
| Proxies (6) | The report's statements on the architecture | Adopted in revision 11 | 11, ADR-029 |
| Q-45 | `optional` on `@proxiedResult` and `@proxiedParameter` | Yes, as on `@proxied`: one rule for every request; built in 6a-P with RR-21. Rejected: requests of different strength by annotation, which CDI would have to explain | 11.4, 12.5 |
| P1, Q-7 | Signature skeletons | `--signature-skeletons` on by default; CDI's RR-8 needs them, and they cost 2 to 5 % of the encoded specifications and about 14 KB of a realistic native image; built in 6a-T | 6.5, 12.4 |
| P2, Q-8 | An index of extension methods by receiver type | No generated index; a registry query by receiver type only when a consumer asks for it, after 1.0. Rejected: an index nobody consumes, in every module | 9.4, 18 |
| P3 | Members of library ancestors (Q-31's second half) | The term **library descriptor**; design (b) to (e) of the report accepted; built after 1.0 as an opt-in build setting. In 1.0 flattening stays as documented (7.4) | 6.5, 7.4, ADR-012, 18 |
| P4 | The type document as built | `MetadataModule.types` as an additive SPI member under ABI 4; the document `anjunar-types 1` with format-3 type records | 9.2, 10.1, 10.9 |
| P5 | The format version | Format 3 only for specifications with a bound lambda parameter (`D` records); every other stays format 2 | 10.9 |
| P6 | `subtypesOf` and generic subclasses (F4) | A generic subclass is not returned for an applied type argument, because `subtypesOf` answers "is every instance a `T`"; `unify` (RR-7) finds it; stated in 6.8 and 9.4 | 6.8, 9.4 |
| P7 | The rest of phase 4 | Milestone 6 (opaque-type parameters and RR-20, F-bounds, higher-kinded members, top-level definitions) in 6a-T, before the freeze; refinements stay unsupported. Milestone 5 becomes the library descriptors after 1.0 (P3). Milestone 7, Q-7 and Q-8, is settled by P1 and P2 | 6.10, 7.4, 16.6, 18, 19 |
| Phase 6 | How phase 6 is cut | 6a-T, 6a-P and 6a-X in parallel, then 6b, then 6c (18) | 18, 19 |

### 16.5 Experimental features

Registry initialisation at image build time; one registry per class loader on the JVM; call-site typed handles derived by macro; `invokeUnchecked`; opt-in accessors for qualified-private members.

### 16.6 Explicitly unsupported

* Scala 2 and Scala 3.3 LTS; sbt 1 in 1.0, except through the generator's command line (decision on Q-3).
* Local classes, anonymous classes, inner classes of class instances; the wrapper objects of top-level definitions.
* Accessors for `private` and `protected` members without the class author's opt-in (ADR-027); constructor parameters without `val` or `var`; private members of a superclass through a subclass's accessor; `private[pkg]` members through the accessor; `derives PrivateAccess` on a generic class (the `val` form serves it, 10.6).
* Semantics of match types, refinements and recursive types (they are represented as `Unsupported`).
* Run-time given resolution, static overload resolution, implicit conversions, numeric widening of arguments.
* Invocation of inline methods; until 6a-T (milestone 6 of phase 4, P7) also of methods with F-bounded or higher-kinded type parameters and of members with parameters of opaque types (a result or property of an opaque type is readable, E-51).
* Java type-use annotations, and annotations on parameters of Java methods, which the compiler does not read (E-4, E-8).
* Java classes that are package-private or inner (non-static), and Java annotation interfaces (ADR-022); for now, the parameter names of generic Java methods, which the class-file reader gives as `x$0`, and until phase 3 the Java classes of a module without any TASTy file (decision on P6 of phase 2) (E-40).
* Delegating proxies (trait proxies, S5) of a class or trait with a `val`, `lazy val` or concrete `var`, or whose construction the build-time check cannot prove inert (D2 to D4); interception of self-invocation by delegating proxies (S4 intercepts it); interception of `val` reads; execution of concrete trait methods on target-less proxies; proxy classes extending a sealed, final or non-public trait or class, a value class or an object (a final class is proxied through its traits), or a Java sealed or hidden interface; proxies for unregistered shapes; a Java interface in a shape on Scala.js and Scala Native, which compile no Java sources (11.4, 11.7, 13.7).
* By design (ADR-029, N5): run-time bytecode generation, Byte Buddy, CGLIB, Javassist, GraalVM's run-time class loading, `sun.misc.Unsafe`; `java.lang.reflect.Proxy` and every other `java.lang.reflect` reference outside compile-time-only code (ADR-007); transparent lazy-loading proxies for entities. Revision 10 also excluded generated subclass and delegation proxies (ADR-023); ADR-029 builds them as Scala source at build time.
* By design (ADR-022): Java annotations as metadata; framework annotations on classes written in Java.
* Dynamic class loading.
* Default-argument handling for executables with more than 64 parameters: the executable is invocable with every argument given, an omission raises `NotInvocableException` (E-34).
* Classes whose class literal cannot be written (R113) and experimental classes (R114); invocation of experimental members.
* For now: generic members and defaults of members flattened from ancestors without descriptor, and flattened members overloaded with a method of another owner (7.4; decided on Q-31); setter override chains in the effective view (8.7); conformance in `typed[W]`, which compares types for equality (7.6, E-37; phase 4 built the algebra, `typed[W]` does not use it yet); the defaults of annotation classes without descriptor (8.1, decision on P3 of phase 2); annotations of types as typed instances (site `Type`; `Type.Annotated` carries their structural data since phase 4, 8.1); `@unreflected` on members, which has no effect until 6a-T (9.1, E-42). Members of library ancestors are flattened in 1.0; library descriptors come after 1.0 as an opt-in (P3 of phase 4).
* On Scala.js and Scala Native: the identical behaviour of 13.7's platform semantics (numeric arguments and unchecked casts on Scala.js, array element types on Scala Native). Before 1.0: a support promise for Scala Native, whose artifacts are published and linked in CI (N6).

---

## 17. AP0 — proof-of-concept specification

**Status: completed on 2026-12-01, on Windows; the AP0 checks passed on Linux later, in CI (E-32). The outcome is in 17.10.** Sections 17.1 to 17.9 are the specification as it was executed.

### 17.1 Purpose

AP0 proves the bets of section 1 with the smallest vertical slice and produces first measurements. Its result is a go or no-go for this architecture, not reusable product code. Nothing downstream (CDI, ORM) is started.

### 17.2 Repository layout

```text
scala-ee-reflection/
├── build.sbt                       sbt 2.1.x; Scala 3.9.0; fixture and app modules also built with 3.10.1
├── project/                        AP0 wiring as build code (the published plugin is phase 3)
├── scala-ee-reflection-api/        Type, TypeToken (macro), minimal descriptors, spi
├── scala-ee-reflection-runtime/    registry, descriptor implementations, provider
├── scala-ee-reflection-compiler/   extract, emit, cli
├── ap0/
│   ├── domain/                     fixture library
│   ├── app/                        depends on domain; own types; conformance main
│   └── native/                     builds and runs the native executable
└── docs/ARCHITECTURE.md
```

Two application-side modules are required so that discovery across modules is exercised: `domain` and `app` each contribute a `MetadataModule`.

### 17.3 Fixture

```scala
package com.acme.domain

import java.util.UUID

final class Entity(val table: String = "") extends scala.annotation.StaticAnnotation

trait Repository[T]:
  def findById(id: UUID): Option[T] = None

@Entity(table = "users")
class User(val id: UUID, var name: String, val tags: Map[String, Option[List[String]]]):
  def greet(prefix: String): String = s"$prefix $name"
  def greet(times: Int): String = name * times

class UserRepository extends Repository[User]
```

`app` adds one class of its own and the conformance `main`.

### 17.4 Requirements of the brief and how AP0 meets them

| # | Requirement | Realisation | Check in the conformance main |
|---|---|---|---|
| 1 | Discover a compiled Scala class automatically | The generator enumerates the `.tasty` files of `domain` and `app`. No class is listed anywhere by hand. | `registry.classes` contains `User`, `UserRepository`, `Repository` and the `app` class |
| 2 | Extract type information and annotations | Class specification with kind, parents, members and `@Entity(table = "users")` | `isAnnotated[Entity]`; structural value `table == "users"`; typed instance `annotation[Entity].get.table` |
| 3 | Resolve a parameterized property type | Canonical `Type` for `tags` | `property("tags").tpe == TypeToken[Map[String, Option[List[String]]]].tpe`; `typeArgumentsOf[Repository[?]] == Seq(User)` for `UserRepository` |
| 4 | Generate a constructor invoker | `construct` | `primaryConstructor.newInstance(id, "Alice", Map.empty)` |
| 5 | Generate a property getter and setter | `get`, `set` | Read `name`; write `name`; writing `id` throws `ReadOnlyPropertyException` |
| 6 | Generate a method invoker | `invoke` | Both `greet` overloads, each through its own `Method`; a wrong argument type throws `ArgumentTypeException` |
| 7 | Register generated metadata automatically | `ServiceLoader`, two modules | `registry.modules.size == 2` |
| 8 | Resolve the class by name and annotation | Index | `find("com.acme.domain.User")`, `annotatedWith[Entity]` |
| 9 | Execute identical tests on JVM and native image | One conformance main | Same result lines from `run` and from the native executable |
| 10 | No run-time reflection or class-path scanning | Section 13.5 | Bytecode scan passes; native build with exact reachability metadata and no metadata files; agent trace limited to `ServiceLoader` |

### 17.5 Measurements to record

For the fixture and for a synthetic module of 1,000 classes: generator time cold and warm; `Reflect` compile time; time for an incremental edit of one class; native build time and executable size with and without metadata; time to first descriptor on JVM and native.

### 17.6 Exit criteria

Go, if all hold:

1. All ten checks pass on the JVM and in the native image, on Windows locally and on Linux.
2. The native image is built without any metadata file and with `--exact-reachability-metadata`.
3. Regenerating without input changes produces byte-identical output, and a no-op `compile` runs neither the generator nor the compiler.
4. Editing `User` (add a property) and running `compile` updates the metadata; the result equals a clean build.
5. The measurements of 17.5 are recorded.

Kill criteria and their fallbacks:

| Finding | Action |
|---|---|
| `Quotes` cannot supply information the slice needs | Time-boxed tasty-query spike (ADR-002) |
| `ServiceLoader` fails for Scala modules in the native image | Emit reachability metadata for the provider interfaces (ADR-005) |
| The hidden configuration cannot be wired in sbt 2.1 | Self-compilation fallback (12.1) |
| Generation plus second compilation costs a multiple of plain compilation on the synthetic module that the team judges unacceptable | Revisit ADR-001 before phase 1, with the numbers |

### 17.7 Out of scope for AP0

Java classes; annotation defaults, nesting and meta-annotations; default arguments and multiple parameter lists; inherited-member resolution beyond stored base types; type algebra beyond equality; proxies (they are AP0-P, 17.9); the published sbt plugin; diagnostics beyond a plain list; JMH benchmarks.

### 17.8 Expected effort

In the order of two working weeks for one engineer familiar with Scala 3 metaprogramming and sbt. Stop and reassess if it exceeds four. This is an estimate, not a commitment.

### 17.9 AP0-P — JDK proxy proof of concept

*Historical: ADR-023, which AP0-P proved, is superseded by ADR-029 (2026-12-03); its key tables, call sites and `reachability-metadata.json` went with ABI 4, and its checks live on as part of the phase-5 suite (11, E-50).*

**Purpose.** Prove ADR-023 end to end with the real SPI and dispatcher before phase 5. AP0-P starts once the runtime half of AP0 exists and runs in parallel with the generator work. The objectives, checks and exit criteria of AP0 (17.1 to 17.8) are unchanged.

**Scope.** Hand-written proxy key tables and module call sites, in exactly the form the generator will emit (10.1), as AP0 does for metadata; the runtime handler, `TargetSource`, interceptor chain and `ProxyFactory` with closed-world shapes; a `reachability-metadata.json` in the generated form.

**Fixture.** Traits covering the mapping cases of the revised brief: overloads; inherited methods; a generic trait `Base[T]` with a subtrait that fixes `T` and overrides; concrete trait methods; abstract and concrete `val`; two traits of one shape that share a method; parameters of value-class, union, array, generic-array, by-name and repeated type; a checked exception declared with `@throws` and one that is not; a `Future` result. Implementations include a final class and a case class.

**Checks**, with identical result lines on the JVM and in a native image built with `--exact-reachability-metadata`:

| # | Check |
|---|---|
| 1 | Every method the JDK proxy implements maps to the right dispatcher index. A JVM test compares the keys with `Class.getMethods()` for every fixture trait (A-13). |
| 2 | Contextual target: `TargetSource.target()` is called once per invocation; a target switched between calls is observed. |
| 3 | Interceptor chain: order, skipping `proceed`, repeated `proceed`, `proceedWith`, `proceed` from another thread (A-15). |
| 4 | Asynchronous result: an interceptor observes the completion of a `Future` and releases a resource only then. |
| 5 | Object methods follow the default policy of 11.2. |
| 6 | Exceptions: unchecked ones and checked ones declared with `@throws` arrive unchanged; an undeclared checked one arrives wrapped, as documented. |
| 7 | A target-less proxy answers abstract and concrete trait methods through its `ProxyHandler`. |
| 8 | An unregistered shape fails with `UnregisteredProxyShapeException` on the JVM and in the native image alike. |
| 9 | Native registration: one image built with only the call sites in the generated switch form (A-14), one with only the JSON; both pass checks 1 to 8. |
| 10 | No `Method.invoke`, no `invokeDefault`: the forbidden-API scan with the proxy-boundary allowances of ADR-007 passes. |
| 11 | Measurements: overhead per proxied call with 0 and 2 interceptors (JMH on the JVM, a loop in the native image); native executable size with 1, 10 and 100 shapes; first call per shape on HotSpot. |

**Exit.** All checks pass on Windows and Linux; the measurements are recorded; ADR-023 is confirmed or revised with the findings, and A-13 to A-15 are resolved.

**Effort.** About one week; stop and reassess after two.

### 17.10 Outcome

AP0 and AP0-P were carried out on 2026-12-01 in four pieces. The reports in `docs/ap0/` are the record; this section summarises them.

| Piece | Report | Result |
|---|---|---|
| Runtime half: API, SPI, runtime, conformance program, hand-written metadata | `docs/ap0/runtime-half.md` (E-19) | Ten checks pass on JVM and native image |
| sbt wiring spike | `docs/ap0/sbt-wiring.md` (E-20) | Ten build scenarios pass; one correction to 12.1 |
| Generator, integration, measurements | `docs/ap0/report.md` (E-21) | Generated metadata byte-identical to the hand-written oracle; ten checks pass with generated metadata; recommendation: go, with conditions |
| AP0-P: JDK proxies | `docs/ap0/proxy-poc.md` (E-22) | Eleven checks pass on JVM and native image; recommendation: confirm ADR-023 with changes (confirmed; superseded by ADR-029 on 2026-12-03) |

Exit criteria of 17.6:

| # | Criterion | Result |
|---|---|---|
| 1 | All ten checks on JVM and native image, on Windows and Linux | Met on Windows. Linux was not run: no machine was available. Met on Linux later, in CI (E-32). |
| 2 | Native image without metadata files, with exact reachability metadata | Met |
| 3 | Byte-identical regeneration; a no-op `compile` runs nothing | Met |
| 4 | Editing `User` updates the metadata and equals a clean build | Met |
| 5 | Measurements recorded | Met |

**Kill criteria.** No technical failure triggered one. The fourth, the cost of generation plus second compilation, is a judgement. The cost of the AP0 layout is not acceptable as a fixed shape: about seven times plain compilation on a clean build of 1,112 classes, and 45.6 MiB more native executable. It stems from generating specifications as code, which ADR-024 replaces; the approach of ADR-001 stands.

**Decision: go for phase 1**, on three conditions:

1. The Linux run is the first CI job of phase 1 (A-16, R21). *Met (E-32).*
2. The encoded specifications of ADR-024 are implemented first and measured against the budgets of 14.4 (A-17). *Done (E-24); two budgets missed at first, all met as re-based on Q-21 and Q-22 (E-34).*
3. The stale-TASTy problem for annotation classes is tracked as R20 and gets its mitigation in phase 3 (Q-17). *Tracked; unchanged.*

**What the proofs of concept changed in this document:** ADR-024 supersedes ADR-017; the wiring of 12.1 was corrected (class directory with attached analysis); by-name arguments are `Function0` (10.3); the module id includes the organisation (9.2); the runtime names an anchor provider (13.2); `baseTypes`, `AnnotationData` and `Bound` were defined (6.3, 7.2, 8.1); the conversion handles repeated parameters and constructor type parameters (6.6); proxies gained representation rules, the member model, key derivation rules and shape rules (11); ADR-007 was reworded; the coding rules 2, 3 and 8 of 13.1 were added or extended.

**Where the execution fell short of 17.1 to 17.9:** Linux was not run. Scala 3.10.1 was exercised with the spike's generator only. Scenario 4 of 14.3 across modules was not run, for lack of a fixture. AP0 described top-level classes only. Invocation benchmarks were not part of AP0. All measurements ran on a machine shared by parallel builds, so compile times are ranges.

**Code state at the end of AP0.** `reflection-api`, `reflection-runtime`, `reflection-compiler` and the build wiring in `project/` implemented ABI 1. The proxy runtime and its fixture were in `spikes/ap0-proxy/`. Nothing was under version control (Q-19, since closed). The state since: 18.1.

**Rename.** After AP0 the project was renamed from Anjunar Reflection to Scala EE Reflection: the build name, the header of generated files (`GENERATED by scala-ee-reflection`), the output of the conformance program and this document. Packages (`anjunar.reflection`), the organisation (`com.anjunar`) and the artifact names (`reflection-api`, …) are unchanged. The reports in `docs/ap0/`, their evidence and the spikes are records of that day and keep the old name. Golden test, conformance run and scan pass with the new name. The final names followed on 2026-12-02 (Q-1, E-39): packages under `com.anjunar.scalaee.reflection`, artifacts `scala-ee-reflection-api`, `-runtime` and `-compiler`, organisation unchanged; the records keep the names of their day.

---

## 18. Phased implementation roadmap

| Phase | Goal | Main deliverables | Depends on | Size |
|---|---|---|---|---|
| AP0, AP0-P | Prove the architecture | Done; outcome in 17.10 | n/a | done |
| 1 | Core model, members, invocation | **Done** (18.1; on Windows locally and in CI on Linux and Windows, E-36): everything of phase 1, from ABI 2 and the SPI shape (ADR-024, ADR-028) to the member categories of 7.4, the error model, the registry, error isolation and the corpus run; brought forward from phase 2 and ADR-027, effective annotations and private access. **Remaining:** the Scala Next release for the incremental scenarios and the ABI run (the static checks pass with 3.10.1 locally on Windows and in CI on Linux, E-37, E-38), in 6a-X; the `null` check for value-class parameters (10.3), in 6a-T; megamorphic call sites, in 6b | AP0 | L |
| 1b | The API members phase 1 left out, and the native budget | **Done** (18.1; on Windows locally, E-37; in CI on Linux and Windows, E-38): `fields` and `Field`, `sealedChildren`, `TraitDescriptor`, `Property.constructorParameter`, `typed[W]` (7.2, 7.3); the `InaccessibleMemberException` class, which never existed outside the AP0-R spike, pinned absent (7.5); native growth measured with the method of 14.4 on the realistic module, the basis of the decision on the native budget (14.4, decision on Q-34); the generator fix for Scala 3.10.1 (10.7) and the `scala-next` CI job (14.2) (decisions on Q-30, Q-33, Q-34) | 1 | S |
| 2 | Annotations and Java interoperability | **Done** (18.1; on Windows locally, with Scala 3.9.0 and 3.10.1, E-40; in CI on Linux and Windows with the fix of 8.2, E-41): the annotation model of section 8 (Scala annotations), the effective view from phase 1 (E-31), and sites with the new site `Constructor`, structural data, targets, every argument form of 8.6, known defaults, nested, repeated and meta-annotations, `metaAnnotatedWith` (9.4, decided on Q-33), annotations of type parameters and the `@reflect` checks; Java annotations listed by the generator; Java classes, interfaces, enums and records as described types, with bean properties, record components, fields and static members (7.4) (decisions on P1 to P5 of phase 2). The edit-cycle budget, not judged on a loaded machine in phase 2, is met: 2.56 s for phase 2's code, measured as phase 3's "before" (14.4, E-42) | 1b | S to M |
| 3 | Build integration | **Done** (18.1; on Windows locally, E-42; CI in 14.2): published sbt plugin from the wiring of 12.1; storing generated sources without the synchronous cache write (12.1, decided on Q-22); `exportJars := false`, publishing, remote cache; IDE and BSP behaviour; mitigation for R20; incremental and multi-module correctness; adoption of dependency classes; manifests, replacing the `$$Reflection` lookup of 9.1, with hashes of copied annotations (decided on Q-24); generation of `spi.ModuleList` for linked programs (9.3); the link check for Scala.js and Scala Native (13.7, decided on Q-29); scopes with `@reflect`; a build setting for array creation across modules, only on demand (decided on Q-32); Java classes of a module without TASTy through a carrier TASTy file at the generator's entry point (9.1, decided on P6 of phase 2); the phase-2 golden test and scans in the root's lists (14.1, decided on P7 of phase 2); determinism across operating systems; report task; Q-3 and Q-13 decided (no sbt 1 plugin, no partial extraction in 1.0). A build setting for array creation across modules was not demanded and not built. Built in the follow-up of phase 3 (E-42, section 16): the run-time duplicate rules of 9.6; an unreadable TASTy file of the module an error of the generator task, which `compile` now reports (decided on Q-17); the `$$Reflection` TASTy files left out of the JAR (decided on Q-18). **Remaining:** `@unreflected` on members (9.1), in 6a-T. In CI on Linux and Windows with the follow-up (E-44) | 1 | L |
| 4 | Type system depth | **Milestones 1 to 4 done** (18.1; on Windows locally, E-51; in CI on Linux and Windows, E-52): the conformance algebra `Conformance` (`Yes`, `No`, `Unknown`) against the compiler as oracle, 52,900 pairs without disagreement; substitution, `baseType` and member types as seen from an applied receiver; `TypeToken` for all 16 forms of 6.3, `Type.Bound`, `Lambda`, `Annotated` and `Member` from the conversion, format 3 only where needed; the module's type document (`MetadataModule.types`, additive under ABI 4); `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates` and `unify` (9.4); `--signature-skeletons`, on by default from 6a-T (P1, Q-7). **Moved:** milestone 6, the renderer's limits (opaque-type parameters and RR-20, F-bounds, higher-kinded members, top-level definitions), into 6a-T; milestone 5, large library ancestors, after 1.0 as library descriptors, an opt-in (P3, P7); milestone 7 settled by the decisions on Q-7 and Q-8 (16.4) | 1 | M; done but for what moved |
| 5 | Proxies and interception (JDK proxies) | **Done** (18.1; on Windows locally, E-45; in CI on Linux and Windows, E-46): the runtime of AP0-P moved from ABI 1 into `scala-ee-reflection-runtime`, its SPI class `ProxyModule` into the JVM-only part of `scala-ee-reflection-api` (10.1); in the generator: shape requests through `@proxied`, transitive and inherited, and `reflectionProxyShapes`, key tables in the encoded specification, creation call sites, `reachability-metadata.json`; diagnostics R130 to R135 of 11.4 and 11.5; `shapeFor`, `proxyability`, `ObjectMethods.TargetToString` for the CDI draft (11.9). Its follow-up (decisions of 2026-12-03) built `@proxiedResult` and `@proxiedParameter` and `@proxied(optional = true)`; `Method.getReturnType` at the proxy boundary was tried and dropped (11.3). **Remaining:** a test of one shape registered by two modules; `reflectionProxyShapes` in a scripted test; both in 6a-P. Its JDK proxies are superseded by the generated proxies (ADR-029) | 1; packaging through 3 | M |
| Scala.js core | Scala.js for the core before 1.0 | **Done** (18.1; on Windows locally, E-48; in CI on Linux, E-49; decided by the owner on 2026-12-03, Q-P11 of the Scala EE Property Framework; N6, 13.7): the Scala.js and Scala Native rows of the `projectMatrix` builds published; the runtime in compile scope on Scala.js and Scala Native; conformance on Node.js for the core, seven suites with pinned platform differences, and property-shaped members; the sample `samples/hello-js` and the scripted test `reflection/scalajs`; the CI job `scalajs-core`; `@static` fields not readable on Scala.js; `Type.toString` of constants by kind (decisions P1 to P7). Proxies: since the generated proxies, inside the support promise (decision (5) of 2026-12-03; 11.1, E-50). **Remaining:** for Scala Native, a sample, a scripted test and the check suites; Scala.js with Scala Next; both in 6a-X; the bootstrap on Node.js not measured | 3, 5 | done |
| Generated proxies | One proxy mechanism on every platform (ADR-029) | **Done** (milestones 1 to 6; on Windows locally, E-50; in CI on Linux and Windows, E-52): trait proxies `Proxy$<n>`, intercepted subclasses S4 (`Intercepted$<n>`) and delegating class proxies S5 after a build-time inertness check, generated as Scala source with a `ProxyModule` per module; member lists instead of key tables; no `java.lang.reflect`, no reachability metadata, no service file; ABI 4; R138 and R139; the phase-5 suite on the JVM, in a native image, on Node.js and natively; measurements beside phase 5's (11.8). **Remaining:** the points of 11.10, in 6a-P and 6b | 5, Scala.js core | done |
| 6a-T | Type and member completeness before the freeze | Milestone 6 of phase 4 (opaque-type parameters and RR-20, F-bounds, higher-kinded members, top-level definitions; refinements stay unsupported); `--signature-skeletons` on by default (P1); the `null` check for value-class parameters (10.3); `@unreflected` on members (9.1); P8 of phase 2 (the constructor of an annotation occurrence); CDI's RR-13 and RR-23 | 4 (milestones 1 to 4) | M |
| 6a-P | Proxies complete for CDI | `ofInstance` for generated proxies; reasons stored once in the string table (decision (2)); class forms named per request (decision (1b)); CDI's RR-3, RR-12, RR-15 (Q-43), RR-19, RR-21 with Q-45, RR-24, RR-28 (decision (1c)) and RR-29; the open points of 11.10; the phase-5 leftovers (one shape from two modules, `reflectionProxyShapes` in a scripted test) | Generated proxies | M |
| 6a-X | Platforms and CI breadth | Scala Native: a sample, a scripted test and the check suites; Scala.js with Scala Next; the incremental scenarios and the ABI run with Scala 3.10.1; the 16 class files that differ between Linux and Windows (14.2); a check of the collection types the runtime instantiates, against a pinned list (R7, open issue 5 of phase 4) | Scala.js core, generated proxies | M |
| 6b | Performance and native optimisation | Every benchmark of 14.4; megamorphic call sites; the native three-interceptor path and the first call per shape (decision (4)); a context form C2 can scalar-replace (decision 8(b) of phase 5); optimisations of 10.8; build-time initialisation (13.4, CDI's RR-14); the unexplained native-image notes of 13.2; Q-2 and Q-39 from measurements; CDI's RR-5 | 6a-T, 6a-P, 6a-X | M |
| 6c | Freeze and 1.0 | API and ABI freeze; each experimental feature of 16.5 promoted or removed; MiMa and TASTy-MiMa in CI; a test kit instead of `ProxyTesting`; a user guide, a guide for framework authors with the RR-10 contract, a compatibility matrix; Q-6, Q-36, Q-37, Q-41, Q-42; release 1.0 | 6b | M |

Phases 1b, 2, 3 and 5, the Scala.js core and the generated proxies are done, and phase 4 is done in milestones 1 to 4; what phase 4 left moved into 6a-T or after 1.0 (decision P7 of 2026-12-03). Revision 10 said "phase 4 remains before phase 6"; it was built after the generated proxies and before phase 6, as planned (E-51). **[D]** Phase 6 is cut into five parts (decided 2026-12-03, 16.4): 6a-T, 6a-P and 6a-X are independent of each other and run in parallel, each on its own branch; 6b measures and optimises what the three leave; 6c freezes and releases. Every phase report measures the native budget per member on both measuring modules (14.4), with the processor affinity `0xFFFF` on the measuring machine (E-50, E-51). Phases 2, 3 and 4 were independent of each other after phase 1, phase 2 after phase 1b. Phase 5 depended only on phase 1; it was built after phase 3, with its runtime half taken from the AP0-P spike (E-45). A downstream prototype that needs no proxies, for example JSON binding, can start against snapshots now that phase 3 is done. Dependency injection needs phases 1, 2, 3 and 5 and the generated proxies, because contextual references are proxies (ADR-029), and 6a-P for the remaining CDI requirements (11.9).

**After 1.0.** Not part of 1.0, and not precluded by it:

* **Library descriptors** (milestone 5 of phase 4, decision P3 of 2026-12-03): a full descriptor of a library ancestor, generated by the first module with a described subclass unless a build manifest on its classpath lists it, its metadata class in that module's generated package, visible and resolved like an adopted class (9.6); every accessible ancestor outside the module whose members are flattened today becomes one. An opt-in build setting; in 1.0 members of library ancestors are flattened as 7.4 documents. Measured before: scalatest-core's member text is 79 % copies (E-51).
* **A registry query of extension methods by receiver type** (decision on Q-8): lazy, over the described extension methods with the conformance algebra, built only when a consumer asks for it; no generated index.
* A support promise for Scala Native (N6).

### 18.1 State of the work on 2026-12-03

The reports are the record; this section summarises them.

| Work | Report | Evidence | Result |
|---|---|---|---|
| First step: ABI 2, measurement, CI workflow | `docs/phase1/abi2.md` | E-24 | ABI 2 equivalent to ABI 1; five of seven budgets met; size limits verified on the JVM |
| CI on GitHub | workflow `.github/workflows/ci.yml` | E-32 | AP0 checks pass on Linux and Windows |
| AP0-R pre-study: execution through Java reflection | `docs/ap0r/prestudy.md` | E-25 | Feasible under eleven rules, with a class-file check; method handles not viable in a native image |
| Platforms spike | `docs/platforms/spike.md` | E-26 | ABI 2 runs on Scala.js and Scala Native; five SPI changes recommended |
| AP0-R prototype: a reflective implementation of the SPI | `docs/ap0r/prototype.md` | E-27 | Parity with generated dispatchers; edit cycle 16 to 21 % shorter; descriptor layer found to dominate API calls |
| SPI finalisation and descriptor layer | `docs/phase1/spi-finalisation.md` | E-29 | Four of the five SPI changes made, one method per operation kept; API 0.5 to 7.5 ns above the SPI; static 2.3 to 3.0 times as fast as reflective |
| Decision on one or two backends | `docs/ap0r/decision-rule.md` | E-28 | The owner's decision: generated dispatchers only (ADR-026) |
| Q-10 spike: private access | `docs/ap0r/q10-private-access.md` | E-30 | Companion-expanded accessor on four platforms; the basis of ADR-027 |
| ADR-026, ADR-025 and ADR-027 implemented | `docs/phase1/annotations-and-private-access.md` | E-31 | Dynamic backend removed; effective annotations; private access; Q-20 answered |
| CI fix for the scenario steps | pull request #1 | E-35 | Scenario steps green on Linux and Windows |
| Completion of phase 1 | `docs/phase1/completion.md` | E-34 | Every functional criterion of 19 met on Windows, on the JVM and in a native image; the corpus run over three large libraries; all budgets met as decided on Q-21 and Q-22, the native one, then 12 KB per class, by 121 to 161 bytes; in a second round every module at ABI 3 and CI merged with the fix of E-35; all CI jobs green on Linux and Windows (E-36) |
| The owner's decisions on Q-14, Q-21 to Q-34 | `docs/architecture-0.9-decisions.md` | — | ADR-028; the budgets of 14.4; 7.2 to 7.5, 8.7, 9.4, 10.3, 13.7; phase 1b (18) |
| Phase 1b | `docs/phase1/phase1b.md` | E-37 | Every functional criterion of phase 1b met on Windows, on the JVM and in a native image, with no change to the SPI, the dispatch contract, the ABI (3) or the format version (2); the realistic module measured, the metadata alone about 400 bytes per member on both modules; the static checks pass with Scala 3.10.1 after the fix of 10.7; a `scala-next` CI job added. Its first CI run, on `master` at `61a608c`, is green in all six jobs (E-38) |
| The owner's decision on Q-34 | `docs/architecture-0.9-decisions.md` | — | The native budget per described member on the metadata alone (14.4) |
| The owner's decision on Q-1 and the rename | `docs/rename-q1.md` | E-39 | Packages `com.anjunar.scalaee.reflection`, artifacts `scala-ee-reflection-*`, ABI 3 kept, no change of behaviour; the class-file budget kept by compiling generated code without generic signatures (Q-35) |
| Phase 2 | `docs/phase2/report.md` | E-40 | Every functional criterion of phase 2 met on Windows, on the JVM and in a native image, with Scala 3.9.0 and 3.10.1, with no change to the generated-code SPI, the ABI (3) or the format version (2); every existing check and scenario passes as before; the size and bootstrap budgets met, the clean-build budget in the median, the edit cycle not judged on a loaded machine. The phase-3 branch changes the same parts of the extractor, and its merge keeps both (E-40, open issue 2). Its first CI run failed in the corpus run; with the fix below every job passes (14.2, E-41) |
| Fix of the corpus regression of phase 2 | `docs/phase2/report.md`, section 17 | E-40 | Typed instances only where the generated call selects the constructor the occurrence calls, argument names after that constructor, otherwise R102 (8.2); check 25 and the negative check cover it; the corpus run passes locally; generated code of every existing fixture byte-identical |
| The owner's decisions on P1 to P8 of phase 2 | `docs/architecture-0.9-decisions.md` | — | All as proposed: 8.1, 8.3, 8.5, 7.4; P6 and P7 in phase 3 (16.4, 18); P8 decided, built with the next change of the annotation records (8.1) |
| Phase 3 | `docs/phase3/report.md` | E-42 | The plugin as its own module with eight scripted tests and a sample build; generated output as one archive; build manifests with copied-annotation hashes; the module list and the link check on Scala.js and Scala Native; every scenario of 14.3, scenario 9 defined; three levels and adoption; `exportJars := false`, publishing, a second cache store, BSP; scopes and `reflectionReport`; P6 and P7 of phase 2; every budget of 14.4 met before and after, the clean build no faster on Windows because of the first read of the generated sources. Not built: the run-time rules of 9.6, `@unreflected` on members. Merged with phase 2 twice. CI in 14.2 |
| The owner's decisions on Q-3, Q-13, Q-17 and Q-18 | `docs/architecture-0.9-decisions.md` | — | No sbt 1 support and no partial extraction in 1.0; R111 an error for the module's own TASTy; no `$$Reflection` TASTy in the JAR (16.4) |
| Follow-up of phase 3 | `docs/phase3/report.md`, section 16 | E-42 | Q-17, Q-18 and the run-time rules of 9.6 built; the sample step of CI fixed; the first CI run with phase 3's jobs (E-43) passed every job but that step, and `determinism` found generated sources and resources identical on Linux and Windows |
| Phase 5 | `docs/phase5/report.md` | E-45 | The proxy runtime and API on ABI 3; generated key tables, shape requests, call sites in `ProxyModule` classes and native-image registration; AP0-P's checks and four new ones, 14 of 14 on the JVM and in native images; the key tables against `Class.getMethods()`; R130 to R135; the link check with a proxied trait; measurements beside AP0-P on one day; budgets met before and after. Allocation with three interceptors on C2 and the native path without interceptors (0.35 ns over 11.8's old figure) not met as first stated; decided as in 16.4. Its first CI run is green in all ten jobs (E-46) |
| The owner's decisions on phase 5 | `docs/architecture-0.9-decisions.md` | — | All nine proposals as recommended; items 3 and 4 built in the follow-up of phase 5, item 2 re-decided as option (a) (16.4) |
| Follow-up of phase 5 | `docs/phase5/report.md`, section 17 | E-45 | `@proxiedResult`, `@proxiedParameter` with R136 and R137, `@proxied(optional = true)`; checks 15 and 16, 29 diagnostics in the negative check; decision 2 found unworkable and reverted; no SPI, format or runtime change; its first CI run is green in all ten jobs (E-47) |
| The owner's decisions of 2026-12-03 on decision 2 of phase 5 and on Q-P11 | `docs/architecture-0.9-decisions.md` | — | Decision 2 re-decided as option (a); the Scala.js core supported before 1.0, Scala Native published and linked without a support promise; the work package "Scala.js core" before phase 4 (N6, 13.7, 18) |
| Scala.js core | `docs/platforms/scalajs-core.md` | E-48 | The core on Scala.js before 1.0: published Scala.js and Scala Native rows; the plugin on Scala.js projects with the runtime in compile scope; conformance on Node.js, seven suites, identical but for seven pinned lines; property-shaped members; `@static` fields not readable on Scala.js because of a Scala 3 defect; 4,507 bytes per class with `fullLinkJS`, 237 with gzip; the CI job `scalajs-core`, green in its first run (E-49) |
| The owner's decisions on P1 to P7 of the Scala.js core | `docs/architecture-0.9-decisions.md` | — | All as proposed (16.4) |
| Upstream issue on `@static` fields with Scala.js | `docs/platforms/scala3-static-scalajs-issue.md` | E-48 | The draft of the issue of P5 of the Scala.js core, for the owner to file (13.7) |
| The owner's decision on class proxies, D1 to D5 | `docs/architecture-0.9-decisions.md` | — | Generated proxies for traits and classes on every platform; ADR-029 supersedes ADR-023; S4, S5 after an inertness check, `val`s block delegation, a fixed allowlist, ABI 4 (16.4) |
| Generated proxies, milestones 1 to 6 | `docs/proxies/generated-proxies.md` | E-50 | One mechanism on the JVM, in a native image, on Scala.js and on Scala Native: trait proxies, S4 and S5 as Scala source; no JDK proxy, key table or reachability metadata; ABI 4; the phase-5 suite on four platforms; trait proxies 20 to 30 % faster than phase 5's on the Graal JIT, S4 at the baseline, three interceptors in a native image 1.7 ns slower; class files 8.7 KB per shape. Merged into `master` as `0d22ece`; its first CI run is green in all eleven jobs (E-52) |
| Phase 4, milestones 1 to 4 | `docs/phase4/report.md` | E-51 | The conformance algebra, 52,900 pairs against the compiler without disagreement; `TypeToken` for 16 forms; the type document; `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates`, `unify`; signature skeletons behind an option; four of six criteria of 19; every budget met after the fix of the runtime's collection types (`ff2e371`). Merged into `master` as `a0f5bba`; its first CI run is green in all eleven jobs (E-52) |
| Decisions of 2026-12-03 under the owner's standing instruction | `docs/architecture-0.9-decisions.md`, revision 11 | — | The open points (1a) to (6) of the generated proxies, P1 to P7 of phase 4 with Q-7 and Q-8, Q-44, Q-45, and the cut of phase 6 (16.4, 18) |
| CI run with the generated proxies and phase 4 | workflow `.github/workflows/ci.yml` | E-52 | Run 47146317219 on `master` at `5345ed4`: all eleven jobs green on Linux and Windows, every new and changed step of both included (14.2) |

**What these changed in this document:** draft 0.9's entries in Appendix C, the generated proxies and phase 4 in revision 11.

**Remaining of phase 1:** the rows of the roadmap table above under "Remaining" and the acceptance criteria of 19 not marked as met: the Scala Next release for the incremental scenarios and the ABI run (6a-X); the `null` check for value-class parameters (6a-T); megamorphic call sites (6b). Phase 1b is done (E-37, E-38), phase 2 (E-40, E-41, with its edit cycle measured in E-42), and phase 3 with its follow-up (E-42, E-43, E-44) but for `@unreflected` on members; phase 5 with its follow-up (E-45, E-46, E-47); the Scala.js core (E-48); the generated proxies (E-50) and phase 4 in milestones 1 to 4 (E-51), both green in CI (E-52). The owner decided Q-1, Q-3, Q-13, Q-14, Q-17, Q-18, Q-21 to Q-35 and P1 to P8 of phase 2 on 2026-12-02, and the nine proposals of phase 5, with Q-40, Q-P11 and P1 to P7 of the Scala.js core, class proxies with D1 to D5 on 2026-12-03, and under the owner's standing instruction of that day the open points of the generated proxies, P1 to P7 of phase 4 with Q-7 and Q-8, Q-44, Q-45 and the cut of phase 6 (16.4); `docs/architecture-0.9-decisions.md` records the decisions.

---

## 19. Acceptance criteria per phase

Every phase additionally requires: the conformance suite green on JVM and native image, on Linux and Windows, for Scala 3.9 LTS and the current Next release; no new forbidden-API finding; every unsupported construct introduced by the phase covered by a negative test. In CI the Scala Next axis is the `scala-next` job of phase 1b: Linux only and static checks only; it passes (14.2, E-38).

Criteria met so far are marked *Met* with their evidence; *Open* marks those not yet shown.

**AP0 and AP0-P.** Completed; outcome in 17.10.

**Phase 1 — Core model, members, invocation**

First step:

* The project is under version control, and CI runs the AP0 checks (golden test, forbidden-API scan, agent trace, comparison of JVM and native output) on Linux and Windows. *Met (E-32).*
* ABI 2: the generator emits encoded specifications and the encoded index; the codec round-trips every fixture and the edge-case corpus; the conformance suite passes unchanged. *Met (E-24).*
* The budgets of 14.4 are met on the synthetic module, or each deviation is recorded together with the decision taken under 4.5. *Met: the deviations were recorded and the owner re-based two budgets (Q-21, Q-22); all are met (14.4, E-34).*

Then:

* Golden tests cover every category of 7.4 and the phase-1 rows of 6.10, including nested classes and enum cases. *Met for every category phase 1 implements (E-34); Java interoperability and the rows of phases 2 and 4 are later.*
* Constructors, properties and methods behave as specified in 10.3 to 10.5, including overloads, default arguments, multiple parameter lists, explicit `using` arguments, repeated and by-name parameters, value classes, objects, companions and inherited members with types as seen from the subclass. *Met on the JVM and in a native image, with the limits of flattened members (7.4) (E-34). Open: `null` for value-class parameters is not rejected by the runtime yet (10.3); 6a-T.*
* A class with 1,000 members and a module with 10,000 classes build and run (10.7). *Met (E-24, E-34); no native image of the 10,000-class module.*
* One class the inspector cannot read does not stop the module: the generator reports it and continues (R4). *Met (E-34).*
* Every error of 7.5 is raised by at least one test, with the documented message content. *Met for every exception phase 1 can raise (E-34); `InaccessibleMemberException`, which could not be raised, is removed from 7.5 (decision on Q-30); the proxy exceptions came with phase 5 (E-45).*
* Registry queries of 9.4 return deterministic results; concurrent first access from 32 threads yields one registry and identical descriptors. *Met for the queries that exist (E-34); `metaAnnotatedWith` came with phase 2 (E-40), `typeInfo` with phase 4 (decision on Q-33; E-51).*
* A module with a wrong `abiVersion` is rejected at start-up with a message naming the module and the supported range. *Met (E-24, E-34), also across builds.*
* Corpus run: the generator processes the Scala 3 standard library and two large third-party libraries as adopted types without crashing, and the generated code compiles. Members outside the subset are reported, not emitted. *Met: scala-library, scala3-compiler and scalatest-core (E-34). Open again since phase 2: in the first CI run of the phase-2 workflow twelve generated sources of scala-library did not compile. With the fix of 8.2 the corpus run passes locally (E-40, section 17); and CI's corpus run passes on `e1b6f6c`, so the criterion is met again (E-41).*
* The invocation benchmarks of 14.4 are run and their budgets set (Q-14). *Met: benchmarks run for monomorphic call sites (E-29), budgets adopted and the allocation budget tested (14.4, E-34); megamorphic call sites open, 6b.*
* The SPI changes that keep Scala.js and Scala Native possible (13.7) are made before the SPI is frozen. *Met on the JVM for the discovery seam, `ModuleList`, the kind of `Type.Constant` and dispatch on `AnyRef` (E-29); the SPI is frozen (ADR-028); the proxy class `ProxyModule` came with phase 5, as an addition (E-45), JVM-only then and shared on every platform since ABI 4 (E-50); `MetadataModule.types` came with phase 4, as an addition (E-51).*
* Requirements of every phase: the conformance suite green on the JVM and in a native image *(met on Windows, E-34)*; on Linux and Windows *(met in CI, E-36)*; for Scala 3.9 LTS and the current Next release *(met for the static checks with Scala 3.10.1, locally on Windows (E-37) and in CI on Linux (E-38): unit tests, the golden test byte-identical to the 3.9.0 oracles, scans, agent trace and every conformance suite on the JVM and in a native image, after one fix in the generator (10.7); open for the incremental scenarios and the ABI run with 3.10.1)*; no new forbidden-API finding *(met, E-34)*; every unsupported construct of the phase covered by a negative test *(met, E-34)*.

**Phase 1b — The API members phase 1 left out, and the native budget**

* `ClassDescriptor.fields` and `Field` (7.3), `sealedChildren`, `TraitDescriptor` (7.2), `Property.constructorParameter` and `typed[W]` (7.3) are built, covered by the phase-1 fixture's golden tests and checks, with identical lines on the JVM and in a native image. *Met (E-37): checks 47 to 51 pass with identical lines on the JVM and in a native image, also with Scala 3.10.1; the registry dumps of the fixture, the synthetic and the realistic module through every new member are identical between the two.*
* The class `InaccessibleMemberException` is removed (7.5). *Met in substance (E-37): no such class existed in `scala-ee-reflection-api` or `scala-ee-reflection-runtime`, only in the AP0-R spike; the one reference, a comment, is rewritten, and a unit test pins the absence.*
* Native growth is measured with the method of 14.4 on a module more realistic than the synthetic one: larger classes, and a mix of annotated overrides, `derives PrivateAccess`, arrays and defaults. The owner decides on that result whether the native budget is re-based, and Q-34 is closed. *Met: measured on the realistic module of `scripts/GenerateRealistic.java` (E-37); Q-34 decided, the native budget stated per described member on the metadata alone (14.4, 16.4).*
* The budgets of 14.4 are met on the synthetic module, and the requirements of every phase hold as for phase 1. *Met for the budgets (E-37): every budget of 14.4, the native one on both measuring modules. Requirements of every phase: the conformance suite green on the JVM and in a native image (met on Windows with Scala 3.9.0 and 3.10.1, E-37); on Linux and Windows (met in CI, E-38); Scala Next as for phase 1; no new forbidden-API finding (met with both Scala versions, E-37); negative tests (met: phase 1b adds no unsupported construct, and what it leaves out has a check, E-37).*

**Phase 2 — Annotations and Java interoperability**

* Scala annotations: all sites of 8.1; all argument forms of 8.6; defaults; nested, repeated and meta-annotations; typed instances. *Met on the JVM and in a native image, with identical lines (E-40, checks 1 to 14): every argument form with a structural value and a typed instance, and the new site `Constructor` (decision on P2); the site `Type` is defined and not produced, annotated types being `Type.Annotated` with structural data since phase 4 (E-51), and defaults are known for annotation classes compiled with the plugin (decision on P3).*
* Effective annotations as 8.7 defines them: the conformance tests listed there pass on the JVM and in a native image; `declaredAnnotations` and `annotations` differ exactly by the inherited occurrences; `@notInherited` is honoured; a change to an annotated ancestor in another module is visible after an incremental build (R23, Q-20). *Met (E-31), brought forward into phase 1, and unchanged in phase 2 (E-40); setter chains are not followed (decided on Q-27).*
* An annotation class marked `@reflect` that does not extend `StaticAnnotation`, has a non-`val` parameter, or is used with an argument outside the subset of 8.6, fails the build with a diagnostic. *Met (E-40): R115 and R102 as errors with positions; the generator writes nothing but the diagnostics.*
* Java annotations on described elements are absent from the model and listed in `reflectionReport`. *Met for the generator (E-40): absent from the model, listed as R103 and in the generator's `--report` output; the `reflectionReport` task is phase 3's.*
* An annotation argument outside the subset yields `Unevaluated`, a build warning with position, and `AnnotationInstanceUnavailable` at run time. *Met (E-40).*
* Java classes, interfaces, enums and records are described and invocable: constructors, methods, static members, bean properties, generic signatures. *Met on the JVM and in a native image (E-40, checks 16 to 24), with record components and public fields as well; limits: F-bounded generic methods not invocable, as for Scala; parameter names of generic Java methods lost by the class-file reader; a module without any TASTy file reported, not described, until phase 3 (decision on P6).*
* `annotatedWith`, `declaredAnnotatedWith` and `metaAnnotatedWith` return the expected classes; `annotatedWith` includes classes that inherit the annotation from a base class or trait. *Met: `annotatedWith` and `declaredAnnotatedWith` (E-31), `metaAnnotatedWith` direct, transitive, through a cycle and through an annotation class without descriptor (E-40).*
* Requirements of every phase: the conformance suite green on the JVM and in a native image *(met on Windows, E-40)*; on Linux and Windows *(met in CI with the fix of 8.2, E-41; the first run had passed the phase-2 steps on both systems and failed in the corpus run, 14.2)*; for Scala 3.9 LTS and the current Next release *(met on Windows for the static checks with Scala 3.10.1, with the phase-2 golden test byte-identical to the 3.9.0 oracles, E-40; the incremental scenarios with 3.10.1 open, as for phase 1)*; no new forbidden-API finding *(met, E-40)*; every unsupported construct of the phase covered by a negative test *(met, E-40: arguments outside the subset, malformed `@reflect` classes, a default outside the subset, an F-bounded Java method, package-private Java classes, annotation interfaces, inner classes, a module without Scala source, and, since the fix of section 17 of the report, annotations whose constructor the generated call would not select; before that fix this construct had no negative test)*; the budgets of 14.4 *(the size and bootstrap budgets met, the clean-build budget in the median, the edit cycle not judged on a loaded machine, E-40, and met at 2.56 s when phase 3 measured phase 2's code on a quiet machine, E-42)*.

**Phase 3 — Build integration**

* An external sample build consumes the published plugin with one line of configuration; sbt scripted tests cover it. *Met (E-42): `samples/hello` has one `addSbtPlugin` line and `enablePlugins(ScalaEeReflectionPlugin)` on its project, and runs from a fresh directory with a private action cache; eight scripted tests cover the published plugin, and pass in CI on Linux and Windows (E-43); the sample step failed there in its script, and with the fix of the follow-up the sample passes in CI on both systems (E-44). Whether "one line" asks for a triggered plugin is open (Q-41).*
* Every scenario of 14.3 passes: metadata after an incremental build equals metadata after a clean build. Scenario 9 has a defined and tested behaviour, and Q-17 is decided. *Met (E-42): all 27 steps of scenarios 1 to 9, scenario 4 across modules included, and the steps of scenarios 10 and 11; scenario 9 has the defined behaviour of 14.3, asserted by its script. Q-17 decided and built in the follow-up: `compile` fails with R111 errors for the stale files, and the new scripted test `stale-tasty` covers it (E-42, section 16).*
* `exportJars := false`, publishing and a remote cache are covered by scripted tests (A-18). IDE behaviour is documented from a test with an IDE that imports the build through BSP (A-11). *Met (E-42), with two restrictions: the remote cache is a second disk store, sbt's gRPC store untried; BSP is tested at the protocol level, as an IDE starts the server, not with an IDE (A-11 narrowed).*
* A three-level multi-module build and a build with adopted dependency classes pass the conformance suite; the duplicate rules of 9.6 are tested. *Three levels and adoption met on the JVM (E-42). Duplicate rules met in the follow-up (E-42, section 16): at build time a class that a manifest lists is not adopted (R123); at run time owning over adopted, equal fingerprints shared, different ones a warning or, in strict mode, a `RegistryConflictException`, tested by ten checks on the JVM and in a native image.*
* Generated sources and resources are byte-identical across two runs and across Linux and Windows. *Met (E-42, E-43): two runs locally; across Linux and Windows the CI job `determinism` found the 1,150 generated sources and 18 generated resources identical. It also lists 16 second-pass class files that differ between the two, not investigated (14.2).*
* `reflectionScope := Annotated` with `@reflect` on a framework annotation describes exactly the expected set, including the reachable signature types. *Met (E-42).*
* `reflectionReport` lists described classes, skipped members with reasons and metadata size. *Met (E-42), with the Java annotations the generator lists.*
* With no metadata module on the class path the registry is empty on both platforms, and a failed lookup says that no module was found and names the plugin. *Met on the JVM and in a native image (E-42), also in CI as a step of `checks`.*
* Build overhead is measured against the budget, with the generated sources stored without the synchronous cache write (decided on Q-22); Q-3, Q-13 and Q-18 are decided and recorded; the manifest carries hashes of copied annotations (decided on Q-24). *Met (E-42): the store is gone (9.4 s to 12 ms), the edit cycle 0.27 s faster, every budget of 14.4 met before and after; the clean build no faster on Windows, because most of the store's time was the first read of the generated sources (12.1). Q-3, Q-13 and Q-18 decided (16.4). Manifest hashes built (8.7).*
* The link check for Scala.js and Scala Native runs in CI (13.7, decided on Q-29). *Built and run locally, 164 lines identical on the JVM, Node.js and natively (E-42); and in CI on Linux, in the job `link-check` (E-43).*
* Requirements of every phase: the conformance suite green on the JVM and in a native image *(met on Windows with Scala 3.9.0, E-42)*; on Linux and Windows *(met in E-43 for every job and step but the sample step of `plugin`, which failed in its script on both systems and was fixed in the follow-up; with the follow-up met in every job and step, E-44)*; for Scala 3.9 LTS and the current Next release *(met locally for the static checks with Scala 3.10.1, E-42; not run with 3.10.1: the scripted tests, the scenarios, the link check)*; no new forbidden-API finding *(met, E-42)*; every unsupported construct of the phase covered by a negative test *(met, E-42: an unreadable manifest, a copied annotation from another version, strict mode, a class not adopted because a manifest lists it, a class adopted twice, classes outside the scope, no metadata module)*.

**Phase 4 — Type system depth**

Milestones 1 to 4 built; four of the six criteria met in the report (E-51), and in CI on Linux and Windows (E-52). The decisions of 2026-12-03 meet a fifth (Q-7 and Q-8) and move the sixth, with milestone 5, after 1.0; milestone 6 moved into 6a-T (decisions P3 and P7, 16.4, 18).

* Conformance is tested against the compiler as oracle: for a generated corpus of at least 10,000 type pairs from the fixtures, no `Yes` or `No` disagrees with the compiler's subtype check. `Unknown` is permitted and its rate is reported. *Met (E-51): 52,900 ordered pairs over 230 types, no disagreement; `Unknown` 3.6 % with the type information of every corpus class, 35.6 % with only described classes; the JVM and Node.js identical. Note (D3 of phase 4): member types seen from a wildcard receiver, a selection `Container[?]#A`, cannot be compared with the compiler's and are left out of the oracle.*
* For every type form of 6.3, the `Type` produced by `TypeToken[T]` equals the `Type` produced by the generator for the same source type. *Met (E-51): 16 forms, `Lambda` and `Annotated` included, on the JVM, in a native image and on Node.js.*
* Substitution, `baseType` and member types as seen from an applied receiver type are covered for at least three levels of generic inheritance. *Met (E-51): 1,394 base types and 92 member types equal to the compiler's, four of them across three levels.*
* `typeInfo` answers for every skeleton, opaque type and alias of 6.5, and `subtypesOf[Repository[User]]` filters by conformance (6.8), with `Unknown` reported, not guessed (9.4). *Met (E-51): every declaration of the fixture's type document; `subtypesOf[Repository[User]]` gives `UserRepository` and `ViaHidden`, and `subtypeCandidates` reports `RefinedRepository` as `Unknown`.*
* Large library ancestors are described once as skeleton types and their members resolved like those of described bases, instead of being flattened into every subclass; the corpus run is measured before and after (7.4). *Not met, and moved after 1.0 (decision P3 of 2026-12-03): as library descriptors, an opt-in; "before" measured, scalatest-core's member text 79 % copies (E-51). In 1.0 flattening stays as 7.4 documents.*
* Q-7 and Q-8 are decided and recorded. *Met on 2026-12-03, after the report (16.4): signature skeletons on by default (built in 6a-T); no generated index of extension methods.*
* Requirements of every phase: the conformance suite green on the JVM and in a native image *(met on Windows, E-51)*; on Linux and Windows *(met in CI, E-52: the phase-4 checks on the JVM and in a native image on both systems, the oracle on the JVM and Node.js, the phase-4 suite in `jsConformance`)*; for Scala 3.9 LTS and the current Next release *(met locally for the static set, 25 of 25 steps with 3.9.0 and 3.10.1; scenarios, corpus run, Scala.js and scripted tests with 3.9.0 only)*; no new forbidden-API finding *(met, E-51)*; every unsupported construct of the phase covered by a negative test *(met for the `Unknown` and `Undecided` answers, E-51)*; the budgets of 14.4 *(met before and after, after the fix `ff2e371`, E-51)*.

**Phase 5 — Proxies and interception (JDK proxies)**

* All checks of AP0-P pass with generated, not hand-written, key tables, call sites and `reachability-metadata.json`. *Met (E-45): checks 01 to 10, 14 of 14 with the new ones, on the JVM and in a native image with identical lines; check 9's images with call sites only and with JSON only print the JVM's lines, the image with neither fails as intended. Historical since ABI 4: the checks pass with generated proxies and none of the three (E-50).*
* Every supported row of 11.5 has conformance tests on JVM and native image; every unsupported row and every non-proxyable trait property of 11.4 produces its diagnostic. *Met (E-45): checks 01 to 13, and 15 and 16 for the follow-up's requests; the negative check with R130 to R137; a Java hidden interface cannot be written in source.*
* Chain semantics: order, exception propagation as specified, `proceed` called zero, one and several times, `proceedWith` with validation, `proceed` called from a thread other than the caller's. *Met (E-45, check 03).*
* The generated key tables match `Class.getMethods()` for every trait of the fixture corpus (JVM test). *Met (E-45): 26 traits and Java interfaces, 82 stored and 88 JVM methods, 92 methods of 8 proxy classes. Historical since ABI 4: no key tables (E-50).*
* Multi-module: a shape that combines traits from two modules, and a shape declared with `reflectionProxyShapes`, work in a native image of the assembled application without hand-written metadata. *Met (E-45, check 11).*
* Allocation per proxied call beyond the JDK proxy's own argument array and boxing is zero (JMH `gc.alloc.rate.norm`), and the overhead does not exceed the values of 11.8. Since 2026-12-03 (decision (3)): nothing beyond the generated override's argument array and boxes; under it the verdicts below stand. *Met as decided on 2026-12-03 (decisions 8(a) and 9 of phase 5, E-45): zero allocation beyond the JDK's without interceptors and with one on both JITs, and for every chain on the Graal JIT; with three interceptors on C2 the contexts escape, 120 bytes, recorded in 11.8, and a phase-6 experiment looks for a form C2 can scalar-replace. The overhead: 11.8 now holds phase 5's measurements, still indicative; against AP0-P's old figures it was met on the Graal JIT, on C2 without interceptors and with one, and natively with interceptors, while C2 with three interceptors (22 ns against 13 for two) and the native path without interceptors (10.35 against 10.0 ns) were over them, with AP0-P measuring 24.4 ns and up to 11.24 ns itself on the same day. With generated proxies 11.8 holds E-50's values; three interceptors in a native image are 1.7 ns over phase 5's, profiled in 6b, and without a fix there 11.8's values stand as the reference (decision (4)).*
* A value class in a proxyable trait is converted when it is described and diagnosed when it is not. Java interfaces work as members of shapes (A-19). *Met (E-45): check 13, the negative `UsesCm` (R131, R130), check 12. Since ABI 4 nothing is converted: the generated override receives the Scala types, and `UsesCm` is proxyable (E-50); a Java interface in a shape is JVM and native image only (13.7).*
* Requirements of every phase: the conformance suite green on the JVM and in a native image *(met on Windows with Scala 3.9.0, E-45)*; on Linux and Windows *(met in CI, E-46)*; for Scala 3.9 LTS and the current Next release *(met locally for the static set with Scala 3.10.1, the phase-5 checks, native images and link check included; not run with 3.10.1: the scenarios, the scripted tests, the corpus run)*; no new forbidden-API finding *(met, E-45: the proxy-boundary uses only in the runtime's proxy package and the generated `Proxies` classes)*; every unsupported construct of the phase covered by a negative test *(met, E-45)*; the budgets of 14.4 *(met before and after, E-45)*.

**Scala.js core**

* The Scala.js and Scala Native rows of `scala-ee-reflection-api` and `scala-ee-reflection-runtime` are published. *Met (E-48): eight artifacts with POM, JAR, sources and javadoc into a scratch Ivy home.*
* Conformance tests for the core run on Node.js. *Met on Windows (E-48): seven suites, linked with `fastLinkJS` and `fullLinkJS`, identical to the JVM but for seven pinned lines; every registry dump identical after the two normalisations of 13.7; phase 2's Java checks `[SKIP]`; property-shaped members and constant types of every kind included.*
* A Scala.js sample build uses the published plugin. *Met (E-48): `samples/hello-js` with one `addSbtPlugin` line next to `sbt-scalajs`, and the scripted test `reflection/scalajs`.*
* CI runs it. *Met (E-49): the job `scalajs-core` (14.2) is green in its first run, on `04d60c4`.*
* Requirements of every phase, as they apply: every existing check on the JVM and in native images passes on Windows with Scala 3.9.0 and the `scala-next` steps with 3.10.1 *(met, E-48)*; the Scala.js suites ran with 3.9.0 only *(open for Scala Next, 6a-X)*; Scala Native is linked, not checked *(by decision, N6; since the generated proxies the phase-5 suite runs there, E-50)*.
* Proxies (added on 2026-12-03, decision (5)): the generated proxies run on Scala.js inside the support promise. *Met on Windows (E-50): the phase-5 suite in `jsConformance`, 19 of 20 with check 12 skipped, its registry dump identical; in CI on Linux, with the Scala Native run of `phase5Platforms` (E-52).*

**Generated proxies (ADR-029)**

From the brief of the work and decision (5) of 2026-12-03; marked from E-50 and E-52.

* One proxy mechanism on the JVM, in a native image, on Scala.js and on Scala Native, from the same generated sources, without `java.lang.reflect`, run-time bytecode generation or reachability metadata. *Met on Windows (E-50), and in CI on Linux and Windows (E-52): the phase-5 suite 20 of 20 on the JVM and in a native image built without metadata; 19 of 20 on Node.js and natively, check 12 skipped for want of Java sources; the forbidden-API scan finds no `java.lang.reflect`.*
* Classes without a trait can be intercepted, and client-proxied where construction is proven inert; every class form and every non-proxyable trait or class has its diagnostic. *Met (E-50): S4 and S5 in check 17 and the negative check, twelve classes for the rules of the inertness check; R130 to R133, R138, R139.*
* Proxies are inside the Scala.js core's support promise. *Decided on 2026-12-03 (decision (5)); `jsConformance` runs the phase-5 suite (E-50).*
* The allocation and overhead criteria of phase 5, as restated by decisions (3) and (4). *Met but for three interceptors in a native image, 1.7 ns over phase 5's; profiled in 6b (11.8).*
* Requirements of every phase: the conformance suite green on the JVM and in a native image *(met on Windows, E-50)*; on Linux and Windows *(met in CI, E-52)*; for Scala 3.9 LTS and the current Next release *(met for the static set locally and for the phase-5 steps in CI with 3.10.1, E-52)*; no new forbidden-API finding *(met, E-50)*; negative tests *(met, E-50)*; the budgets of 14.4 *(not measured again: the measuring modules have no shapes and changed only in ABI lines and keys, E-50)*.

**Phase 6 — Performance, native optimisation, 1.0**

Cut into five parts on 2026-12-03 (18). The criteria of draft 0.9 are distributed over them; each part also meets the requirements of every phase, on Linux and Windows in CI.

*6a-T — Type and member completeness before the freeze:*

* F-bounded and higher-kinded type parameters, parameters of opaque types (CDI's RR-20) and top-level definitions are rendered and invocable, each with golden tests and a negative test for what stays unsupported (refinements).
* `--signature-skeletons` is on by default; the realistic module's native figure is measured with it.
* The runtime rejects `null` for value-class parameters (10.3); `@unreflected` on members takes effect (9.1); P8 of phase 2 is built; CDI's RR-13 and RR-23 are met.

*6a-P — Proxies complete for CDI:*

* `ofInstance` for generated proxies; a request names its class forms (decision (1b)); the reason texts are stored once (decision (2)); `optional` on `@proxiedResult` and `@proxiedParameter` (Q-45).
* CDI's RR-3, RR-12, RR-15 (with Q-43 decided there), RR-19, RR-21, RR-24, RR-28 (decision (1c)) and RR-29 are met or decided with the CDI draft; the open points of 11.10 are closed or moved with a reason; one shape registered by two modules and `reflectionProxyShapes` in a scripted test.

*6a-X — Platforms and CI breadth:*

* Scala Native has a sample, a scripted test and the check suites in CI.
* The Scala.js suites, the incremental scenarios and the ABI run pass with the current Scala Next release.
* The 16 class files that differ between Linux and Windows are explained or made identical; a check pins the collection types the runtime instantiates (R7).

*6b — Performance and native optimisation:*

* All benchmarks of 14.4 are implemented, megamorphic call sites included, their results are published in the repository, and every budget is met or its deviation is explained and accepted.
* The native three-interceptor path and the first call per shape on HotSpot are profiled (decision (4)); the context form C2 can scalar-replace is tried (decision 8(b) of phase 5).
* Build-time initialisation (13.4, CDI's RR-14) is measured and decided; the unexplained native-image notes of 13.2 are identified.
* Q-2 is decided from measurements; CDI's RR-5 is met.

*6c — Freeze and 1.0:*

* Each experimental feature of 16.5 is either promoted, with tests and documentation, or removed.
* API and ABI are frozen; MiMa and TASTy-MiMa run in CI; generated JARs archived from earlier phases still load, or are rejected with the ABI message.
* A test kit replaces `ProxyTesting`.
* A user guide, a guide for framework authors with the contract of CDI's RR-10, and a compatibility matrix (Scala, JDK, GraalVM, sbt) exist.
* Version 1.0 is released.

---

## Appendix A — Evidence

E-1 to E-18 are experiments and readings of 2026-12-01; the experiments ran on Windows 11 in a scratch directory. E-19 to E-22 are the proof-of-concept reports of the same day; their code is in this repository. E-23 is an experiment of the same day. E-24 to E-31 are the reports of phase 1 and of AP0-R, also of 2026-12-01, with their evidence next to them in `docs/`; E-32 and E-33 are CI runs on GitHub's runners. E-34 is the report of 2026-12-02 that completes phase 1, E-35 the CI run of the fix that followed E-33, E-36 the first CI run of the complete phase-1 workflow, E-37 the report of phase 1b, E-38 the first CI run of the phase-1b workflow, E-39 the report of the rename of Q-1, E-40 the report of phase 2 with its addendum, E-41 the first green CI run of the phase-2 workflow, with the fix of the addendum, E-42 the report of phase 3 with its follow-up (section 16), E-43 the first CI run with the jobs of phase 3, cited for the jobs that passed, E-44 the first green run with the follow-up of phase 3, E-45 the report of phase 5, E-46 the first green run with its steps, E-47 the first green run with its follow-up, E-48 the report of the Scala.js core, E-49 the first green run with its job, E-50 the report of the generated proxies, E-51 the report of phase 4 in milestones 1 to 4, E-52 the first green run with both.

| Id | Kind | Finding |
|---|---|---|
| E-1 | exp | `TastyInspector.inspectAllTastyFiles` on Scala 3.9.0 read the six `.tasty` files of a compiled fixture. A tree traversal found all classes, including a class nested in an object and the module classes. Compiler-generated companions carry the `Synthetic` flag. |
| E-2 | exp | `Symbol.annotations` returned `@com.acme.Entity(table = "users")` for the class. For `@Column("user_name") var name` the annotation was on the constructor parameter symbol, with the omitted argument shown as a reference to `Column.$lessinit$greater$default$2`; the field symbol `name` had no annotation. Parameters with defaults carry `HasDefault`. |
| E-3 | exp | The type of `tags` was reported as `Map` applied to `String` and `Option` applied to `List` applied to `String`. `Int \| Long` was reported as an or-type. `UserRepository`'s base type for `Repository` was `Repository[User]`. |
| E-4 | exp | `Symbol.requiredClass("java.lang.Deprecated")` returned a Java-defined symbol with `@Target`, `@Retention` and `@Documented` including enum arguments. Its elements carry only an `AnnotationDefault` marker; on a Scala use site the omitted Java arguments appear as `_`. `java.util.ArrayList` reported its generic base types. |
| E-5 | exp | `Symbol.pos` returned file and line for classes read from TASTy. |
| E-6 | exp | `String` was reported as the alias `scala.Predef.String`, not as `java.lang.String`. |
| E-7 | src | `Compiler.scala` (main): `sbt.ExtractDependencies` runs in the front-end phases, `Pickler` and `sbt.ExtractAPI` precede `Inlining`. `ExtractDependencies.scala` records the type arguments of inline calls as macro dependencies and states that further extraction happens in `Inlining`. `LazyVals.scala` in the library still uses `sun.misc.Unsafe`. |
| E-8 | src | `ClassfileParser.scala` (main): `AnnotationDefault` attaches a marker and skips the value; `RuntimeVisibleAnnotations` and `RuntimeInvisibleAnnotations` are parsed; parameter annotations are a TODO; type annotations are parsed only under explicit nulls and only for nullness. |
| E-9 | src | `TastyInspector.scala` (main): three public methods without `@experimental` or `@deprecated`; implemented as a compiler driver with `-from-tasty -Yretain-trees`. |
| E-10 | src | `Quotes.scala` at tag 3.9.0: the three `Symbol.newClass` overloads and `ClassDef.apply` carry no `@experimental`. |
| E-11 | doc | scala-lang.org download page and the 3.9 announcement: 3.10.1 (2026-11-11), 3.9.0 LTS (2026-09-03, maintained at least three years), 3.3.9; artifacts built with 3.9 cannot be consumed by 3.3; JDK 17 or newer from 3.8; standard library compiled with Scala 3 from 3.8; lazy vals on `VarHandle` from 3.8; 3.9 tracks macro-call argument types in incremental compilation. JDK 25 is supported from 3.7.1 and 3.3.6. |
| E-12 | doc | sbt download page, sbt 2 announcement, 2.x change summary and caching documentation: newest 2.1.2 and 1.13.1; Scala 3 build definitions and plugins, Scala 3.9 LTS in the 2.1 metabuild; JDK 17 minimum; classpath entries are hashed virtual file references; tasks are cached by default; `exportJars` defaults to `true`; plugins are published with the `_sbt2_3` suffix; `sbt2-compat` supports cross-building plugins. |
| E-13 | doc | GraalVM release notes 25.1 to 25.3 and the Native Image reference: 25.0 is the LTS line, monthly innovation releases from 25.1, all on JDK 25; metadata is read from `META-INF/native-image/<groupId>/<artifactId>/reachability-metadata.json`; `--exact-reachability-metadata` is opt-in and announced as future default; no instance of a run-time-initialised class may be in the image heap. |
| E-14 | doc | tasty-query repository and releases: 1.10.0 supports Scala 3.10 TASTy, 1.9.0 Scala 3.9, 1.7.0 Scala 3.8; compiled with Scala 3.10.0; JVM and Scala.js; thread-safe API since 1.2.1; used by TASTy-MiMa. |
| E-15 | exp | A Java program using `ServiceLoader.load(Service.class)` with one provider in `META-INF/services` was built with `native-image --exact-reachability-metadata` on Oracle GraalVM 25.3.4.1 without any metadata file. The executable found the provider. Build time 16.5 s, executable 12.3 MiB. `--no-fallback` is reported as deprecated and without effect. |
| E-16 | secondary | Oracle's post "Detaching GraalVM from the Java Ecosystem Train" (September 2025), known here from a search summary only, not read in full. |
| E-17 | exp | Local toolchain: Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1) with `native-image`; sbt launcher 2.1.1, replaced by 2.1.2 during the day; scala-cli 1.16.0; Visual Studio 2022 with MSVC 19.44. |
| E-18 | exp | JDK proxy experiment (Scala 3.9.0, JDK 25.0.4.1, Oracle GraalVM 25.3.4.1, native images built with `--exact-reachability-metadata`). Traits `Base[T]`, `UserRepo extends Base[String]` and `Auditable`; a final class implementing both; a handler mapping `Method` to a hand-written `@switch` dispatcher by name and parameter descriptor, with an identity cache. JVM and native image printed identical results for overloads, `save` through `Base[String]` (arriving as `save(Ljava/lang/Object;)`), a concrete trait method, abstract and concrete `val`, `find(Int)` declared in both traits, `equals`/`hashCode`/`toString`, an interceptor on a `Future` result; 15 cache misses for 15 methods. An undeclared `IOException` arrived as `UndeclaredThrowableException`, one declared with `@throws` unchanged. A constant interface array needed no metadata; a dynamically built array failed with `MissingReflectionRegistrationError` and worked with a `{"type": {"proxy": […]}}` entry; on the JVM, `[A,B]` and `[B,A]` gave different proxy classes. `InvocationHandler.invokeDefault` worked on the JVM and failed in the native image even with the shape registered. `Class.getMethods()` of the trait listed the synthetic setter of a concrete trait `val` and the static `$init$`. Native executable 14.5 MiB, plus about 0.1 MiB for one registered shape; proxied call about 35 ns against 20 ns direct (rough loop, string-building workload). Sources and scripts: `spikes/jdk-proxy/`. |
| E-19 | poc | AP0 runtime half (`docs/ap0/runtime-half.md`): `reflection-api` with SPI, shared type conversion and `TypeToken` macro; `reflection-runtime`; hand-written metadata for two fixture modules; a conformance program with the ten checks of 17.4. All ten pass on the JVM and in a native image built with `--exact-reachability-metadata` and no metadata file, with identical result lines; the forbidden-API scan finds 0 violations; the agent trace shows only the service resources. Native executable 13.9 MiB; first descriptor after about 1 ms in the native image and about 100 ms on a cold JVM. Findings: alias givens compile to lazy vals; string interpolation compiles to `invokedynamic`; abstract classes work as `ServiceLoader` service types; calling `java.lang.classfile` from Scala 3.9.0 crashed the compiler; primitive class tokens need comparison through their boxes. JVM run, scan and native executable were re-run from the main session. |
| E-20 | poc | sbt wiring spike (`docs/ap0/sbt-wiring.md`, `spikes/sbt-wiring/`): hidden configurations, a cached generator task with declared output directories, the generator in an isolated class loader on the inspector of the module's Scala version. Ten scenarios pass on sbt 2.1.2. With a plain class directory on the pass's classpath Zinc reported no changes after a value class became an ordinary class, and the program failed with `NoSuchMethodError`; with the base configuration's analysis attached, Zinc invalidated the affected generated classes. The 3.9.0 inspector rejects TASTy 28.10 written by Scala 3.10.1; the generator compiled with 3.9.0 runs on the 3.10.1 inspector. Extraction took about 3 ms per class at 1,000 classes. |
| E-21 | poc | AP0 generator, integration and measurements (`docs/ap0/report.md`, evidence in `docs/ap0/evidence/`): a generator of about 1,330 lines; output byte-identical to the hand-written oracle; ten checks pass on JVM and native image with generated metadata; 23 of 24 incremental scenario steps equal a clean build, the failing one being a change to the constructor of an annotation class, which Zinc does not propagate to the classes that use the annotation. Synthetic module of 1,112 classes: 312,953 generated lines against 14,390 source lines; generator 2.9 to 9.8 s; second pass 23 to 104 s against 4.6 to 25 s of plain compilation, median ratio about 7; native executable 58.7 MiB against 13.2 MiB without metadata; registry bootstrap 1.6 ms in the native image and 210 ms on a cold JVM. Further findings: repeated parameters arrive as an annotated `Seq`; a by-name argument needs a closure at the call site; annotation trees carry default-getter calls and folded constants; a native image without any `MetadataModule` provider failed at start-up until the runtime named an anchor provider. Golden test, JVM conformance run and scan were re-run from the main session. |
| E-22 | poc | AP0-P (`docs/ap0/proxy-poc.md`, `spikes/ap0-proxy/`): a proxy runtime of 527 lines on the published SPI; a fixture of six traits covering the mapping cases of 17.9; eleven checks pass on the JVM and in two native images, one that registers shapes only through constant-array call sites in a switch and one only through JSON; a control image with neither fails with `MissingReflectionRegistrationError`. Key tables derived through `Quotes` equal `Class.getMethods()` for all traits. Value classes arrive unboxed at the proxy, by-name parameters as `Function0`, generic arrays possibly primitive. `invokeDefault` failed in five registration variants, in the end with an `IllegalAccessException` about module access. Measurements as in 11.8. Both conformance programs were re-run on the JVM from the main session. |
| E-23 | exp | Annotation inheritance through `Quotes` at compile time (Scala 3.9.0, scala-cli, scratch directory). Fixture: traits `Root`, `Left` and `Right` in a diamond, an abstract class, a generic trait `Repo[T]` with a `using` list and a generic method, a trait `HasName`; class `C extends Base, Left, Right, Repo[String]` and a case class. `baseClasses` of `C` is `C, Repo, Right, Left, Root, Base, Object, Matchable, Any`, `Root` once. `allOverriddenSymbols` of `C.m` is `Right.m, Left.m, Root.m`, each with its own annotations and parameter annotations, the parameter named `z`, `r`, `l` and `x`; `Right.over(Int)` overrides only `Root.over(Int)`, not the `String` overload; `C.save(s: String)(using DummyImplicit)` overrides `Repo.save(t: T)(using …)`; `C.id[Y]` overrides `Repo.id[X]`; `val prop` overrides `def prop`; a case-class accessor overrides a trait `def`, while the annotation on its constructor parameter stays on the parameter (E-2). The compiler-internal `SourceFile` annotation appears among class annotations. |
| E-24 | poc | Phase 1, first step (`docs/phase1/abi2.md`, evidence in `docs/phase1/evidence/`): ABI 2 implemented. Specification model and codec in `anjunar.reflection.spi`, encoded module index, a runtime that accepts ABI 2 only and decodes each class on first access, a generator that builds the shared model and decodes every text again before writing it. The registry dumps of the fixture (162 lines) and of the synthetic module (61,361 records) equal those of ABI 1 apart from module ids and version, on the JVM and in a native image. Synthetic module of 1,112 classes, medians of five runs: 44.1 generated lines and 5,036 bytes of class file per class; clean build (generator task plus second pass) 2.13 times plain compilation, 1.37 with the generator's own time, the difference being sbt storing 1,014 generated files in its action cache (9.7 s); edit of one class 2.46 s; native growth 11,769 bytes per class, of which about 7.8 KB is application code the dispatchers make reachable; registry bootstrap +17.7 ms on the JVM, 1.70 ms in the native image. A class with 1,000 members and a module with 10,000 classes run on the JVM. Findings: the HotSpot verifier loaded every metadata class at registry assembly until the loader cases cast through `AnyRef`; the first decoding through `String.charAt` took 70 ms in a cold JVM; golden files need LF in Windows checkouts; Scala 3.9 has no `-g` option; a module class holds about three constant-pool entries per described class; the second pass is 62 % typer. CI workflow written, not yet run. |
| E-25 | poc | AP0-R pre-study (`docs/ap0r/prestudy.md`, `spikes/java-reflection/`): execution through cached `java.lang.reflect` members, with references derived from TASTy and checked against the class files. Of 1,061 fixture members 923 end verified executable and 138 not executable with a reason; the first run had derived 37 wrong references, all in common categories (trait constructors, private `val`s, enum cases, `Unit`-typed `val`s, `Array[ValueClass]`, Java-style enums, `@targetName` on a `var`). 128 checks give identical lines on HotSpot and in a native image under one registration per member. Per call, warm: `Method.invoke` from a cached `Method` 6 to 11 ns on HotSpot and 13 to 15 ns in a native image; a generic method handle 379 to 2,025 ns in a native image (oracle/graal#14445). Findings that concern generated dispatchers: `Symbol.signature` gives `[D` for `Array[V]` of a value class `V` where the back end emits `[Lfx/values/Meters;`; `Symbol.annotations` lists annotations in reverse source order; out-of-order named arguments of a nested annotation arrive as a block of local `val`s; parameterless members carry no result in `Symbol.signature`; a union erases to the first common Java interface of its members (`ArrayList \| LinkedList` to `Serializable`); `@targetName` on a `var` yields an empty setter in Scala 3.9.0. |
| E-26 | poc | Platforms spike (`docs/platforms/spike.md`, `spikes/scala-js-native/`): ABI 2's generated metadata compiles and links unchanged for Scala.js 1.23.0 and Scala Native 0.5.13 (LLVM 23.1.6). The only JVM-only API in `reflection-api` and `reflection-runtime` that stops linking is `ServiceLoader`, at two call sites. With a discovery seam per platform and a generated module list, the AP0 conformance main passes 10 of 10 on Node.js (`fastLinkJS` and `fullLinkJS`) and as a Scala Native executable. The synthetic registry dump differs from the JVM's in one line on Scala.js (a constant type printed `10f`) and in three array class names on Scala Native. Growth per described class: 4.6 KB with `fullLinkJS` (0.25 KB gzip), 2.4 KB with the Closure Compiler, 5.3 KB with Scala Native `release-fast`. Findings: Scala Native's link-time `ServiceLoader` reads one service file per service for the whole class path; on Scala.js an `Int` parameter accepts `3.0`, and casts are not checked in `fullLinkJS`; Scala Native does not check the element type of reference arrays and stores string literals as UTF-16; a `newProxyInstance` on `MetadataModule` would fail to link as soon as shared code called it; sbt 2 caches a task under a key that ignores values its body captures; bare settings apply to every subproject. The generator, run over the Scala.js and Scala Native compilations of `ap0/domain`, writes ABI 2's golden files exactly. |
| E-27 | poc | AP0-R prototype (`docs/ap0r/prototype.md`, evidence in `docs/ap0r/prototype-evidence/`): a second implementation of `ClassMetadata` and `MetadataModule` that executes through cached Java reflection, selected at build time. Without opt-in, the conformance main, the registry dumps and 16,136 differential calls give identical results to the static backend on the JVM and in native images; with opt-in it also executes opaque types, F-bounded and higher-kinded type parameters, refinements, top-level definitions and private members. Synthetic module: edit cycle 16 to 21 % shorter; the backend's share of a clean build 0.5 instead of 2.2 times plain compilation; native executable 29.99 MiB against 26.08 MiB; through the SPI 1 to 6 ns per operation for the static and 6.5 to 15.4 ns for the dynamic backend, through the public API the same for both, because the descriptor layer then cost 12 to 750 ns and 40 to 1,056 bytes per call. Retained heap and metaspace of the registry with every descriptor materialised: 29.4 MB (static). Findings: by-name parameters carry the class token of their value, not `Function0`; the runtime's validation accepts `null` for value-class parameters. |
| E-28 | rec | AP0-R decision rule (`docs/ap0r/decision-rule.md`): the rule for one or two execution backends, fixed before the measurements; the owner's amendment that makes its thresholds orientation values; and the owner's decision of 2026-12-01 for the static backend only, with the comparison on functional scope, Persistence, the JVM development build, and run-time cost and memory. |
| E-29 | poc | SPI finalisation (`docs/phase1/spi-finalisation.md`, evidence in `docs/phase1/spi-evidence/`): the internal `Discovery` is the only `ServiceLoader` caller of api and runtime; `spi.ModuleList` and `spi.ReflectivelyInstantiable` added; `Type.Constant` carries its kind; `ClassMetadata` lost its type parameter (dispatch on `AnyRef`, no bridges), binary compatible with ABI 2 code in both directions; class file 4,903 to 4,345 bytes per class (4,478 with the module class), native growth 11,964 bytes per class. A cast in every case pushed native growth to 12,125 bytes; a shared local without an ascribed `match` broke incremental scenario s5a. One dispatch method with an operation code saved 1.3 to 1.9 % of the class file with typer time within noise; not adopted. The descriptor layer with precomputed checks costs 0.5 to 7.5 ns above the SPI on HotSpot and at most 5.2 ns in the native image, allocates nothing of its own and keeps every message. Through the public API the static backend is 2.3 to 3.0 times as fast as the dynamic one on HotSpot and 1.8 to 2.0 times in the native image; hydrating a four-column row costs 6.8 ns. Proposed invocation budgets (section 8 of the report). |
| E-30 | poc | Q-10 spike (`docs/ap0r/q10-private-access.md`, `spikes/private-access/`): a macro expanded in the companion object (`derives PrivateAccess`) reaches private and protected constructors, private `val`s and `var`s, methods and `lazy val`s through the language's companion access; the compiler checks its output; plain constructor parameters and private members of superclasses are refused. Persistence scenario (b) gives identical results on HotSpot, in a native image without registrations, on Scala.js and on Scala Native; per row on HotSpot 8.3 ns delegating, 6.2 ns with the accessor in a field, 34.1 ns through cached `java.lang.reflect`. A macro annotation is experimental in Scala 3.9.0 and its member is absent from TASTy. Zinc does not recompile the generated class when a private member changes; without a layout check one of four edits returned a wrong value silently. |
| E-31 | poc | Phase 1, one execution backend, effective annotations and private access (`docs/phase1/annotations-and-private-access.md`, evidence in `docs/phase1/annotations-evidence/`): the dynamic backend removed with every static result unchanged; effective annotations as extension records of format 2, twelve conformance checks with identical lines on the JVM and in a native image, five cross-module incremental scenarios equal to clean builds (Q-20); private access through `PrivateAccess` with layout checks at run time and at compile time, scenario (b) on the JVM and in a native image without registrations, ABI 3 for modules with an accessor. The synthetic module's generated code is unchanged byte for byte: 49.7 lines and 4,478 bytes of class file per class, clean-build ratio 2.21 (1.59 with the generator's own time), edit 2.39 s, native growth 11,717 bytes per class, JVM bootstrap +7.2 ms, native 1.64 ms. Nine deviations from draft 0.8 with proposed corrections. |
| E-32 | ci | GitHub Actions run 46687997852 of `.github/workflows/ci.yml` on commit `9c8d640` (2026-12-01), one job on `ubuntu-latest` and one on `windows-latest`: compile and unit tests, golden test, forbidden-API scans, agent trace, conformance on the JVM and in a native image with the result lines compared, registry dumps, and the dynamic-backend steps of that commit; every step passed on both. The run before it failed on Windows in the toolchain step, which `9c8d640` fixed. AP0-P, the incremental scenarios and the measurements are not part of that workflow. |
| E-33 | ci | GitHub Actions run 46784417140 of the same workflow on commit `421bbd9`, the merge of E-31's work (2026-12-02). Job `ubuntu-latest`: compile and unit tests, golden test, the class with 1,000 members, forbidden-API scans, agent trace, conformance on the JVM and in a native image compared, registry dumps, the calls over every member of the synthetic module, the no-module check, the extension corpus with private access and the effective-annotation checks, both on the JVM and in a native image, and the five cross-module annotation scenarios passed. The last check step, the private-access scenarios, stopped at its first sbt call; the step's environment shows `JAVA_HOME` set to a JDK 17 that the preceding scala-cli setup step had installed, which is the likely cause (not verified). The annotation scenarios name no generator run on Linux, where E-31 names them on Windows, while every edit was visible and every incremental result equalled a clean build. Job `windows-latest` passed every step up to the annotation scenarios; that step ran from 01:26 until the job's 90-minute limit cancelled it at 02:35, so neither scenario step completed on Windows in CI. |
| E-34 | poc | Phase 1 completion (`docs/phase1/completion.md`, evidence in `docs/phase1/completion-evidence/`; first round on branch `claude/phase1-completion-070ade` at `bb553fc`, second round in its section 13, merged into `master` as `351153b`): the SPI entry points `update`, `constructWithDefaults`, `invokeWithDefaults`, `newArray` and `enumCase`; by-name parameters through `ByNameCall`; modifiers, parameter lists, companion links, inherited members, classes nested in objects and enum cases; `resolveMethod`; the error model; deterministic queries and concurrent first access from 32 threads; the 1,000-member class and the 10,000-class module; error isolation; a corpus run over scala-library 3.9.0, scala3-compiler 3.9.0 and scalatest-core 3.2.20 (4,710 classes, generated code compiles); an allocation test of the descriptor layer. 46 phase-1 checks with identical lines on the JVM and in a native image; every check of the repository green on Windows; incremental scenarios 23 of 24 (s4b). Synthetic module: 49.7 lines and 4,481 bytes of class file per class, clean build 2.23 times plain compilation with the generator's sbt task and 1.53 (1.37 to 1.61) with its own time, edit 2.46 s, native growth 11,839 bytes per class (worst case 11,879), JVM bootstrap +3.4 ms, native 1.70 ms. In the first round modules declared ABI 2, 3 or 4 by content; the second round merged `master` with the CI fix of E-35, made every module declare ABI 3 and the runtime accept exactly 3, moved the incremental scenarios and the ABI run into a CI job `scenarios`, and repeated the verification with `-Batch`: static checks 16 of 16, scenarios 10 and 11 pass, scenarios 1 to 9 give 23 of 24 (s4b), ABI compatibility passes. Eighteen deviations with proposed corrections. |
| E-35 | ci | GitHub Actions run 46812879857 of pull request #1 (branch `claude/ci-scenario-steps`, head `36e4242`, merged into `master` as `6a49d3c`): the workflow resets `JAVA_HOME` and `PATH` to GraalVM after the scala-cli setup, and runs both scenario scripts with one `sbt --server -batch` process per call through `scripts/SbtClient.ps1`, because on GitHub's Windows runner the thin client never got its server started (run 46802675209). Both jobs green; the annotation scenarios a1 to b3 with the restore check and the private-access scenarios p1, p2, s1 and s2 report `PASS` on `ubuntu-latest` and `windows-latest`. |
| E-36 | ci | GitHub Actions run 46831528796 on `master` at `36518da` (2026-12-02), the first run of the workflow with the jobs and steps of E-34: `checks` on `ubuntu-latest` and `windows-latest` (every step of E-35's workflow, plus the phase-1 checks of descriptors, members and the error model, concurrent first access, the allocation test under the Graal JIT and C2, and error isolation, each on the JVM and, where it applies, in a native image), `scenarios` on both systems (the incremental scenarios of 14.3 and the ABI compatibility run against `591cabe`), and `size-and-corpus` on `ubuntu-latest` (the 10,000-class module and the corpus run). All five jobs green. |
| E-37 | poc | Phase 1b (`docs/phase1/phase1b.md`, evidence in `docs/phase1/phase1b-evidence/`, merged into `master` as `61a608c`, final code `45997de`): `fields` and `Field`, `sealedChildren`, `TraitDescriptor`, `Property.constructorParameter` and `typed[W]`, with three extension records of format 2 that are written only where the model differs from a rule the codec derives; no change to the SPI, the dispatch contract, the ABI (3) or the format version (2). Checks 47 to 51 and every suite with identical lines on the JVM and in a native image, with Scala 3.9.0 and 3.10.1; the generator on the 3.10.1 inspector writes byte-identical golden files after one fix (update ranges bounded by 2,048 locals, for 3.10.1's ASM). `InaccessibleMemberException` existed only in the AP0-R spike; a unit test pins its absence. A realistic module (`scripts/GenerateRealistic.java`: 1,088 classes, 17,659 members, 16.2 per class, a domain mix with private access, overrides, arrays, defaults, enums, nested classes) beside the synthetic one: native growth 26,266 bytes per class on it against 11,957 to 11,982 on the synthetic module, of which the metadata alone (with metadata minus the application made reachable) is 408 and 385 to 387 bytes per member, 341 at the margin of a two-size fit. A runtime collection type, instantiated only on a path that metadata reaches, once cost about 1.2 KB per synthetic class. CI gains a `scala-next` job (Linux, static checks with 3.10.1) and the realistic module's registry dump; not run when the report was written. Twelve deviations with proposed corrections. |
| E-38 | ci | GitHub Actions run 46860175227 on `master` at `61a608c` (2026-12-02), the first run of the workflow with the steps and jobs of phase 1b (E-37): `checks` on `ubuntu-latest` and `windows-latest` with checks 47 to 51 in the phase-1 checks and the codec suite in the unit tests, `scenarios` on both systems, `size-and-corpus` on `ubuntu-latest` with the realistic module's class sizes and registry dump on the JVM and in a native image, and `scala-next` on `ubuntu-latest` with Scala 3.10.1: compile and unit tests, the golden test against the 3.9.0 oracles, the 1,000-member class, scans and agent trace, conformance, the synthetic module, the extension corpus with private access and effective annotations, and the phase-1 and phase-1b checks with concurrency, allocation and error isolation, on the JVM and in a native image. All six jobs green; every step ran, except the Linux toolchain step on Windows. |
| E-39 | poc | The rename of Q-1 (`docs/rename-q1.md`, evidence in `docs/rename-q1-evidence/`, branch `claude/rename-q1-945b19`, code `f9b8125` and, with the decision on Q-35, `1812e42`): packages from `anjunar.reflection` to `com.anjunar.scalaee.reflection`, with every name generated code links against and the runtime looks up (module package, `Modules`, service files, anchor, directives); artifacts, module directories and project ids to `scala-ee-reflection-api`, `-runtime`, `-compiler` (`scalaEeReflectionApi`, …); organisation, module ids and format headers unchanged; ABI 3 kept. Every check of the repository green on Windows with Scala 3.9.0, from a clean build with private action caches: unit tests, golden test, forbidden-API scans, agent trace, conformance and the extension, annotation and phase-1 checks on the JVM and in a native image, registry dumps, calls, no-module check, concurrency, allocation, isolation, both size limits, the corpus run, the realistic module, and the incremental, annotation, private-access and ABI scenario scripts (`-Batch`); the static checks also with Scala 3.10.1. Against `master` at `2a6ab68`, run the same way: every result file of the static checks, the conformance lines and the registry dumps of the fixture, the synthetic and the realistic module included, is equal after the rename is applied to `master`'s text and measured times are left out; the golden oracles differ from `master`'s renamed text only in the checksums of the five encoded texts that carry a framework symbol and their byte counts (+12 each). A runtime and a module from different sides of the rename do not find each other (service name), checked against `2a6ab68` and `591cabe`. The generated class file per class of the synthetic module grows by 24 bytes to 4,505, 5 over the budget of 14.4: every generated class names `ClassMetadata` twice in its constant pool, as superclass and in a `Signature` attribute that Scala 3 writes for every class with a superclass other than `Object`; nothing else in the class files changed apart from the TASTy identifier. After the decision on Q-35 (`1812e42`) the plugin's passes compile generated code with `-Xno-generic-signatures`: 4,397.9 bytes per class with Scala 3.9.0 and 3.10.1, 107 fewer, with only the `Signature` attributes gone; every check above repeated on that code with the same results, every result file identical apart from times. |
| E-40 | poc | Phase 2 (`docs/phase2/report.md`, evidence in `docs/phase2/evidence/`, branch `claude/phase2-2d6400` cut from `00a4d67`, code `24ad2cb`, `61a2272`, `bba3af1`, merged into `master` as `7a682cf`): TASTy experiments first (sites of annotations on constructor `val`s with and without target meta-annotations, which are recoverable from the type of the annotation tree's `New`; annotations of type parameters; the block form of out-of-order named arguments; arrays, varargs, enum cases, objects and unfolded `final val` references; default-getter bodies only for classes of the same inspector run; meta-annotations of library classes; the class-file reader's view of Java classes). Built: `Annotation.data`, `site`, `targets` and `metaAnnotations` with ten sites including `Constructor`; every argument form of 8.6 with a structural value and a typed instance; known defaults recorded on the annotation class's descriptor; meta-annotations stored once per annotation class with a descriptor and once per using module for one without; `metaAnnotatedWith` from the module indexes; annotations of type parameters; `@reflect` with R115 and R102 as errors; Java annotations listed by the generator; Java classes, interfaces, enums and records from their class files with constructors, methods, bean properties, record components, fields, static members on a companion with a marker instance, and enum constants. Format 2 gains extension records `x s`, `x t`, `x q`, `x g`, `x w`, `x k`, `x j` and, in the index, `x m`; no change to the generated-code SPI, the ABI (3) or the format version (2). 24 phase-2 checks with identical lines on the JVM and in a native image; the phase-2 golden test, scan and negative check; every existing static check, with result files equal to `master`'s apart from the expected additions, and the incremental (23 of 24, the known `s4b`), annotation, private-access and ABI scenarios; the static checks and the phase-2 checks also with Scala 3.10.1, the golden output byte-identical. The corpus run was not part of the verification. **Addendum** (section 17, code `1e49e68`, merged into `master` as `e1b6f6c`): after the merge, CI's corpus run failed with twelve type errors in generated code for `@specialized` on type parameters, because the extractor assumed that every occurrence calls the primary constructor with one parameter list; the fix names the arguments after the constructor the occurrence calls and generates a typed instance only where the generated call selects that constructor, otherwise R102. A new fixture `p2.Overloads` with check 25 and the negative check cover it; locally on Windows the corpus run passes (scala-library 719 generated sources, 0 errors, 137 R102 instead of 125), the phase-2 golden test, negative check and scan pass with Scala 3.9.0 and 3.10.1, every static step passes with result files equal to those before but for the expected changes, and the generated code of every existing fixture is byte-identical. Proposal P8 (decided). The incremental scenarios were not run again. Budgets against `master` measured alternately under load from other sessions: sizes and bootstraps met (4,398 bytes per class; 387 and 409 bytes of metadata per member), the clean-build ratio 1.72 in the median against `master`'s 1.58, the edit cycle 6.1 s for both and not judged. CI steps written, not run when the report was written. Fifteen deviations and, with the addendum, eight proposals (P1 to P8, decided as proposed). |
| E-41 | ci | GitHub Actions run 46948368868 on `master` at `e1b6f6c` (2026-12-02), the first run with the fix of section 17 of the phase-2 report (E-40): `checks` on `ubuntu-latest` and `windows-latest` with the phase-2 golden test, scan and `@reflect` negative check and the phase-2 checks and registry dump on the JVM and in a native image; `scenarios` on both systems; `size-and-corpus` on `ubuntu-latest` with the 10,000-class module, the corpus run over scala-library, scala3-compiler and scalatest-core, and the realistic module; `scala-next` with the phase-2 checks under Scala 3.10.1. All six jobs green. The run before it, 46933626640 on `7a682cf`, had failed in the corpus run (14.2). |
| E-42 | poc | Phase 3 (`docs/phase3/report.md`, evidence in `docs/phase3/evidence/`, branch `claude/phase3-8eaccc` cut from `00a4d67`, merged with phase 2 twice, final code `5441133`, merged into `master` as `72d36b5`): `sbt-scala-ee-reflection` as its own module, published as `com.anjunar:sbt-scala-ee-reflection`, with eight scripted tests (`basic`, `cache`, `annotation-hash`, `export-jars-false`, `publish`, `scope-annotated`, `adopt`, `three-levels`) and the sample `samples/hello`; the generator's output as one deterministic archive declared by the cached task and extracted by an uncached one (declaring the outputs 9.4 s → 12 ms, the edit cycle 2.56 → 2.29 s; the clean build no faster on Windows, because `managedSources` is now the first reader of the new files, at about 7 ms per file); build manifests (`scala-ee-reflection-manifest 1`) replacing the `$$Reflection` probe, with SHA-256 hashes of copied annotations and R120; the module list of linked programs (`--module-list`, `ReflectLink`) and the Scala.js and Scala Native variants of `Discovery`; a link check with `fastLinkJS` and `nativeLink`, 164 lines identical on the JVM, Node.js and natively; all scenario steps of 14.3, scenario 4 across modules for the first time, scenario 9 with a defined behaviour; a three-level build and adopted classes on the JVM, R123; `exportJars := false`, publishing to a Maven directory, a second disk cache store, BSP at the protocol level; `reflectionScope` `All` and `Annotated`, globs, `@unreflected` on classes, R122; `reflectionReport`; the no-module lookup naming the plugin on the JVM and in a native image; P6 (a carrier TASTy file) and P7 of phase 2; R115 limited to annotation classes. Every static check green on Windows with Scala 3.9.0 after the second merge, the static set with 3.10.1 before it; the corpus run passes. Budgets of 14.4 before (`7a682cf`) and after (`5794494`) from detached snapshots, all met. Probes for Q-13 (one TASTy file 69 ms, all 2,127 ms) and Q-18 (the `$$Reflection` TASTy files 37 to 46 % of a module's JAR). Not built: the run-time rules of 9.6, `@unreflected` on members. CI changed (jobs `plugin`, `link-check`, `determinism`, steps in `checks`), not run when the report was written. Fourteen deviations and four proposals for the owner (Q-3, Q-13, Q-17, Q-18). **Follow-up** (section 16, branch `claude/phase3-followup`, merged into `master` as `cac4651`): Q-18 built (no `$$Reflection` TASTy in the JAR, the synthetic module's JAR 37 % smaller); Q-17 built (R111 an error for the module's own TASTy, `compile` runs the pass, `--own-unreadable` for the corpus run); the run-time rules of 9.6 built (fingerprints of adopted classes in `x a` index records, strict mode by system property, the warning on standard error, registry errors thrown as they are); the sample step's evidence path fixed. Tested by the new scripted test `stale-tasty`, the fixture `ap0/duplicates` with ten checks on the JVM and in a native image, codec and assembly suites, and on the final commit every static check, the corpus run and the isolation check; not run for it: the static set with Scala 3.10.1 and the measurements. |
| E-43 | ci | GitHub Actions run 46961188734 on `master` at `72d36b5` (2026-12-02), the first run with the jobs and steps of phase 3 (E-42). Passed: `checks` on `ubuntu-latest` and `windows-latest`, with the no-module lookup and the digests of the generated files; `scenarios` on both; `size-and-corpus`; `scala-next`; `link-check`, the link check on Linux; `determinism`, which found the 1,150 generated sources and 18 generated resources identical on Linux and Windows and listed 16 second-pass class files that differ, without failing. In `plugin` the eight scripted tests passed on both systems and the step of the sample build failed on both, in its script (a relative evidence path, fixed in `c64b1db`). The run as a whole failed; it is cited for the jobs and steps that passed. |
| E-44 | ci | GitHub Actions run 46975607758 on `master` at `cf90778` (2026-12-02), the first run with the follow-up of phase 3 (E-42, section 16): all ten jobs green. `checks` on `ubuntu-latest` and `windows-latest` with the duplicate descriptors of 9.6 on the JVM and in a native image, the no-module lookup and the digests of the generated files; `scenarios` on both; `size-and-corpus` with the corpus run; `scala-next`; `plugin` on both, the scripted tests and the external sample build; `link-check`; and `determinism`. |
| E-45 | poc | Phase 5 (`docs/phase5/report.md`, evidence in `docs/phase5/evidence/`, branch `claude/phase5-6846b5` cut from `cf90778`, code `e690c4a` to `8301fe0`, merged into `master` as `a6944ac`): AP0-P's runtime rewritten onto ABI 3 in `scala-ee-reflection-runtime` and the interception API in `scala-ee-reflection-api`, with `ObjectMethods.TargetToString`, `ProxyFactory.proxyability` and `shapeFor`; the call sites in the JVM-only SPI class `spi.ProxyModule`, generated as `Proxies` per module and found through `ServiceLoader` on first use; key tables as full JVM method descriptors (`x b`), the proxyability of traits (`x p`, `x q`) and the module's shapes (`x s`) as format-2 extension records, manifest lines `p` and `q`; shape requests through `@proxied`, transitive and inherited, and `reflectionProxyShapes`; `reachability-metadata.json` per module; R130 to R135; the generic-array rule of 10.5 generated for the first time. Checks: AP0-P's 1 to 10 and four new ones, 14 of 14 on the JVM and in a native image, images with call sites only, JSON only and neither; the key tables against `Class.getMethods()` over the fixture corpus; a negative check per diagnostic; the agent trace; the link check with a proxied trait, 249 lines; a cross-version probe of runtimes and modules before and after. Every check of the repository green on Windows with Scala 3.9.0, the static set with 3.10.1; the corpus run after a fix for wildcard arrays it found. Measurements beside AP0-P on one day: the overhead, allocation, first use and size per shape of 11.8; the budgets of 14.4 met before and after, the realistic module in three builds each. Not met as first stated: allocation with three interceptors on C2 (120 bytes of contexts) and the native path without interceptors, 0.35 ns over AP0-P's old figure. CI changed, not run when the report was written. Twelve deviations and nine proposals, decided on 2026-12-03 as recommended. **Follow-up** (section 17, branch `claude/phase5-followup`, merged into `master` as `bb60b0b`): `@proxiedResult` and `@proxiedParameter` with R136 and R137, `@proxiedResult` taking precedence over `@proxied` on a member, and `@proxied(optional = true)` with R130 as an info when every route is optional; checks 15 and 16, the negative check with 29 diagnostics; decision 2 (b) built and reverted, because the JDK passes the same `Method` to both proxy methods of one key, which `KeyTableSuite` now pins; no SPI, format or runtime change. Every static check with Scala 3.9.0 and 3.10.1, the scenarios, the corpus run and the scripted tests pass on Windows; the budgets not measured again. |
| E-46 | ci | GitHub Actions run 47007701403 on `master` at `f40e476` (2026-12-03), the first run with the steps of phase 5 (E-45): all ten jobs green. `checks` on `ubuntu-latest` and `windows-latest` with the proxy diagnostics, the key tables against `Class.getMethods()`, the 14 proxy checks on the JVM and in native images with call sites only, JSON only and neither, and the agent trace; `scala-next` with the same tasks under Scala 3.10.1; `scenarios`, `size-and-corpus` with the corpus run, `plugin` with the sample, `link-check` with a proxied trait, and `determinism`. |
| E-47 | ci | GitHub Actions run 47034724566 on `master` at `90d9d9c` (2026-12-03), the first run with the follow-up of phase 5 (E-45, section 17): all ten jobs green, with the proxy diagnostics, the key tables, the 16 proxy checks on the JVM and in native images with call sites only, JSON only and neither, and the agent trace on `ubuntu-latest` and `windows-latest`, the phase-5 checks with Scala 3.10.1, the corpus run, the scripted tests and the sample, the link check, the scenarios and `determinism`. |
| E-48 | poc | The Scala.js core (`docs/platforms/scalajs-core.md`, evidence in `docs/platforms/scalajs-core-evidence/`, branch `claude/scalajs-core-882ad1` cut from `90d9d9c`, code `68d416d` to `ce02d5d`, merged into `master` as `433a6b2`): the Scala.js and Scala Native rows of api and runtime published; the plugin on Scala.js projects, with the runtime in compile scope on Scala.js and Scala Native because the linkers read `Compile / fullClasspath`; the sample `samples/hello-js` and the scripted test `reflection/scalajs`; `ap0JsCore/jsConformance`, seven suites on the JVM and on Node.js with `fastLinkJS` and `fullLinkJS`, identical but for seven pinned lines and with identical registry dumps; property-shaped members; constant types of every kind on Node.js and `Type.toString` by kind; `@static` fields not readable on Scala.js, after a reproduced Scala 3 back-end defect; check mains that throw instead of `System.exit`; growth per class with `fullLinkJS` 4,507 bytes raw, 237 with gzip, 113 with brotli; the CI job `scalajs-core`. Every existing check passes on Windows, with Scala 3.10.1 for the `scala-next` steps; CI not run when the report was written. Eleven deviations and seven proposals, decided on 2026-12-03 as proposed. |
| E-49 | ci | GitHub Actions run 47065376038 on `master` at `04d60c4` (2026-12-03), the first run with the job `scalajs-core` (E-48): all eleven jobs green. `scalajs-core` on `ubuntu-latest` ran `jsConformance` on the JVM and on Node.js with `fastLinkJS` and `fullLinkJS`, `jsSize` and the sample `samples/hello-js` in 6 minutes; `plugin` ran the ten scripted tests and `samples/hello` on Linux and Windows; `checks`, `scenarios`, `size-and-corpus`, `scala-next`, `link-check` and `determinism` as before. |
| E-50 | poc | Generated proxies for traits and classes, milestones 1 to 6 (`docs/proxies/generated-proxies.md`, evidence in `docs/proxies/evidence/`, experiments in `docs/proxies/milestone1/` to `milestone3/`; branch `claude/generated-proxies-4e08e0` cut from `607d1e6`, `master` merged twice, head `1f1cd00`, merged into `master` as `0d22ece`): milestone 1 showed on the JVM, in a native image, on Scala.js and on Scala Native that every generated subclass runs the superclass's constructor and body, so delegating class proxies with placeholders fail or corrupt state unless construction is proven inert, and stopped for the owner's decisions D1 to D5, taken as recommended. Milestones 2 to 6: trait proxies `Proxy$<n>`; S4 `Intercepted$<n>` and S5 with the build-time inertness check, R138 and R139; the JDK-proxy machinery removed, ABI 4, no `java.lang.reflect`, no reachability metadata, no service file; the phase-5 suite 20 of 20 on the JVM and in a native image without metadata, 19 of 20 on Node.js and natively with declared differences; `jsConformance` with eight suites; the link check 249 lines on three platforms; measurements before (`04d60c4`) and after (`cbea661`) of 11.8; verify-static, the scripted tests, both samples and the corpus run on Windows. In CI on Linux and Windows: E-52. |
| E-51 | poc | Phase 4, milestones 1 to 4 (`docs/phase4/report.md`, evidence in `docs/phase4/evidence/`; branch `claude/phase4-e7aa20` cut from `claude/generated-proxies-4e08e0` at `cbea661`, `master` merged, head `175e8a0`, merged into `master` as `a0f5bba`): the conformance algebra in shared code; the compiler as oracle over 52,900 ordered pairs without disagreement, on the JVM and on Node.js (`oracleCheck`); `TypeToken` for 16 forms on the JVM, in a native image and on Node.js; the type document `anjunar-types 1` and `MetadataModule.types`; `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates`, `unify`; `--signature-skeletons`, measured on the corpus and the realistic module; the phase-4 checks (59) and suite on Node.js; every budget of 14.4 before and after with the processor affinity `0xFFFF`, after `ff2e371` removed new collection types from the runtime path that had put the synthetic module at 450.4 bytes per member. Milestones 5 to 7 not built; four of six criteria met. In CI on Linux and Windows: E-52. |
| E-52 | ci | GitHub Actions run 47146317219 on `master` at `5345ed4` (2026-12-03), the first run with the generated proxies (E-50) and phase 4 (E-51), after local verification (verify-static 24 of 24, the corpus run): all eleven jobs green. `checks` on `ubuntu-latest` and `windows-latest` with the proxy diagnostics and the negative module's generated proxy classes compiled, the proxy conformance on the JVM and in a native image without reachability metadata with the agent trace, and the phase-4 checks on the JVM and in a native image; `link-check` with `phase5Platforms` on Scala.js and Scala Native and `oracleCheck` on the JVM and Node.js; `scalajs-core` with `jsConformance`, the phase-5 and phase-4 suites included; `scenarios` on both systems with the ABI run against `607d1e6` (ABI 3); `scala-next` with the phase-5 checks under Scala 3.10.1; `plugin` on both systems; `size-and-corpus` with the corpus run; `determinism`. |

## Appendix B — Sources

* Proof-of-concept reports in this repository: `docs/ap0/runtime-half.md`, `docs/ap0/sbt-wiring.md`, `docs/ap0/report.md` with `docs/ap0/evidence/`, `docs/ap0/proxy-poc.md`
* Phase 1 and AP0-R reports in this repository, each with its evidence directory: `docs/phase1/abi2.md`, `docs/ap0r/prestudy.md`, `docs/platforms/spike.md`, `docs/ap0r/prototype.md`, `docs/ap0r/decision-rule.md`, `docs/phase1/spi-finalisation.md`, `docs/ap0r/q10-private-access.md`, `docs/phase1/annotations-and-private-access.md`, `docs/phase1/completion.md`, `docs/phase1/phase1b.md`, `docs/rename-q1.md`, `docs/phase2/report.md`, `docs/phase3/report.md`, `docs/phase5/report.md`, `docs/platforms/scalajs-core.md`, `docs/platforms/scala3-static-scalajs-issue.md` (the draft of the upstream issue of P5 of the Scala.js core), `docs/proxies/generated-proxies.md` with `docs/proxies/milestone1/` to `milestone3/`, `docs/phase4/report.md`
* Corpus libraries of E-34, from the local Coursier cache: `org.scala-lang:scala-library:3.9.0`, `org.scala-lang:scala3-compiler_3:3.9.0`, `org.scalatest:scalatest-core_3:3.2.20`
* Pull request #1, the CI fix of E-35: <https://github.com/anjunar/scala-ee-reflection/pull/1>
* CI runs of this repository: <https://github.com/anjunar/scala-ee-reflection/actions>; the runs of E-32, E-33, E-35, E-36, E-38, E-41, E-43, E-44, E-46, E-47, E-49 and E-52: <https://github.com/anjunar/scala-ee-reflection/actions/runs/46687997852>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/46784417140>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/46812879857>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/46831528796>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/46860175227>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/46948368868>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/46961188734>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/46975607758>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/47007701403>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/47034724566>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/47065376038>, <https://github.com/anjunar/scala-ee-reflection/actions/runs/47146317219>
* GitHub Actions used by the workflow (READMEs and `action.yml`): <https://github.com/actions/checkout>, <https://github.com/graalvm/setup-graalvm>, <https://github.com/sbt/setup-sbt>, <https://github.com/actions/upload-artifact>
* The CDI draft, `scala-ee-cdi/docs/ARCHITECTURE.md` in the owner's separate repository, section 14 (requirements RR-1 to RR-29 on Reflection), read by phase 5 (E-45) and for revision 11, RR-23 to RR-29 included (11.9); JMH 1.37 through sbt-jmh for the proxy benchmarks (E-45)
* GraalVM issues met by the AP0-R pre-study (cited there, not reproduced except where it says so): oracle/graal#14824 on bridges and method registrations <https://github.com/oracle/graal/issues/14824>; oracle/graal#14445 on method handles in a native image <https://github.com/oracle/graal/issues/14445>; quarkusio/quarkus#58196 on members that a type entry makes visible but not invocable <https://github.com/quarkusio/quarkus/issues/58196>; oracle/graalvm-reachability-metadata#10117 on conditions combined with bulk flags <https://github.com/oracle/graalvm-reachability-metadata/issues/10117>
* JEP 416 (core reflection with method handles), JEP 358 (helpful `NullPointerException` messages), JEP 500 (final fields): <https://openjdk.org/jeps/416>, <https://openjdk.org/jeps/358>, <https://openjdk.org/jeps/500>
* Scala 3 reference, type class derivation (the `derives` clause of ADR-027): <https://docs.scala-lang.org/scala3/reference/contextual/derivation.html>
* Scala.js: <https://www.scala-js.org/>; its standard-library and sbt-plugin artifacts on Maven Central (`org.scala-js:scalajs-scalalib_2.13`, `org.scala-js:sbt-scalajs_sbt2_3`)
* Scala Native: <https://scala-native.org/>; setup requirements in `docs/user/setup.md` of <https://github.com/scala-native/scala-native>; the `ServiceLoader` handling of its `tools_3` 0.5.13 sources, quoted in the spike's evidence
* LLVM releases (installed through `winget install --id LLVM.LLVM --exact`): <https://github.com/llvm/llvm-project/releases>
* JMH 1.37 through sbt-jmh 0.4.8: <https://github.com/openjdk/jmh>, <https://github.com/sbt/sbt-jmh>
* Scala releases: <https://www.scala-lang.org/download/all.html>
* Scala 3.9 LTS announcement: <https://scala-lang.org/news/3.9/>
* JDK compatibility of Scala: <https://docs.scala-lang.org/overviews/jdk-compatibility/overview.html>
* TASTy inspection reference: <https://docs.scala-lang.org/scala3/reference/metaprogramming/tasty-inspect.html>
* Scala 3 compiler sources (main, and tag 3.9.0 for `Quotes.scala`): <https://github.com/scala/scala3> — `compiler/src/dotty/tools/dotc/Compiler.scala`, `core/classfile/ClassfileParser.scala`, `sbt/ExtractDependencies.scala`, `library/src/scala/runtime/LazyVals.scala`, `library/src/scala/quoted/Quotes.scala`, `tasty-inspector/src/scala/tasty/inspector/TastyInspector.scala`
* tasty-query: <https://github.com/scalacenter/tasty-query>
* sbt downloads: <https://www.scala-sbt.org/download/>
* sbt 2 announcement: <https://scala-lang.org/blog/2026/06/29/sbt2.html>
* sbt 2.x change summary: <https://www.scala-sbt.org/2.x/docs/en/changes/sbt-2.0-change-summary.html>
* sbt 2.x caching: <https://www.scala-sbt.org/2.x/docs/en/concepts/caching.html>
* sbt2-compat: <https://scala-lang.org/blog/2026/03/02/sbt2-compat.html>
* Incremental compilation of Scala 3 (background, from a search summary): <https://eed3si9n.com/incremental-compilation-of-scala3/>
* GraalVM release notes: <https://www.graalvm.org/release-notes/25.1/>, <https://www.graalvm.org/release-notes/25.2/>, <https://www.graalvm.org/release-notes/25.3/>
* Native Image reachability metadata: <https://www.graalvm.org/latest/reference-manual/native-image/metadata/>
* Native Image class initialization: <https://www.graalvm.org/latest/reference-manual/native-image/optimizations-and-performance/ClassInitialization/>
* Oracle on GraalVM and the Java release train (from a search summary): <https://blogs.oracle.com/java/post/detaching-graalvm-from-the-java-ecosystem-train>

## Appendix C — Change log

| Version | Date | Change |
|---|---|---|
| 0.1 | 2026-12-01 | Initial draft. |
| 0.2 | 2026-12-01 | Platform decision ADR-021: contextual references are explicit (`Context[T]`); no client proxies, no delegating proxies for classes, no lazy-loading proxies. New goal G11 (explicit over transparent) and non-goal N10 (no Jakarta EE API compatibility). Delegating trait proxy and `ProxyFactory.newDelegating` added; interceptor chains are not thread-bound. Revised: 1, 2, 3.4, 11, ADR-013, 16, 18, 19. Q-5 and R11 closed; Q-15 opened. |
| 0.3 | 2026-12-01 | ADR-022: Scala annotations only; Java annotations are not modelled; own meta-annotation `@inherited`; `@reflect` annotation classes are checked at build time. ADR-016 superseded, bytecode analysis removed from the hybrid, `Annotation.origin` removed, non-goal N11 added. Revised: 1, 2, 3.1 to 3.3, 8, 12.1, ADR-011, 16, 18, 19. A-9, A-10, R5, Q-4 and Q-9 closed. |
| 0.4 | 2026-12-01 | Platform decision ADR-023: JDK interface proxies as the only proxy mechanism; supersedes ADR-021 (`Context[T]` withdrawn) and ADR-013. Section 11 rewritten (pipeline, `Method` mapping, proxy shapes, support matrix, run-time API); no generated proxy classes. ADR-007 and G3 restated as precise run-time guarantees; G11 now "use the platform, build only what is missing"; N5 and N10 revised. SPI: `newProxy` removed; key tables and `newProxyInstance` call sites added. Native strategy 13.2 extended by proxy registration. New proof of concept AP0-P (17.9); phase 5 reduced to M and back on the critical path. Experiment E-18 added. R14 to R19, A-13 to A-15 and Q-16 added; Q-11, Q-12 and Q-15 closed. |
| 0.5 | 2026-12-01 | Revised after AP0 and AP0-P (17.10). ADR-024: specifications and module index as encoded text, ABI 2; supersedes ADR-017. Initial budgets set in 14.4. ADR-023 confirmed with additions: representation rules at the proxy boundary, `Member` in the interception API, key derivation and shape rules; Q-16 closed. 12.1 rewritten from the verified wiring, with the Zinc analysis attached to the class directory. By-name arguments are `Function0`, passed through `ByNameCall`. Module id includes the organisation; anchor provider; `AnnotationData`, `Type.Bound`, definition of `baseTypes`; conversion rules for repeated parameters and constructor type parameters; ADR-007 reworded; coding rules of 13.1 extended; diagnostic codes. Sections 1, 4.4, 10.1, 11.2 to 11.7, 12.1 and 16 rewritten; 10.9, 11.8 and 17.10 added. New: R20 to R22, A-16 to A-19, Q-17 to Q-19, E-19 to E-22. Resolved: A-1 to A-5, A-13 to A-15. |
| 0.6 | 2026-12-01 | Project renamed from Anjunar Reflection to Scala EE Reflection (`scala-ee-reflection`): title, product name, header of generated files, layout. Packages, organisation and artifact names unchanged (Q-1). No change of content. |
| 0.7 | 2026-12-01 | ADR-025: effective annotations across classes, traits, override chains and parameters, with provenance; new section 8.7. `declaredAnnotations` added and `annotations` made effective (7.2); `Annotation.source` and `isInherited` (8.1); `@inherited` replaced by `@notInherited` (5.3, 8.5, ADR-022 revised); `declaredAnnotatedWith` added (9.4); R23, Q-20, E-23; phase-2 criteria revised. Results of ABI 2 and AP0-R not yet folded in. |
| 0.8 | 2026-12-01 | ADR-026: generated dispatchers stay the only execution backend; the reflective backend of AP0-R is not offered (decision of the project owner after the comparison in `docs/ap0r/decision-rule.md`). ADR-027: private and protected members through `derives PrivateAccess`, revising ADR-008 and 10.6; Q-10 closed; 16.6 adjusted. N6: Scala.js and Scala Native are goals after 1.0. Measurements of phase 1 and AP0-R not yet folded into sections 4 to 14. |
| 0.9 | 2026-12-02 | The reports of phase 1 and AP0-R (E-24 to E-31) and two CI runs (E-32, E-33) folded in; history kept to ADR status notes, 17.10, 18.1 and this log. **1:** status, two rows of the bets table, items 8 to 10, risks and next step. **2.3, 3.1, 3.2:** measured invocation speed and size; Scala.js, Scala Native and JMH rows; execution through Java reflection evaluated. **4.4:** the generated form with dispatch on `AnyRef` and the compact encoding, from the golden file. **4.5:** fallback for platforms without `ServiceLoader`. **5:** `PrivateAccess`, `internal.Discovery`, `ModuleList` in modules and packages; ABI 2 and 3 and the content-dependent version (5.4). **6:** `Type.Constant` with a kind; state of the conversion; erasures (6.9). **7:** `visibility` and `isAccessible`; private members only with the opt-in; error model; publication of views. **8:** the deviations D1, D2 and D6 of E-31: copies into every inheriting class, sites not recorded yet, setter chains not followed, the `$$Reflection` lookup; conformance and staleness as built; Q-20 answered. **9.2, 9.3, 9.7:** artifacts, discovery seam per platform, ABI range, loader cast, the module-class limit. **10.1:** the SPI as built: no type parameter, `AnyRef` targets, `accessorLayout`, `ModuleList`, the proxy call sites in a JVM-only class. **10.2, 10.3:** reflective dispatch rows; where and in which order arguments are checked, the argument array, `null` for value classes, by-name state, platform notes. **10.6:** private access as built. **10.7:** range splitting and limits as measured. **10.9:** format, integrity, round trip, decoding, extension records. **11:** state of AP0-P; the `Array[ValueClass]` key rule. **12:** cache key over the dependency classpath; cost of declaring outputs; serialised loader copies; sbt 2 properties; incremental rules (s5a, private members); determinism across operating systems; options; R108. **13:** renamed "Native Image and platform compatibility"; rules 9 and 10; scans; new 13.7 on Scala.js and Scala Native. **14:** codec and registry-dump tests; state of CI; scenarios 10 and 11; budgets measured with verdicts; invocation and memory numbers. **15:** status notes on ADR-005 to ADR-008, ADR-018, ADR-019 and ADR-023 to ADR-027; no accepted ADR's content changed. **16:** R1, R3, R7 to R9, R12, R13, R17 and R20 to R23 revised, R24 and R25 added; 16.2 extended; A-16 narrowed, A-17 resolved, A-20 to A-23 added; Q-2, Q-13 and Q-14 revised, Q-19 and Q-20 closed, Q-21 to Q-29 added; 16.6 extended. **17:** AP0's conditions marked. **18:** done and remaining per phase; new 18.1. **19:** criteria marked met or open. **Appendices:** E-24 to E-33, the evidence kinds `rec` and `ci`, the reports' sources. |
| 0.9, revision 2 | 2026-12-02 | The owner's decisions on Q-14 and Q-21 to Q-29 applied, and the completion of phase 1 (E-34) and the CI fix of pull request #1 (E-35) folded in. **Header, 1:** status at the end of phase 1, bets, risks, next step. **5.1, 5.4, 9.3, 10.1:** ADR-028, one ABI version per generator release (ABI 3; the runtime accepts exactly 3 until 1.0) and the frozen SPI shape; the code still declares versions by content. **7.1 to 7.5:** `ofInstance` for enum cases; `companionClass`, `EnumCase` and the `newArray` rule with `@arrays`; what is not built; `isAccessible` dropped; `updatedAny`; the argument-array rule; types of inherited members; inherited, flattened and protected members, nested objects, enum cases, defaults and update as built; `InaccessibleMemberException` cannot be raised; the error model tested. **8.7:** setter chains not followed; manifest hashes in phase 3. **9.1, 9.4, 9.7:** `@arrays`; deterministic queries, the queries not built, concurrent first access as tested. **10.1, 10.3:** the phase-1 entry points, `ByNameCall`, `DefaultArguments`, `MaxDefaultParameters`; by-name and defaults as built; more reasons for members not dispatched. **10.7, 10.9:** size limits with `update` and `…WithDefaults`; extension records of phase 1. **12.3, 12.5:** R111 for stale TASTy; R109 to R114. **13.7:** the link check decided for phase 3. **14:** golden and fitness layers; state of CI; scenarios; budgets re-based and measured at the end of phase 1; the invocation budgets adopted. **15:** ADR-028 new; status notes on ADR-006, ADR-012, ADR-014, ADR-024, ADR-027. **16:** R1, R2, R4, R7, R9, R13, R20, R21, R23 and R25 revised; 16.2 extended; A-16 revised, A-17 and A-21 resolved; Q-14 and Q-21 to Q-29 closed with the decisions, Q-30 to Q-34 added; 16.6 extended. **17.10, 18, 18.1, 19:** AP0's condition 2; phase 1 done on Windows and what remains; phase-3 items decided; the phase-1 criteria marked met or open. **Appendices:** E-34, E-35 and their sources. |
| 0.9, revision 3 | 2026-12-02 | The owner's decisions on Q-30 to Q-34 applied, and the document aligned with the second round of the phase-1 completion (E-34, section 13 of its report) and with the first CI run of the complete phase-1 workflow, green on Linux and Windows (E-36: 1, 14.2, 14.3, 16.2, R21, A-16, 18, 18.1, 19). **Second round:** every module declares ABI 3 and the runtime accepts exactly 3 (5.1, 5.4, 9.3, 10.1, ADR-028 status); CI with PR #1's mechanism and the jobs `checks`, `scenarios` and `size-and-corpus` (14.2, 14.3, R21, E-34). **Q-30:** `InaccessibleMemberException` removed from 7.5. **Q-31:** the flattening rule and its limits stated as decided (7.4, ADR-012, 16.6); skeleton types for large library ancestors in phase 4. **Q-32:** `newArray` across modules stays with `@arrays`, a build setting only on demand in phase 3 (7.2, 9.1). **Q-33:** new phase 1b with its deliverables and criteria (18, 19); `metaAnnotatedWith` in phase 2, `typeInfo` and conformance-based `subtypesOf` in phase 4 (7.2, 9.4, 18, 19). **Q-34:** stays open; phase 1b measures native growth on a more realistic module, and phase 2 stays within the current budget until then (14.4, R7, 16.4). **1, 18.1:** next step and state. 16.4: Q-30 to Q-33 closed with the decisions. |
| 0.9, revision 4 | 2026-12-02 | The owner's decision on Q-34 applied, and phase 1b (E-37) and its first CI run (E-38) folded in. **Q-34:** the native budget is stated per described member on the metadata alone, at most 450 bytes, measured on the synthetic and on the realistic module in every phase report; total growth, application share and fixed share are reported without a budget; no per-class native budget; the application share left to Q-2 (14.4, R7, Q-2, 16.4; 1, 2.3, the status notes of ADR-018 and ADR-024, 18, 18.1, 19). **7.2 to 7.6:** `fields` and `Field`, `sealedChildren`, `TraitDescriptor`, `Property.constructorParameter` and `typed[W]` as built: the field rules, inherited fields, the order of sealed children, `typed` by type equality until phase 4; `InaccessibleMemberException` never existed outside the AP0-R spike and is pinned absent. **10.7, 10.9:** `update` ranges bounded by 2,048 locals for the ASM of Scala 3.10.1; the derived records `x h`, `x l`, `x p`. **12.3:** the generator on Scala 3.10.1. **14.2, 14.4:** the `scala-next` job and the realistic module in CI, green in their first run (E-38); the realistic module as the second measuring module, the three native executables, the budgets of phase 1b, the readings on application code and on runtime code paid per class. **16:** R7 rewritten; 16.2 extended; A-6 and A-7 hold for 3.10.1; Q-2 revised, Q-34 closed with the decision, Q-30's row annotated; 16.6 extended by `typed`. **18, 18.1, 19:** phase 1b done; what remains of phase 1; the phase-1b criteria met, phase 1's Scala Next criterion met for the static checks, locally and in CI. **Appendices:** E-37, its source, and the CI run E-38. |
| 0.9, revision 5 | 2026-12-02 | The owner's decision on Q-1 applied and the rename that carries it out folded in (E-39): root package `com.anjunar.scalaee.reflection`, organisation `com.anjunar` unchanged, artifacts `scala-ee-reflection-api`, `-runtime`, `-compiler`, sbt plugin `sbt-scala-ee-reflection` in phase 3. **Header, how to read:** the names and their history. **1, 2.2, 3.1, 4.1, 4.2, 4.4, 4.5, 7.1, 7.2, 7.5, 8.7, 10.1, 10.3, 10.6, 10.9, 11.2, 11.6, 12.1 to 12.3, 13.1, 13.2, 13.5, 13.7, ADR-007, ADR-020, ADR-024, 18, 19:** the new package and artifact names where the text describes the current state. **5.1 to 5.4:** modules, planned modules and the dependency diagram with the new names; project ids; the package table with `generated` and the scheme for sibling frameworks; the ABI row: the SPI's package is part of the contract, the rename keeps ABI 3; the build manifest's path. **9.2:** the artifacts of a module under the new paths and the scheme for resource paths (`META-INF/` plus the root package as a path; the native-image path follows the organisation). **12.1, 14.4, 1, 4.5:** the class file per generated class rose to 4,505 bytes with the rename, 5 over its budget; decided on Q-35: the plugin compiles generated code without generic signatures, 4,398 bytes. **16.4:** Q-1 decided; Q-35 (the class-file budget after the rename) raised and decided. **17.2, 17.10:** the repository layout; the final names after the first rename. **18.1:** a row for the rename. **Appendices:** E-39 and its source. The records keep the names of their day. |
| 0.9, revision 6 | 2026-12-02 | Phase 2 folded in (E-40) and the owner's decisions on its proposals P1 to P7 applied, all as proposed; phase 3 left for a later revision. **Header, 1:** status at the end of phase 2, the class-file margin of the risks corrected to 102 bytes, next step. **7.2 to 7.4:** Java classes, interfaces, enums and records as described types, with bean properties, record components, fields, static members on an `ObjectDescriptor` with a marker instance (P5), parameter names, no override references; `ClassKind.JavaAnnotation` never produced (Q-36); a field's annotations are those of site `Field`. **8:** Java annotations listed by the generator; 8.1 `targets`, `AnnotationSite` with the new site `Constructor` (P2), `Type` with phase 4, stable objects as `EnumCase` within format 2 (P1), known defaults and their limit (P3); 8.2 `@reflect` as built (R115); 8.3 defaults, meta-annotations and type-parameter annotations as the front-end provides them; 8.4 sites and targets as built, A-8 verified; 8.5 meta-annotations once per annotation class or per using module (P4), `metaAnnotatedWith`; 8.6 every form built, the unfolded constant reference; 8.7 the site of copies, conformance unchanged. **9.1, 9.2, 9.4:** how Java classes are found, Java-only modules (P6); the index entries of meta-annotations; the old paths of 9.2 named correctly; `metaAnnotatedWith` built. **10.1, 10.9:** the SPI unchanged by phase 2; eight extension records and the derived site rule. **12:** R115 and R116; `reflectionReport` with the Java annotations. **14.1, 14.2, 14.4:** the phase-2 fixtures and their golden test (P7); the phase-2 CI steps and the first run of the phase-2 workflow, which failed in the corpus run; a phase-2 column of the budgets and its native figures. **15:** status notes on ADR-011, ADR-022, ADR-025 and ADR-028. **16:** 16.2 extended; A-8 resolved; Q-36 and Q-37 opened; P1 to P7 listed as decided; 16.6 extended. **18, 18.1, 19:** phase 2 done but for the corpus run, which fails in CI, and the edit-cycle budget; the corpus criterion of phase 1 open again; P6 and P7 in phase 3; 18.1 renamed "State of the work"; the phase-2 criteria marked. **Appendices:** E-40, its source, and the run of E-38 among the CI links. |
| 0.9, revision 6, addendum | 2026-12-02 | The fix of the corpus regression of phase 2 folded in (E-40, section 17; `master` at `e1b6f6c`) and the owner's decision on P8 applied. **8.1, 8.2, 8.6, 12:** argument names follow the constructor the occurrence calls; a typed instance only where the generated call selects that constructor, otherwise structural data and R102; the R102 row. **8.1, 16.4:** P8 decided, not yet built: each occurrence will record its constructor, and `values` will take that constructor's defaults. **1, 14.1, 14.2, 18, 18.1, 19:** the cause of the failed CI run, the fix and its local evidence, check 25; the corpus criterion of phase 1 met again with the green CI run on `e1b6f6c` (E-41). **16.2, 16.3:** a row for E-41; A-16 extended. **Appendices:** E-40 extended by the addendum; E-41 and its link. |
| 0.9, revision 7 | 2026-12-02 | Phase 3 folded in (E-42) and the owner's decisions on Q-3, Q-13, Q-17 and Q-18 applied. **Header, how to read, 1:** status at the end of phase 3, the bets row on sbt 2, next step. **5.1, 5.5:** the plugin module and its artifact, the `projectMatrix` builds, the command line as integration point (Q-3). **8, 8.2, 8.7:** `reflectionReport` built; R115 limited to annotation classes (Q-38); the manifest replaces the `$$Reflection` probe; hashes of copied annotations and R120. **9.1 to 9.4, 9.6:** the carrier TASTy of P6; scope, globs, `@unreflected`, R122 as built; adoption and R123; the manifest rule and format; the module list for linked programs; the no-module message; the run-time duplicate rules not built and in progress. **12.1 to 12.5:** the diagram; the archive instead of the synchronous store, and the first read of the generated sources; the trigger that does not fail `compile`; packaging through products (A-18) and the `$$Reflection` TASTy left out of the JAR (Q-18, in progress); sbt 2 properties; the plugin's keys and what enabling it adds (Q-41); scenario 9 defined and Q-17 (in progress); Q-13; manifests and three levels; determinism; BSP (A-11); the command line; R120 to R123. **13.7:** the link check as built. **14.1 to 14.4:** scripted tests and P7; the jobs `plugin`, `link-check`, `determinism` and the first run with them, which failed only in the sample step of `plugin`; every scenario, scenario 9 defined; a phase-3 column of the budgets, the native figures before and after (Q-40), the clean-build reading corrected. **15:** status notes on ADR-005 and ADR-018. **16:** R1, R3, R8, R12, R20, R23 revised; 16.2 extended; A-11 narrowed, A-18 resolved; Q-3, Q-13, Q-17, Q-18 decided; Q-38 to Q-41 opened; Q-6 and Q-37 not taken up by phase 3; 16.6 extended. **18, 18.1, 19:** phase 3 done but for 9.6, `@unreflected` on members and CI; the follow-up of phase 3; phase 2's edit cycle met; the phase-3 criteria marked. **Appendices:** E-42 and its source. |
| 0.9, revision 7, addendum | 2026-12-02 | The follow-up of phase 3 folded in (E-42, section 16; `master` at `cac4651`) and the first CI run with phase 3's jobs cited for the jobs that passed (E-43). **9.6:** the run-time duplicate rules as built: fingerprints of adopted classes in `x a` index records, strict mode by system property, the warning on standard error, registry errors thrown as they are; Q-42 opened. **10.9:** `x a` in the index. **12.1, 12.3, 12.4, 12.5:** `compile` runs the pass and fails with it (Q-17 built); the `$$Reflection` TASTy files out of the JAR (Q-18 built, −37 %); `--own-unreadable`; R111's severity. **14.2, 14.3:** the first run with phase 3's jobs, the 16 differing second-pass class files, the sample step fixed; scenario 9 fails `compile` and needs an empty action cache. **1, 15, 16, 18, 18.1, 19:** status, next step, ADR-005, R3, R20, R21, A-16, 16.2, Q-17 and Q-18 built; phase 3 done but for `@unreflected` on members; the determinism, link-check and duplicate criteria met; the first green run with the follow-up (E-44). **Appendices:** E-42 extended by its follow-up; E-43, E-44 and their links. |
| 0.9, revision 8 | 2026-12-03 | Phase 5 folded in (E-45) and the owner's nine decisions on it applied, all as recommended; items 2 to 4 recorded as decided and in progress. **Header, 1, contents:** status at the end of phase 5, the bets row on proxies, next step; the entry of section 11 in the contents named and linked correctly. **5.1, 5.3, 7.2, 7.5:** the proxy runtime in the runtime module, `ProxyModule`, `proxyShape` and the proxy exceptions built. **9.2:** the `Proxies` class and its service file; manifest lines `p` and `q`; the index's proxy data. **10.1, 10.5, 10.9:** `ProxyModule` and how the runtime finds it; ABI 3 kept; the generic-array rule as generated; the records `x b`, `x s`, `x p`, `x q`. **11.1 to 11.8:** state; value-class conversion by the argument's class; the stored descriptor form (decision 1); `Method.getReturnType` (decision 2, in progress); value-class array keys verified; the key test; requests transitive and inherited (decision 5), `@proxiedResult` and `@proxiedParameter` (decision 3, in progress), `reflectionProxyShapes`; proxyable-trait rows; the index; R130 to R135 in 11.4 and 11.5, `@proxied(optional = true)` (decision 4, in progress); the API with `TargetToString`, `shapeFor`, `proxyability`, and `ProxyTesting` (decision 6); 11.8 replaced by phase 5's measurements (decisions 8 and 9). **11.9 new:** the CDI draft's requirements. **12:** the plugin's proxy output; `reflectionProxyShapes`; the generator options; R130 to R135; an unescaped pipe in a 12.3 table cell fixed. **13.1, 13.2, 13.5, 13.7:** call sites and the scan; each registration alone in a native image; the agent trace; the link check with a proxied trait. **14.2, 14.4:** the phase-5 CI steps and the first run with them, green in all ten jobs (E-46); a phase-5 column of the budgets; the native measurement as decided (decision 7, Q-40 closed); proxy overhead and shapes measured. **15:** status notes on ADR-007, which also names `ProxyModule` and the `Proxies` classes, and ADR-023. **16:** R14 to R17 and R19 revised; 16.2 extended; A-19 resolved; Q-40 closed; Q-43 and Q-44 opened; the phase-5 decisions listed. **18, 18.1, 19:** phase 5 done and its follow-up; phase 6 gains the C2 experiment and a test kit; the phase-5 criteria marked. **Appendices:** E-45, E-46 and their sources. |
| 0.9, revision 9 | 2026-12-03 | The follow-up of phase 5 folded in (E-45, section 17), decision 2 of phase 5 re-decided, and the owner's decision on Q-P11 of the Scala EE Property Framework applied. **Decision 2, re-decided as option (a):** a trait whose override of a generic member returns a value class stays not proxyable (R131), because the JDK passes the same `java.lang.reflect.Method` to both proxy methods of one key; `Method.getReturnType` is not allowed and ADR-007 is unchanged. Undone what revision 8 recorded as decided and in progress for it (11.1, 11.3, 11.4, ADR-007, ADR-023, 16.4, 18, 18.1, 1). **Follow-up as built:** `@proxiedResult` and `@proxiedParameter` with R136 and R137, `@proxiedResult` taking precedence over `@proxied` on a member (11.4); `@proxied(optional = true)` with R130 as an info when every route is optional (11.5, 12.5); checks 15 and 16; RR-3, RR-21 and RR-22 met (11.9); R14; 16.2; E-45 extended; Q-45 opened. **Q-P11:** the Scala.js core supported before 1.0, proxies JVM-only, Scala Native published and linked without a support promise: N6 revised, with its earlier wording kept; 3's platform rows, the bets row, 9.3, 13.7, 16.6, R24, R25, A-20; a new work package "Scala.js core" in 18, in progress before phase 4, with a placeholder in 19. **Header, 1:** status and next step; the first CI run with the follow-up had not finished (14.2). |
| 0.9, revision 9, addendum | 2026-12-03 | The first CI run with the follow-up of phase 5, run 47034724566 on `master` at `90d9d9c`, finished green in all ten jobs and is cited as E-47 (1, 14.2, 16.2, 18.1, Appendices A and B, header). |
| 0.9, revision 10 | 2026-12-03 | The Scala.js core folded in (E-48) and the owner's decisions on its proposals P1 to P7 applied, all as proposed; the generated proxies that replace the JDK proxies noted, their ADR left until that work reports. **Header, 1:** status at the end of the Scala.js core, next step. **N6:** done (E-48); proxies until the generated proxies. **6.3:** `toString` of constants by kind (P7); constant types on Scala.js verified, A-20 resolved. **11.1:** the generated proxies decided and being built. **12.2:** the runtime in compile scope on Scala.js and Scala Native (P3); the plugin on Scala.js projects; the POM of a Scala.js library. **12.5:** R112 as an info for `@static` fields on Scala.js (P1). **13.7:** the state of the Scala.js core: artifacts, plugin, conformance on Node.js, property-shaped members, Scala Native; the `Type.Constant` row done; the private-access delegation and the phase-1 fixture linked on Scala.js; a `@static` row (P1, P5); the generated proxies; size per class and no budget (P4); what stays open. **14.1:** ten scripted tests and two samples; pinned lines and `[SKIP]` lines (P2, P6); `p1.Counters` in `Statics.scala`. **14.2:** an L2 Scala.js column; the CI axes; eight jobs with `scalajs-core`; the first run with it. **15:** the ADR-007 note on `Reflect.lookupInstantiatableClass`. **16:** R24 revised; 16.2 extended; A-20 resolved; the decisions on Q-P11 and P1 to P7 listed. **18, 18.1, 19:** the Scala.js core done and its criteria marked; the generated proxies before phase 4. **Appendices:** E-48 and its source. |
| 0.9, revision 10, addendum | 2026-12-03 | The first CI run with the job `scalajs-core`, run 47065376038 on `master` at `04d60c4`, finished green in all eleven jobs and is cited as E-49 (header, 1, 14.2, 16.2, 18, 18.1, 19, Appendices A and B); the job's duration on a Linux runner, 6 minutes, replaces the assumption of revision 10. |
| 0.9, revision 11 | 2026-12-03 | The generated proxies folded in (E-50) as ADR-029, superseding ADR-023, and phase 4 in milestones 1 to 4 (E-51); the owner's decision on class proxies with D1 to D5 applied; the open points of both decided under the owner's standing instruction of 2026-12-03 and phase 6 cut. Nothing here is CI-verified for E-50 and E-51. **Header, 1, contents:** status with both, the bets and risks rows (R26), next step (the first CI run with both, run 47146317219, then 6a-T, 6a-P, 6a-X, 6b, 6c). **2, 3, 4:** G3, G11, N5 and N6 revised with their earlier wording quoted; 2.3, 3.1, 3.4, 3.5 and 4.5 for generated proxies. **5:** ABI 4; `ProxyModule` shared SPI. **6:** 6.3 every case produced, format 3 per specification (P5), two annotation conversions (D6); 6.5 type document, the level "Reference" implicit (D7), signature skeletons on by default (Q-7), the terms "skeleton" and "library descriptor" (D11); 6.8 the algebra as built, skeletons needed (D1), F-bounds converted (D2); 6.9; 6.10 rows done, F-bounds added, invocation in 6a-T. **7:** 7.4 flattening final for 1.0, library descriptors after 1.0 (P3); 7.5 `UnmappedProxyMethodException` gone. **8:** site `Type` and `Type.Annotated`. **9:** 9.2 proxy classes on every platform, the type document (D10), manifest `r` records; 9.4 `ClassRegistry extends TypeLookup`, `subtypeCandidates`, `unify`, `subtypesOf` and generic subclasses (D8, D9, P6), Q-8. **10:** 10.1 ABI 4, `ProxyModule`, `ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`, `MetadataModule.proxies` and `types`, the generated proxy module; 10.3, 10.5, 10.6; 10.9 the new `x` records, reasons once in the string table (decision (2), Q-44). **11:** rewritten for ADR-029: scope, pipeline, member lists, shapes and class forms with decisions (1a) to (1c), support matrix, run-time API with `proceedToTarget`, exclusions, 11.8 with E-50's measurements and decisions (3) and (4), the CDI requirements to RR-29, open points. **12:** options (`--signature-skeletons`, `--native-image-dir` removed), R130 to R134 revised, R138 and R139. **13:** no proxy registration; 13.4 and the unexplained notes to 6b; 13.7 proxies on Scala.js inside the promise (decision (5)) and on Scala Native, the phase-5 suite there, the link check since ABI 4, `TrieMap`. **14:** a type-system row and generated proxies in 14.2's matrix; the CI steps of both, their first run not finished; 14.4 proxy rows, a phase-4 column of the budgets and its native finding. **15:** ADR-029 new; ADR-023 superseded; ADR-003, 005, 007, 012, 013, 021, 024, 026, 027 and 028 updated. **16:** R2, R7, R14, R15, R17, R19, R21, R25 revised; R26 new; R16 and R18 retired; 16.2 rows for E-50 and E-51, JDK-proxy rows marked historical; Q-7, Q-8, Q-44, Q-45 decided, Q-43 to 6a-P, "Needed by" mapped onto 6a to 6c; the decision tables of 2026-12-03; 16.6 rewritten for generated proxies, the JDK-proxy exclusions removed. **17.9:** marked historical. **18, 18.1, 19:** phase 4 and the generated proxies as rows; phase 6 cut into 6a-T, 6a-P, 6a-X, 6b, 6c; "phase 4 remains before phase 6" corrected; a section "After 1.0" (library descriptors, the Q-8 query); 18.1 dated 2026-12-03; the phase-4 criteria marked (four of six in the report, a fifth by the decisions on Q-7 and Q-8, the sixth after 1.0, the oracle note of D3); phase 5's allocation and overhead criteria restated (decisions (3), (4)); criteria for the generated proxies and per part of phase 6. **Appendices:** E-50, E-51; their reports and the draft of the Scala 3 issue among the sources. |
| 0.9, revision 11, addendum | 2026-12-03 | The first CI run with the generated proxies and phase 4, run 47146317219 on `master` at `5345ed4`, finished green in all eleven jobs and is cited as E-52. E-50 and E-51 are marked CI-verified where they now are: header, 1 (status and next step), 11.10, 14.2, R21, 16.2, ADR-029's status, 18 and 18.1, 19 (phase 4, the Scala.js core's proxy criterion, the generated proxies), Appendices A and B. |
