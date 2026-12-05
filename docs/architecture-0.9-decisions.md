# Architecture draft 0.9: decisions for the project owner

Date 2026-12-05. Companion to `docs/ARCHITECTURE.md`, version 1.0, frozen (revision 15); revisions 1 to 14 were draft 0.9.

## Revision 15, addendum: summary

The addendum records the release of 1.0.0 (architecture E-58): the release commit `12364f9` of 2026-12-05 with the
annotated tag `v1.0.0`, whose CI run 47471306916 is green in all 17 jobs, and the next snapshot `1.0.1-SNAPSHOT` on
`82e99fb`; before it, build-slim (`67db965`) moved the shared settings, project factories and check-task bodies from
`build.sbt` into `project/`. 1.0.0 is not yet on Maven Central; publishing from the tag is the owner's
(`docs/guide/release.md`). F-16 and F10 are fulfilled (below). No decision is added.

## Revision 15: summary

Revision 15 is the architecture of 1.0, frozen. It folds in 6c, the API and ABI freeze and 1.0
(`docs/phase6/freeze.md`, evidence in `docs/phase6/evidence/freeze/`, branch `claude/nervous-brahmagupta-f48b91`,
merged into `master` as `2254b13`; evidence E-57, with CI run 47399453393 on `dda5941`, 17 of 17 jobs green). It also
cites the green `master` runs 47381744167 on `8de344c` and 47385121362 on `0081626`, the second after a rerun for HTTP
429. With 6c phase 6 is done in content; the document's status is "1.0, frozen". Appendix C of the architecture
document lists the changes by section.

* **6c.** The API inventory of 1.0 (`docs/guide/api-1.0.md`); ABI 4 for 1.x and semantic versioning after 1.0
  (`docs/guide/compatibility.md`); MiMa and TASTy-MiMa in CI against the baselines, catching a removal and an abstract
  trait addition; the archived ABI 4 modules of `0d22ece` load and their generated code and proxies run on the 1.0
  runtime; the test kit `scala-ee-reflection-testkit`; the user guide, the framework-author guide with the RR-10
  contract, the compatibility matrix, README and CHANGELOG; the budgets of 14.4 met. Every row of its section 15 is
  applied (5.4, 5.5, 7.2, 7.3, 11.6, 12.2, 13.4, 16.4, 16.5, 18, 19, Appendix A).
* **16.5.** No experimental features in 1.0: build-time initialisation of the registry is a documented opt-in, a
  verified configuration for the matrix versions outside the 1.x promise; one registry per class loader and opt-in
  accessors for qualified-private members are removed from 1.0; call-site handles derived by macro and
  `invokeUnchecked` are candidates after 1.0.
* **Decisions.** F-1 to F-17 were taken by the session as its report recommended, under the owner's standing
  instruction of 2026-12-03; the review findings F1 to F11 of the section-A commit `f88b1ee` (a Fable review) were
  decided by the main session (below). Q-6, Q-36, Q-37, Q-41 and Q-42 are closed, and Q-38 is decided as built by the
  main session on 2026-12-05 (below), so no open question remains (architecture 16.4).
* **Release.** Version 1.0 is prepared, not released: licence MIT (the owner, 2026-12-04, `master` `ac44447`), and
  publishing set up as in the owner's other `com.anjunar` repositories (`master` `a4eb2f5`:
  `scripts/publish-central.ps1` through the Central Portal API), both merged into this revision; the release commit and
  the tag `v1.0.0` follow on `master` directly after this revision; publishing to Maven Central is the owner's
  (`docs/guide/release.md`). A short addendum to this revision will record the release commit and the tag.

## Revision 14: summary

Revision 14 folds in 6b, performance and native optimisation (`docs/phase6/performance.md`, evidence in
`docs/phase6/evidence/performance/`, branch `claude/phase6b-performance-d8816b`, merged into `master` as `8de344c`;
evidence E-56, with CI run 47363861877 on its code `f7e80ad`, all sixteen jobs green, one after a rerun for HTTP 429).
It also cites the green `master` runs 47286864399 on `df95dec` and 47291209600 on `0edbb13`. 6c is next. Appendix C of
the architecture document lists the changes by section.

* **6b.** Every benchmark of 14.4 on the final code, megamorphic call sites and the error path included; every budget
  met, the JVM bootstrap added by the index 10.0 to 10.5 ms on a quiet machine; a context form C2 scalar-replaces (form
  D); the native three-interceptor path and the first call per shape profiled; the handles' cold paths out of line, the
  native size of class proxies explained; the argument checks without a loop; none of the alternatives of 10.8 for 1.0;
  build-time initialisation an opt-in option line verified in CI; the notes of 13.2 GraalVM's own; Q-2 (`All` stays),
  RR-5 and Q-39 built. No ABI, SPI or generated-code change. Every row of its section 12 is applied (1, 7.6, 9.1, 10.8,
  11.8, 11.9, 11.10, 13.2, 13.4, 14.4, 16.4, 18, 19, ADR-018), but 16.5.
* **Decisions.** B1 to B18 were taken by the session as its report recommended, under the owner's standing
  instruction of 2026-12-03 (below). B9's first part, build-time initialisation as experimental, is replaced by the
  main session's decision for 6c: a documented opt-in of the application, a verified configuration for the matrix
  versions, not part of the 1.x compatibility promise (architecture 16.5); its final wording comes with 6c. 6b's open
  points 1 (`subtypesOf` with type arguments uncached) and 4 (48 bytes per four-argument `invoke` on C2) are decided
  for after 1.0, without API change (B-O1, B-O4). None is left open for the owner.

## Revision 13: summary

Revision 13 folds in the last of the three parallel parts of phase 6: 6a-P, proxies, the index and the CDI requirements
before the freeze (`docs/phase6/proxies-index.md`, evidence in `docs/phase6/evidence/proxies-index/`, branch
`claude/phase6a-proxies-468b73`, merged into `master` as `df95dec`; evidence E-55, with CI runs 47233390082, all eleven
jobs of its base green, and, after its merge of `a5ecf08`, 47279222093, all sixteen jobs green). 6b is under way.
Appendix C of the architecture document lists the changes by section.

* **6a-P.** `Reflection.ofInstance` of class proxies and `ProxyFactory.proxyShapeOf`; class forms named per request
  with `@proxied(optional, delegating, intercepted)`; proxy reasons stored once as index symbols; the CDI draft's RR-3,
  RR-12, RR-15 with Q-43, RR-19, RR-21 with Q-45, RR-24, RR-28, RR-29 and RR-30 met, through S5 for producer result
  types, a positions side file and `SourcePositions`, JDK interfaces adopted from class files, R150,
  `memberAnnotatedWith` and `memberMetaAnnotatedWith`, `@proxiedConstructor` and the manifest's `c` records; the open
  points of the generated proxies closed or decided; R150 to R153; checks 21 to 30. No ABI change; every budget of 14.4
  met. Every row of its section 11.2 is applied (9.2, 10.9, 11.4, 11.5, 11.6, 11.9, 12.5, 16.1, 16.4, 18), its open
  issues are in the architecture's 11.10 and 16.6.
* **Decisions.** P-1 to P-21 and the three merge decisions of its section 13 (P-M1 to P-M3 here) were taken by the
  session as its report recommended, under the owner's standing instruction of 2026-12-03 (below). None is left open
  for the owner. Q-43 is closed, Q-44 and Q-45 are built. Left to a consumer's request: protected primary constructors,
  positions of parameters, serializable proxies. The native size of class proxies, which moved by a factor of three
  with identical generated code, goes to 6b.

## Revision 12: summary

Revision 12 folds in two of the three parallel parts of phase 6: 6a-X, platforms, Scala Next and CI
(`docs/phase6/platforms.md`, evidence in `docs/phase6/evidence/platforms/`, branch `claude/phase6a-platforms-cf9455`,
merged into `master` as `fc08cd7`; evidence E-53, with CI runs 47166175753 and 47206171293, all sixteen jobs green),
and 6a-T, the type system and the renderer before the freeze (`docs/phase6/types.md`, evidence in
`docs/phase6/evidence/types/`, branch `claude/phase6a-types-2b42b0`, merged as `a5ecf08`; evidence E-54, with CI runs
47170066229 and, after its merge of `fc08cd7`, 47224393534, all jobs green). 6a-P follows as a revision of its own;
6b is under way. Appendix C of the architecture document lists the changes by section.

* **6a-X.** Scala Native checked without a support promise: ten suites, a sample, a scripted test, a CI job. Scala
  3.10.1 wherever it had not run: the scenarios, the ABI run, the scripted tests, the samples, the corpus run, the
  Scala.js and Scala Native suites, in three CI jobs. The 16 class files explained and made identical, the Scala.js IR
  included, and `determinism` strict. `collectionUsageCheck` pins the collection types and calls of api and runtime
  (R7). Its proposed corrections 1 to 6 are applied (12.3, 13.7, 14.2, 14.4, 19); correction 7 concerns
  `docs/proxies/generated-proxies.md` 11.4, a read-only report, and is applied in the architecture's 13.7 instead.
* **6a-T.** Milestone 6 of phase 4: generic helpers for F-bounded, higher-kinded and interdependent bounds, parameters
  of opaque types (CDI's RR-20), top-level wrappers, R113 lifted, `erased` definitions; signature skeletons on by
  default; `null` rejected for value-class parameters; `@unreflected` on members; P8 of phase 2; RR-23 built, RR-13
  not. No ABI change. Every row of its section 12 is applied (6.3, 6.5, 6.10, 7.4, 8.1, 9.1, 10.3, 10.5, 12.5, 16.6, 19),
  and the two statements of the phase-4 report it found wrong are corrected in the architecture (6.5, 7.4).
* **Decisions.** X1 to X11 and T1 to T14 were taken by the sessions as their reports recommended, under the owner's
  standing instruction of 2026-12-03 (below). None is left open for the owner. The JVM bootstrap added by the index,
  not determinable on the shared machine in 6a-T, becomes a criterion of 6b (19).

## Revision 11: summary

Revision 11 folds in the generated proxies (`docs/proxies/generated-proxies.md`, evidence in `docs/proxies/evidence/`,
branch `claude/generated-proxies-4e08e0`, merged into `master` as `0d22ece`; evidence E-50) and phase 4 in its
milestones 1 to 4 (`docs/phase4/report.md`, evidence in `docs/phase4/evidence/`, branch `claude/phase4-e7aa20`, merged
as `a0f5bba`; evidence E-51). Both were verified on Windows first; the first CI run with them, run 47146317219 on
`master` at `5345ed4`, is green in all eleven jobs on Linux and Windows (E-52, cited in the addendum of revision 11).
Appendix C of the architecture document lists the changes by section.

* **Generated proxies, ADR-029.** The owner decided on 2026-12-03: "Ja, Klassen-Proxies! damit wir auf jeder Plattform
  den gleichen Mechanismus haben", and D1 to D5 of milestone 1 as recommended ("Ja, wie empfohlen"; below). ADR-029
  supersedes ADR-023: trait proxies, intercepted subclasses (S4) and delegating class proxies after a build-time
  inertness check (S5), written by the generator as Scala source, on the JVM, in a native image, on Scala.js and on
  Scala Native; no `java.lang.reflect`, no key tables, no reachability metadata; ABI 4. Section 11 is rewritten, and the
  contradictions the report lists are resolved in 1, N5, N6, 3.1, 5.4, 7.5, 10.1, 11, 13.2, 13.7, 16.6, 19, R14 to R19
  and ADR-007, ADR-023 and ADR-028. Every remaining mention of JDK proxies is historical and says so.
* **Phase 4, milestones 1 to 4.** The conformance algebra, the compiler as oracle, `TypeToken` for every form, the type
  document, `typeInfo`, `subtypesOf` by conformance, `subtypeCandidates` and `unify`; four of six criteria met. The
  deviations D1 to D12 of its report are folded into 6.3, 6.5, 6.8, 6.10, 7.4, 8.1, 9.2, 9.4, 10.9, 16.6 and 19; D11 as
  P3 (a), the term "library descriptor". The budget table of 14.4 gains a phase-4 column, with the native finding that a
  build-report diff traced to new collection types on the runtime path.
* **Decisions of 2026-12-03 under the owner's standing instruction.** The owner instructed on 2026-12-03: "Arbeite das
  Projekt komplett durch, nimm bei jeder Entscheidung deine eigene Empfehlung und frag nicht nach." Under it the open
  points (1a) to (6) of the generated proxies' closing summary, P1 to P7 of phase 4 with Q-7 and Q-8, Q-44, Q-45 and
  the cut of phase 6 are decided (below), each with its reason and the alternative not taken. A new risk R26, the
  soundness of the inertness rule, is recorded.
* **Phase 6.** Cut into 6a-T (type and member completeness), 6a-P (proxies complete for CDI) and 6a-X (platforms and CI
  breadth), in parallel, then 6b (performance and native) and 6c (freeze and 1.0), with criteria per part (18, 19). A
  section "After 1.0" holds the library descriptors and the extension-method query.

## Revision 10: summary

Revision 10 folds in the Scala.js core (`docs/platforms/scalajs-core.md`, evidence in
`docs/platforms/scalajs-core-evidence/`, merged into `master` as `433a6b2`; evidence E-48) and applies the owner's
decisions of 2026-12-03 on its proposals P1 to P7, all as proposed (below, after the decision on Q-P11). Appendix C of
the architecture document lists the changes by section.

* **The Scala.js core, as built.** The Scala.js and Scala Native rows of api and runtime published; the plugin on
  Scala.js projects, with `samples/hello-js` and the scripted test `reflection/scalajs`; the runtime a compile-scope
  dependency on Scala.js and Scala Native; seven conformance suites on Node.js, identical to the JVM but for seven pinned
  lines; property-shaped members; constant types of every kind on Node.js (A-20 resolved); `@static` fields not readable
  on Scala.js because of a Scala 3 back-end defect; 4,507 bytes per described class with `fullLinkJS`, 237 with gzip;
  the CI job `scalajs-core`. Folded into N6, 6.3, 12, 13.7, 14 and 18; the phase "Scala.js core" of 18 is done and its
  criteria in 19 are marked.
* **Deviations.** The eleven of the report's section 8 are folded in where they correct the document: N6 and 13.7 (D1),
  the private-access delegation and the phase-1 fixture linked on Scala.js (D2), the `Type.Constant` row, A-20 and 6.3
  (D3), a `@static` row in 13.7 (D4), pinned lines in 14.1 and R24 (D5), the runtime's scope in 12.2 (D6), ten scripted
  tests (D7), the Scala.js column and the job in 14.2 (D8), the published artifacts in 13.7 (D9), ADR-007's note on
  `Reflect.lookupInstantiatableClass` (D10), and the file of `p1.Counters` in 14.1 (D11).
* **Generated proxies.** The owner's decision of 2026-12-03 that generated proxies for traits and classes, on every
  platform, replace the JDK proxies, with its decisions D1 to D5, is noted in 11.1, 13.7, N6 and 18; section 11 still
  describes the JDK proxies as built, and the ADR waits until that work reports.
* **CI.** The first run with the job `scalajs-core`, run 47065376038 on `04d60c4`, is green in all eleven jobs, the
  Scala.js job in 6 minutes on Linux; cited as E-49 in an addendum, after the run finished.

## Revision 9: summary

Revision 9 folds in the follow-up of phase 5 (`docs/phase5/report.md`, section 17, merged into `master` as `bb60b0b`;
evidence E-45), records the owner's re-decision of 2026-12-03 on decision 2 of phase 5, and applies the owner's decision
of the same day on Q-P11 of the Scala EE Property Framework (both below). Appendix C of the architecture document lists
the changes by section.

* **Follow-up of phase 5, as built.** `@proxiedResult` and `@proxiedParameter`, with R136 and R137, and
  `@proxiedResult` taking precedence over `@proxied` on a member (architecture 11.4); `@proxied(optional = true)`, with
  R130 as an info when every route is optional (11.5, 12.5); checks 15 and 16; CDI's RR-3, RR-21 and RR-22 met (11.9).
  No SPI, format or runtime change. Whether the two new meta-annotations take `optional` as well is open (Q-45).
* **Decision 2, re-decided.** Option (a): a trait whose override of a generic member returns a value class stays not
  proxyable (R131), because the JDK passes the same `java.lang.reflect.Method` to both proxy methods of one key;
  `Method.getReturnType` is not allowed, ADR-007 is unchanged. What revision 8 recorded as decided and in progress for
  option (b) is undone.
* **Q-P11, the Scala.js core before 1.0.** N6 is revised, with its earlier wording kept; 13.7, the platform rows of 3,
  9.3, 16.6 and the registers follow; 18 gains the work package "Scala.js core", in progress before phase 4.
* **CI.** The run on `f40e476` is E-46 already. The first run with the follow-up's steps, run 47034724566 on `90d9d9c`, is green in all ten jobs: E-47,
  cited in an addendum to this revision, after the run finished.

## Revision 8: summary

Revision 8 folds in phase 5 (`docs/phase5/report.md`, evidence in `docs/phase5/evidence/`, merged into `master` as
`a6944ac`; evidence E-45) and applies the owner's decisions of 2026-12-03 on the nine proposals of its section 11, all
as recommended (below, after the questions of phase 3). Appendix C of the architecture document lists the changes by
section.

* **Phase 5, as built.** Section 11 of the architecture document as built: the proxy runtime and interception API on
  ABI 3, with `ObjectMethods.TargetToString`, `ProxyFactory.shapeFor` and `proxyability` (11.6); the JVM-only SPI class
  `ProxyModule` and the generated `Proxies` classes (10.1); key tables as full JVM method descriptors and the index's
  proxy data as format-2 extension records (10.9, 11.3); shape requests, transitive through meta-annotations and
  inherited as effective annotations, and `reflectionProxyShapes` (11.4, 12.2); R130 to R135 (12.5); the measurements
  of 11.8, now phase 5's; the requirements of the CDI draft in a new 11.9. The phase-5 criteria of 19 are marked;
  A-19 is resolved.
* **Deviations.** The twelve of the report's section 10 are folded in where they correct the document: the stored key
  form (11.3), value-class array keys verified (11.3), requests (11.4), proxyable-trait rows (11.4), the index (11.4),
  the API (11.6), value-class conversion (11.2), the generic-array rule now generated (10.5), the proxy class (10.1),
  ADR-007 and 13.5 naming `ProxyModule` and `Proxies`, R130 (11.5), and the state of section 11 (11.1).
* **Decisions.** Items 1, 5, 6, 7, 8 and 9 are recorded where they belong (11.3, 11.4, 11.6, 14.4, 11.8, 19); item 7
  closes Q-40. Items 2, 3 and 4, `Method.getReturnType` at the proxy boundary, `@proxiedResult` and
  `@proxiedParameter`, and `@proxied(optional = true)`, are being built as a follow-up of phase 5; the document records
  them as decided and in progress, not as built. 16.4 lists all nine.
* **Not decided, opened as questions.** JDK interfaces as members of proxy shapes (Q-43); a reason code instead of the
  reason text in the index (Q-44).
* **CI.** The first run with phase 5's steps, run 47007701403 on `f40e476`, is green in all ten jobs, the proxy checks and
  native images on Linux and Windows and with Scala 3.10.1 included. It is evidence E-46.

## Revision 7: summary

Revision 7 folds in phase 3 (`docs/phase3/report.md`, evidence in `docs/phase3/evidence/`, merged into `master` as
`72d36b5`; evidence E-42) and applies the owner's decisions of 2026-12-02 on Q-3, Q-13, Q-17 and Q-18 (below, after the
decisions on the proposals of phase 2). Appendix C of the architecture document lists the changes by section.

* **Phase 3, as built.** The plugin `sbt-scala-ee-reflection` as its own module with eight scripted tests and a sample
  build (5.1, 12.2); the generated output stored as one archive, with the finding that the clean build did not get
  faster on Windows, because most of the store's time was the first read of the new files, now paid by `managedSources`
  (12.1, 14.4); build manifests with hashes of copied annotations, which replace the `$$Reflection` probe (8.7, 9.1,
  9.2, R23); the module list of linked programs (9.3) and the link check (13.7); every scenario of 14.3, scenario 9 with
  a defined behaviour; scopes, adoption and `reflectionReport` (9.1, 12.2); `exportJars := false`, publishing, a second
  cache store and BSP (12.1, 12.4; A-18 resolved, A-11 narrowed); R120 to R123 (12.5); P6 and P7 of phase 2. The
  phase-3 criteria of 19 are marked; phase 2's edit-cycle budget is met by phase 3's "before" measurement.
* **Deviations.** The fourteen of the report's section 11 are folded in where they correct the document: 12.1 (the
  archive, packaging through products, the triggered task that does not fail `compile`), 9.1 and 9.2 (the manifest
  rule and format), 9.3 and 13.7 (the module list and the platform variants of `Discovery`), 9.6 (the run-time rules
  not built), 12.2 (the plugin's keys), 12.4 (BSP), 12.5 (diagnostics), 5.1 (the plugin's artifact), 9.1
  (`@unreflected` on classes only), 14.3 (scenario 9), and 14.4 (the clean-build reading).
* **Not decided, opened as questions.** R115 limited to annotation classes, so that `@reflect` on another class is a
  discovery root, built in the merge and awaiting the owner's confirmation (Q-38); a parallel first read of the
  generated sources (Q-39); the realistic module's native figure as the median of three builds (Q-40); whether "one line
  of configuration" asks for a triggered plugin (Q-41).
* **In progress.** The run-time duplicate rules of 9.6 and the decisions on Q-17 and Q-18 are being built as a
  follow-up of phase 3; the document records them as decided and in progress, not as built.
* **CI.** The first run with phase 3's jobs, run 46961188734 on `72d36b5`, failed: every job passed, `link-check` and
  `determinism` included, except `plugin`, whose scripted tests passed on Linux and Windows and whose sample step failed
  on both when `scripts/SbtClient.ps1` could not write its log under the sample's temporary copy. It is not cited as
  evidence; phase 3 counts as not verified on Linux until a run passes.
* **Addendum.** The follow-up of phase 3 (`docs/phase3/report.md`, section 16, merged into `master` as `cac4651`)
  built Q-17, Q-18 and the run-time rules of 9.6: an unreadable TASTy file of the module fails `compile`, which now
  runs the pass itself; the `$$Reflection` TASTy files stay out of the JAR, 37 % less for the synthetic module; adopted
  classes carry a structural fingerprint in an `x a` index record, the owning module wins, equal fingerprints share,
  different ones give a warning on standard error or, with the system property of strict mode, a
  `RegistryConflictException`. It also fixed the sample step's evidence path. The architecture document records them as
  built (9.6, 12.1, 12.3, 14.3, R20, 16.4) and opens Q-42, whether registry diagnostics should be exposed through the
  API. Run 46961188734 is now cited, as E-43, for the jobs that passed: its `determinism` job found generated sources and
  resources identical on Linux and Windows, which meets that criterion of phase 3, and listed 16 second-pass class files
  that differ, not investigated. CI run 46975607758 on `cf90778`, with the follow-up, is green in all ten jobs, the
  sample step and the duplicate checks of 9.6 included; it is evidence E-44.

## Revision 6: summary

Revision 6 folds in phase 2 (`docs/phase2/report.md`, evidence in `docs/phase2/evidence/`, merged into `master` as
`7a682cf`; evidence E-40) and applies the owner's decisions of 2026-12-02 on its proposals P1 to P8 (P8 from the addendum, section 17), all accepted as
proposed (below, after revision 2's questions). Revision 5, the rename of Q-1 and the decision on Q-35, was made by its
own work and is recorded in `docs/rename-q1.md`; this file did not change with it. Appendix C of the architecture
document lists the changes by section. Phase 3 is still on its own branch; its sections are left for a later revision.

* **Phase 2, as built.** The annotation model of section 8: sites, with the new site `Constructor`, structural data
  and targets (8.1, 8.4; A-8 holds and moves to 16.2); every argument form of 8.6 with a structural value and a typed
  instance; known defaults; meta-annotations and `metaAnnotatedWith` (8.5, 9.4); annotations of type parameters; the
  `@reflect` checks with R115 and R102 as errors (8.2, 12); Java annotations listed by the generator (8, ADR-022).
  Java classes, interfaces, enums and records as described types (7.4, 9.1). Copies of 8.7 take the site of the
  element they are copied into. Format 2 gains eight extension records (10.9); the generated-code SPI, the ABI (3)
  and the format version (2) are unchanged (10.1, ADR-028). The phase-2 criteria of 19 are met; the budgets of 14.4
  gain a phase-2 column: sizes and bootstraps met, the clean build in the median, the edit cycle not judged on a
  loaded machine.
* **Deviations D1 to D15.** Folded in where they correct or extend the document: D1 and D2 in 8.1, D3 with P1, D4 with
  P3, D5 with P4, D6 in 8.4 and 16.2, D7 in 8.7, D8 with P5, D9, D10 and D12 in 7.4, D11 with P6 in 9.1, D15 with
  P7 in 14.1. D13 (`ClassKind.JavaAnnotation`, never produced) is stated in 7.2 and its removal opened as Q-36; the
  report's open issue on deprecation warnings in generated code is opened as Q-37. D14 concerns the commits only.
* **Decisions.** P1 to P5 are recorded where they belong (8.1, 8.3, 8.5, 9.2, 7.4); P6 and P7 are phase-3
  deliverables in 18; P8, from the addendum, is recorded in 8.1 as decided and not yet built. 16.4 lists all eight.
* **CI.** The first run of the phase-2 workflow, run 46933626640 on `7a682cf`, failed: `checks`, `scenarios` and
  `scala-next` passed on Linux and Windows with the phase-2 steps, but the corpus run in `size-and-corpus` failed,
  because twelve generated sources of scala-library did not compile (E134), all in classes with `@specialized` type
  parameters, whose annotations phase 2 extracts for the first time. Phase 2's verification had not run the corpus.
  The run is not cited as evidence; the document states the failure in 1, 14.2, 18 and 19, where the corpus criterion
  of phase 1 is open again.
* **Addendum.** The phase-2 fix (`1e49e68`, report section 17, merged into `master` as `e1b6f6c`) confirms the cause:
  `@specialized(Int, Long)` calls a secondary constructor, and the generated instance named its arguments after the
  primary one. Argument names now follow the constructor the occurrence calls, and a typed instance is generated only
  where the generated call selects that constructor; otherwise the occurrence keeps its structural data and gets R102
  (architecture 8.1, 8.2, 8.6, 12). The corpus run passes locally, and CI run 46948368868 on `e1b6f6c` is green in
  all six jobs, the corpus run, the realistic module and the phase-2 steps on both systems included. It is evidence
  E-41, and with it the corpus criterion of phase 1 is met again. P8 is decided and recorded in 8.1 as not yet built
  (below).

## Revision 4: summary

Revision 4 applies the owner's decision of 2026-12-02 on Q-34 (below, under revision 2's questions) and folds in phase
1b (`docs/phase1/phase1b.md`, evidence in `docs/phase1/phase1b-evidence/`, merged into `master` as `61a608c`; evidence
E-37). Appendix C of the architecture document lists the changes by section.

* **Q-34, decided.** The native budget is stated per described member on the metadata alone: at most 450 bytes per
  member, measured on the synthetic and on the realistic module in every phase report; today 385 (synthetic), 387 (worst
  case) and 408 (realistic). Total growth, application share and fixed share are reported without a budget; there is no
  per-class native budget any more; the application share belongs to Q-2 in phase 6, measured on the realistic module.
  The document says so in 14.4 (budget table, a table of the unbudgeted figures, the readings), 1, 2.3, the status notes
  of ADR-018 and ADR-024, R7, Q-2, 16.4, 18, 18.1 and 19.
* **Phase 1b, as built.** `fields` and `Field`, `sealedChildren`, `TraitDescriptor`, `Property.constructorParameter`
  and `typed[W]` (by type equality until phase 4) in 7.2, 7.3, 7.4 and 7.6; the derived records `x h`, `x l`, `x p`
  in 10.9; `InaccessibleMemberException` pinned absent, as it never existed outside the AP0-R spike (7.5); update ranges
  bounded by 2,048 locals for the ASM of Scala 3.10.1 (10.7); the generator on 3.10.1 in 12.3; the `scala-next` CI job
  in 14.2; the realistic module as the second measuring module in 14.4; new rows in 16.2; A-6 and A-7 hold for 3.10.1.
  The phase-1b criteria of 19 are met, the class removal in substance; phase 1's Scala Next criterion is met locally
  for the static checks and open for the incremental scenarios, the ABI run with 3.10.1 and CI.
* **CI.** The run that the push of `61a608c` started, run 46860175227 with the `scala-next` job and the phase-1b
  checks, is green in all six jobs; every step ran. It is evidence E-38. With it, phase 1b's criterion "on Linux and
  Windows" is met, and phase 1's Scala Next criterion is met for the static checks locally and in CI on Linux; it stays
  open for the incremental scenarios and the ABI run with 3.10.1.

## Revision 3: summary

Revision 3 applies the owner's decisions of 2026-12-02 on Q-30 to Q-34 (below, under revision 2's questions) and aligns
the document with the second round of the phase-1 completion (section 13 of `docs/phase1/completion.md`, merged into
`master` as `351153b`). Appendix C of the architecture document lists the changes by section.

* **Second round.** Both items that revision 2 found are resolved: every module now declares ABI 3 and the runtime
  accepts exactly 3, as ADR-028 decides, and the phase-1 branch took over pull request #1's CI mechanism (`-Batch`,
  `JAVA_HOME` reset) and added a CI job `scenarios` for the incremental scenarios and the ABI run. The document says so
  in 5.1, 5.4, 9.3, 10.1, the status of ADR-028, 14.2, 14.3, R21 and E-34.
* **Decisions.** `InaccessibleMemberException` leaves the error model (7.5); the flattening rule and its limits are stated
  as decided, with skeleton types for large library ancestors in phase 4 (7.4, ADR-012); `newArray` across modules keeps
  the `@arrays` opt-in, a build setting only on demand in phase 3 (7.2, 9.1); a new **phase 1b** before phase 2 with
  its deliverables (18) and acceptance criteria (19), `metaAnnotatedWith` in phase 2, `typeInfo` and conformance-based
  `subtypesOf` in phase 4 (9.4, 18, 19); Q-34 stays open, with phase 1b's measurement on a more realistic module as the
  basis of the decision, and phase 2 within the current budget until then (14.4, R7).
* **CI.** The first run of the merged workflow with all its jobs, run 46831528796 on `master` `36518da`, is green on
  Linux and Windows: `checks` with the phase-1 steps, `scenarios` with the incremental scenarios and the ABI run, and
  `size-and-corpus`. It is evidence E-36, and with it the phase-1 criterion "on Linux and Windows" is met; the Scala
  Next release stays open.

## Revision 2: summary

Revision 2 applies the owner's decisions of 2026-12-02 on Q-14 and Q-21 to Q-29 (below, each with its decision) and
folds in the completion of phase 1 (`docs/phase1/completion.md` on branch `claude/phase1-completion-070ade`, evidence
E-34) and the CI fix of pull request #1 (E-35). Appendix C of the architecture document lists every change by section.

**What changed.**

* **ADR-028** records Q-23 and Q-28: one ABI version per generator release (ABI 3, the runtime accepts exactly 3 until
  1.0) and the frozen SPI shape; 5.4, 9.3 and 10.1 follow it. The other decisions are applied where 16.4 names them:
  the invocation budgets and the re-based build budgets (14.4), the argument array (7.3, 10.3), no `isAccessible`
  (7.3), no setter chains (8.7), manifest hashes (8.7, 18), the link check (13.7, 18).
* **Phase 1's completion:** the SPI listing of 10.1 with `update`, `…WithDefaults`, `newArray`, `enumCase`,
  `ByNameCall` and `DefaultArguments`; the `newArray` rule with `@arrays` and the enum and companion API (7.2); inherited,
  flattened and protected members, nested objects and enum cases (7.4); the error model (7.5); queries and concurrency
  (9.4, 9.7); size limits (10.7); extension records (10.9); diagnostics R109 to R114 (12.5); error isolation and s4b
  (12.3, R20); CI, scenarios and budgets as measured (14); every phase-1 criterion of 19 marked met with E-34, or open.
* **Registers:** R1, R2, R4, R7, R9, R13, R20, R21, R23 and R25 revised; seven verified capabilities added; A-16
  revised, A-21 resolved; Q-14 and Q-21 to Q-29 closed with the decisions; Q-30 to Q-34 opened for the completion's
  proposals (below).

**Found while revising, for the owner or the next session.**

* **The code does not follow ADR-028 yet.** Phase 1's completion declares ABI 2, 3 or 4 by content (4 for a module with a
  by-name case) and its runtime accepts 2 to 4; under the decision every module declares 3 and the runtime accepts exactly
  3. Its ABI compatibility script, which expects an ABI 2 module of an earlier build to be accepted, changes with it.
  The architecture document states the decision and says where the code still differs (5.4, 10.1).
* **Two CI fixes for the same two failures.** Pull request #1, merged into `master` as `6a49d3c`, resets `JAVA_HOME`
  after the scala-cli setup and runs both scenario scripts with `-Batch` through `scripts/SbtClient.ps1` (E-35, green on
  both systems). The phase-1 completion branch has its own fix: `JAVA_HOME` set in the step, and
  `scripts/sbt-call.ps1` with `SCALA_EE_SBT_ONESHOT=true` on Windows only, keeping the thin client on Linux, where one of
  its calls once did not end (run 46802675209, before E-35). Merging that branch must reconcile the two; until a CI run with the
  completion's steps passes, the document keeps those steps "not run".
* **The clean-build ratio under the new definition** is not in the completion report; the document computes it from
  the report's evidence (`final-measure.txt`): (generator's own time + second pass) / plain compilation, median 1.53,
  range 1.37 to 1.61 over five runs.
* **"4.5 KB"** is read as 4,500 bytes, as the reports read "12 KB" as 12,000; the class file then meets it with a margin
  of 19 bytes.

## Revision 1: summary

Draft 0.9 folds the eight reports of phase 1 and AP0-R into sections 1 to 19, on their evidence (E-24 to E-31), and
two CI runs on GitHub (E-32, E-33). Accepted ADRs keep their content; ADR-005 to ADR-008, ADR-018, ADR-019 and
ADR-023 to ADR-027 carry status notes. Appendix C lists every change by section.

**Sections, briefly.**

* **1 to 3:** status after phase 1's work so far; the bets table now shows ABI 2's cost; measured invocation speed and
  size replace expectations; execution through Java reflection is evaluated in 3.2 and rejected by ADR-026.
* **4 to 7:** the generated form and its compact encoding are taken from the golden file (dispatch on `AnyRef`, one
  cast per method, the ascribed `match`); ABI 2 and 3 and the content-dependent version (5.4); `Type.Constant` with a
  kind; `Member.visibility`; private members described only with the class author's opt-in.
* **8:** the deviations D1, D2 and D6 of `docs/phase1/annotations-and-private-access.md` are facts now: copies go into
  every inheriting class, annotation sites are not recorded yet, setter chains are not followed, a dependency's
  `$$Reflection` class stands in for the build manifest. Q-20 is answered. D3 and D2's setter question became Q-26 and
  Q-27; D4 is Q-23; D5, D7 and D8 are folded into 5.3, 10.6 and 12.5; D9 needed no change.
* **9 and 10:** the discovery seam with `spi.ModuleList`; the ABI range and the loader cast; the SPI as built; proxy call
  sites in a JVM-only class; the descriptor layer and the order of checks; private access as built; size limits as
  measured; format, integrity and extension records.
* **11 to 14:** AP0-P is still on ABI 1 and outside CI; build facts of sbt 2 and the cache key over the dependency
  classpath; section 13 renamed, with rules 9 and 10 and a new 13.7 on Scala.js and Scala Native and their platform
  semantics; CI state; scenarios 10 and 11; the budgets with verdicts; invocation and memory numbers.
* **17 to 19:** AP0's conditions marked; the roadmap split into done and remaining, with a new 18.1 for phase 1;
  every acceptance criterion of phase 1, and the phase-2 criteria that phase 1 brought forward, marked met or open.

**Registers.** Risks R1, R3, R7 to R9, R12, R13, R17 and R20 to R23 revised; R24 (platform semantics) and R25 (a
JVM-only API creeping into the shared core) added. Verified capabilities: sixteen rows added. Assumptions: A-16
narrowed to what CI does not cover, A-17 resolved by measurement, A-20 to A-23 added. Open questions: Q-2, Q-13 and
Q-14 revised; Q-19 closed by the repository and its CI on Linux and Windows (E-32); Q-20 closed by E-31, its residual
moved to Q-24; Q-21 to Q-29 added for the decisions below. Evidence E-24 to E-33 and the reports' external sources
added; the evidence kinds `rec` and `ci` defined.

**Not reconciled, or found while revising.**

* **CI on Linux.** The brief says CI runs on Linux; every report says the workflow had never run on GitHub. Both are
  true at different times: the run on `9c8d640` passed every step on Linux and Windows (E-32). The run on the current
  `master` (`421bbd9`, E-33) failed on Linux in its last check step, the private-access scenarios, at the first sbt
  call; that step's environment shows `JAVA_HOME` switched to a JDK 17 by the scala-cli setup step before it. The cause
  is assumed, not verified. The Windows job passed every step up to the annotation scenarios; that step ran for about
  69 minutes until the job's 90-minute limit cancelled it, so neither scenario script completed on Windows in CI,
  although both pass on the developer machine (E-31). The document claims CI results only for what passed.
* **Generator runs on Linux.** In E-33 the cross-module annotation scenarios pass on Linux, but their log names no
  generator run in any step, where E-31 names them on Windows. The verdicts (edits visible, incremental equal to clean)
  cannot hold without regeneration in steps b1 to b3, so the attribution in the script's output is probably wrong on
  Linux. Not resolved; worth a look when the scenario scripts are next touched.
* **Numbers that differ between reports.** Native growth per class is 11,769 bytes (E-24), 11,754 (E-27), 11,964
  (E-29), 11,953 and 11,717 (E-31); the JVM bootstrap added by the index is 17.7 ms (E-24), 11.4 and 7.2 ms (E-31).
  The reports measured different states in different sittings on a shared machine, and E-31 attributes its fall in
  native growth to runtime code, not to cheaper metadata. The document takes ABI 2's figures from E-24 and today's from
  E-31, and says so in 14.4. Not a contradiction that needs a decision.
* **The platforms spike and the current generated form.** The spike verified ABI 2's generated form from before
  dispatch on `AnyRef`; the current form and the generator's private-access delegation have not been linked for
  Scala.js or Scala Native. 13.7 says so; Q-29 would close it.
* **No contradiction between reports** needed an open question of its own: where the document and a report disagreed,
  the later report's evidence decided the fact, and every proposal is an open question below.

## Decisions of revision 1, taken on 2026-12-02

Each question was put to the owner with the report that proposes it and the evidence; the owner's decision now leads
each paragraph, and the proposal follows as it was put. The decisions are recorded in 16.4 of the architecture
document and applied in the sections named.

**Q-14 — Invocation budgets.** **Decided on 2026-12-02:** adopted as proposed; the allocation budget is gated in every CI run by the allocation test of the phase-1 completion; the time budgets are checked in each phase report until a quiet runner exists; no nightly job for now (architecture 14.4). *The proposal:* The first invocation benchmarks exist (14.4; E-29,
`docs/phase1/spi-finalisation.md` section 8). Proposed for the static backend, warm, single-threaded, at a monomorphic
call site: the public API at most 10 ns above the SPI on HotSpot and in a native image; at most the direct call plus
15 ns on HotSpot; no allocation by the descriptor layer beyond the caller's varargs array and the result; through the
SPI on HotSpot at most 5 ns for get, set and invoke with up to four arguments, and at most the direct call plus 2 ns for
construct; the error path not budgeted; megamorphic call sites set once measured. Today's worst cases are 7.5 ns, 9.6 ns
and 2.6 ns, so the budgets leave about a factor of two. *Recommendation:* adopt them; gate the allocation budget in every
CI run and the time budgets in a nightly run on a quiet runner. *What it changes:* 14.4 gains the table as budgets, Q-14
closes, and CI gains an allocation gate and a nightly job.

**Q-21 — The class-file budget.** **Decided on 2026-12-02:** re-based on 4.5 KB per generated class; met with 4,481 bytes (14.4). *The proposal:* The budget of at most 3 KB per generated class is
missed: 4,478 bytes per class with the module class (E-24, E-29, E-31). What remains is the constant pool of the dispatch
code (2.1 KB), the encoded specification (0.95 KB) and debug attributes that Scala 3.9 cannot switch off (0.5 KB). Even
every reduction considered would leave about 4 KB. *Recommendation* (E-24, E-29): re-base the budget on the measured 4.3
to 4.5 KB. *Alternative:* a module-wide type and symbol table in the index, estimated at 150 to 300 bytes per class,
not tried. *What it changes:* re-basing changes one row of 14.4 and the first-step acceptance criterion of 19 is met; the
alternative changes the encoded format (10.9) and needs a measurement first.

**Q-22 — How the clean-build budget is judged.** **Decided on 2026-12-02:** on the generator's own time plus the second pass (1.53 at the end of phase 1); storing the generated sources in sbt's action cache becomes a phase-3 goal, not part of the budget; reports give task time and own time separately (12.1, 14.4). *The proposal:* Generator plus second pass may cost at most twice
plain compilation. Measured: 2.21 with the generator's sbt task, 1.59 with the generator's own time (E-31). The
difference is sbt storing the 1,014 generated sources in its action cache synchronously, about 9.7 s per clean build on
Windows (E-24). *Recommendation* (E-24): count it as build-integration cost that phase 3 owns, and report the
generator's own time and the task time separately. *To decide:* which of the two figures the budget applies to, and
whether phase 3 must bring the task time under it. *What it changes:* the verdict of one row of 14.4 and the phase-3
acceptance criterion on build overhead.

**Q-23 — A content-dependent ABI version.** **Decided on 2026-12-02, against the recommendation:** one ABI version per generator release; every module of the current generator declares ABI 3; the runtime accepts exactly 3 until 1.0 (ADR-028, 5.4, 10.1). *The proposal:* A module that contains a
class with a private accessor declares ABI 3; every other module declares 2; the runtime accepts 2 to 3 (5.4; E-31).
ABI 3 exists because a runtime of ABI 2 would skip the new records and dispatch private members as public ones without
the layout check. *Recommendation* (E-31): keep the version content-dependent and record it in 5.4 and 10.1, which
draft 0.9 does as the current state. *Alternative:* one version for every module of a generator release; an ABI 2
runtime would then reject modules it could read. *What it changes:* if kept, nothing; otherwise the generator and 5.4.

**Q-24 — Stale copies of annotations across versions (R23).** **Decided on 2026-12-02:** build-manifest hashes of copied annotations, compared by downstream generators, in phase 3 (8.7, 18). *The proposal:* Within an sbt build, copies of an
ancestor's annotations follow every change, because the generator's cache key covers the dependency classpath (Q-20,
closed by E-31). A copy can still go stale when the run-time class path holds another version of the ancestor than the
one the module was generated against, for example after dependency eviction; the run time cannot see it.
*Recommendation* (E-31): record a hash of each ancestor's copied annotations in the build manifest (9.2), let a
downstream generator that sees the ancestor on its own class path compare it and warn, and keep copies across modules,
since forbidding them would drop the annotations of every library trait. *What it changes:* the manifest format and
the plugin work of phase 3; R23 would then be mitigated.

**Q-25 — The caller's argument array.** **Decided on 2026-12-02:** not copied; the rule is documented (7.3, 10.3). *The question:* For speed, the array of a varargs call reaches
the dispatcher without a copy (10.3; E-29). A caller that passes its own `Array[Any]` with `arr*` and changes it from
another thread during the call can make the dispatcher see a value that validation never saw. E-29 leaves the choice to
the architecture document. *Options:* accept and document it, which is the current code; or copy on every call, which
costs what the descriptor layer's rework removed. *What it changes:* a sentence in 7.3 and 10.3, or a copy in the
runtime and a few nanoseconds per call.

**Q-26 — `Member.isAccessible`.** **Decided on 2026-12-02:** dropped (7.3). *The question:* It is in the API of 7.3 but not implemented: non-public members
are described only through the class author's accessor, so every described member is accessible (E-31).
*Recommendation* (E-31): document it as `true` for every described member, or drop it. *Third option:* describe
non-public members of classes without an accessor as metadata only, as draft 0.8 allowed, which gives `isAccessible` a
meaning and makes private members visible to frameworks that only read metadata. *What it changes:* 7.3, 7.4 and the
generator's selection of members.

**Q-27 — Setter override chains in the effective view.** **Decided on 2026-12-02:** not followed for now; setters dropped from the property row of 8.7, to be revisited when a framework needs them. *The question:* The effective view of a property follows
overridden getters only; an annotation written on a trait `var` sits on its getter (8.7; E-31). *Recommendation*
(E-31): either add setter chains to the property row of 8.7 or drop setters from it. *What it changes:* 8.7 and, if
added, the generator's override references for setters.

**Q-28 — Freezing the SPI shape now.** **Decided on 2026-12-02:** frozen now; only additive changes from here on; a change to the dispatch contract needs a new ABI version, also before 1.0 (ADR-028, 10.1). *The proposal:* E-29 recommends freezing the SPI as it is:
dispatch on `AnyRef`, separate dispatch methods, `ModuleList`, with `update`, `…WithDefaults`, `newArray` and
`ByNameCall` added under the same conventions. The roadmap freezes API and ABI only in phase 6 (18). *What it changes:*
if adopted, later changes to the dispatch contract need a new ABI version even before 1.0; phases 2 to 5 would add to the
SPI only additively.

**Q-29 — A link check against JVM-only APIs.** **Decided on 2026-12-02:** built with phase 3's plugin extraction (13.7, 18). *The proposal:* A compile-only check cannot find JVM-only APIs in
the shared code, because Scala.js and Scala Native compile against the JDK's classes; only linking a program that
reaches the whole API finds them (13.7; E-26, E-29). The check would build `reflection-api` and `reflection-runtime` as
a `projectMatrix` for the JVM, Scala.js and Scala Native, link one program with `fastLinkJS` and `nativeLink`, and run in
one Linux CI job. *Recommendation* (E-29): build it with phase 3's plugin extraction, which rewrites the same project
references. *Alternative:* wait until the platforms are taken up after 1.0, at the risk of R25. *What it changes:* the
build definition, CI, and the roadmap of phase 3.

**Related, Q-2 — the default discovery scope** (phase 6). Not new, but E-31 proposes a step before it: measure native
growth on a variant of the synthetic module in which a share of the classes override annotated members and derive
`PrivateAccess`, since the margin to the native budget is about 0.3 KB per class. *What it changes:* one measurement
programme before phase 6.

## Decisions of revision 2, on the questions the phase-1 completion raised

Each question was put to the owner with the completion report's recommendation; the decision now leads each
paragraph (`docs/phase1/completion.md`, E-34). Q-34 was first decided in its approach and then, in revision 4, on
phase 1b's measurement (`docs/phase1/phase1b.md`, E-37).

**Q-30 — `InaccessibleMemberException`.** **Decided on 2026-12-02:** removed from the error model of 7.5; the exception class itself is removed in phase 1b. *The question:* Since ADR-027 no member is described without its
accessor, so the exception cannot be raised (7.5; E-34, deviation D9). *Recommendation:* remove it from 7.5, or keep it
for the Java members of phase 2 with a note. *What it changes:* the error model of 7.5 and one exception class.

**Q-31 — Members of ancestors without descriptor.** **Decided on 2026-12-02:** the flattening rule of 7.4 and ADR-012 stays as built and is stated, with its limits (generic flattened members not invocable, defaults not filled, the conservative overload rule); phase 4 replaces the copies of large library ancestors by skeleton types, described once and resolved like described bases, after measuring on the corpus. *The question:* They are flattened into every first described
subclass (7.4, ADR-012). Generic ones are described but not invocable, their defaults are not filled (R109), and a
flattened method overloaded with a method of another owner with as many parameters is not invocable, because the
dispatch call could be ambiguous. Flattening the standard library's collection members tripled the encoded
specifications of scalatest-core, from 0.47 to 1.51 MB (E-34, D5, D17, open issues 3 and 8). *Recommendations,* each to
be measured on the corpus first: let the default-getter macro select inherited getters and render generic signatures
as seen from the subclass; dispatch flattened members through an ascription to the declaring ancestor, or keep the
conservative overload rule and state it; describe large library ancestors once, as skeleton types whose members are
resolved like those of described bases, instead of copying them. *What it changes:* 7.4, the generator, and the size
of generated code for classes that extend library traits.

**Q-32 — `newArray` across modules.** **Decided on 2026-12-02:** stays with the `@arrays` opt-in; a build setting comes only on demand, in phase 3. *The question:* A class that occurs as an array element only in another
module's signatures gets array creation only with `@arrays` (7.2; E-34, D2). *Alternative named by the report:* a build
setting listing such classes, read by the generator of the module that declares them; the report finds it not trivial.
*What it changes:* 9.1's settings and the plugin.

**Q-33 — Phases for what phase 1 left out.** **Decided on 2026-12-02:** a short phase 1b before phase 2 delivers `fields` and `Field`, `sealedChildren`, `TraitDescriptor`, `Property.constructorParameter`, `typed[W]` and the removal of the `InaccessibleMemberException` class; `metaAnnotatedWith` moves to phase 2, `typeInfo` and the conformance-based `subtypesOf` to phase 4 (architecture 18, 19). *The question:* Not built: `fields` and `Field`,
`sealedChildren`, `TraitDescriptor`, `Property.constructorParameter`, `typed[W]` (7.2, 7.3); `metaAnnotatedWith`,
`typeInfo` and conformance-based `subtypesOf` (9.4) (E-34, D13, D14). The report sketches the queries: a
meta-annotation closure built at assembly, a `TypeInfo` for opaque types and aliases, the subtype test of 6.8 for the
filter. *What it changes:* the deliverables of phases 2 to 4 in section 18.

**Q-34 — The native size budget.** **Decided on 2026-12-02, on phase 1b's measurement (E-37):** the native budget is stated per described member, on the metadata alone (the executable with metadata minus the executable with the application made reachable): **at most 450 bytes per member**, measured on the synthetic and on the realistic module in every phase report. The total growth per class and per member, the application share and the fixed share from the two-size fit are reported without a budget. There is no per-class native budget any more. The application share is left to the scope decision of Q-2 in phase 6, with the realistic module as its measurement (architecture 14.4, R7, Q-2). *Phase 1b's measurement:* the metadata alone costs 385 bytes per member on the synthetic module (387 in the worst case) and 408 on the realistic module of `scripts/GenerateRealistic.java` (1,088 classes, 16.2 members per class); a realistic class grows the executable by 26,266 bytes, 74 % of it application code made reachable; the synthetic module's per-class margin to 12,000 bytes had shrunk to 18 to 43 bytes. The report proposed the per-member budget, the unbudgeted figures and Q-2 for the application share as decided, and, only if a per-class total were kept as well, 12.5 KB; the owner kept none. *Approach decided earlier on 2026-12-02 (revision 3):* before re-basing, phase 1b measures native growth with the method of 14.4 on a more realistic module (larger classes than the synthetic ones; a mix of annotated overrides, `derives PrivateAccess`, arrays and defaults); re-basing is decided on that result; until then phase 2 stays within the current budget. *The question, as put at the end of phase 1:* 11,839 bytes per class against 12,000, 11,879 in the worst
case: a margin of 121 to 161 bytes. Phase 1's growth came from runtime code that metadata makes reachable, not from
generated code (14.4, E-34). *Recommendation:* re-base it together with the class-file budget before phase 2 adds Java
members, or measure growth on a module whose classes are larger than the synthetic ones, where the fixed runtime share
weighs less. *What it changes:* one row of 14.4, and whether phase 2 must stay within today's margin.

## Decisions on the proposals of phase 2 (revision 6)

The phase-2 report put seven proposals to the owner (`docs/phase2/report.md`, section 12; E-40), and an eighth, P8, in its addendum (section 17). Each was accepted as
proposed on 2026-12-02; the decision leads each paragraph.

**P1 — A stable object as an annotation argument.** **Decided on 2026-12-02:** a stable object stays encoded as an
enum case within format 2, `EnumCase(enumType = the object's SymbolId, name = its simple name)`, recognisable by the
`SymbolId` ending in `.`; `AnnotationValue.ObjectRef` is added only together with another reason to raise the format
version (architecture 8.1, ADR-011). *The question:* `AnnotationValue` has no case for an object (D3). A new case would
be a new value tag, which a reader of format 2 cannot skip, so it would need format 3.

**P2 — `Constructor` as an annotation site.** **Decided on 2026-12-02:** `Constructor` is an annotation site in 8.1.
*The question:* 8.1 listed no site for an annotation written on a constructor (`@Inject def this(...)`), and `Method`
would mislead (D1).

**P3 — Defaults of annotation classes without descriptor.** **Decided on 2026-12-02:** they are unknown; framework
annotations, the case that needs defaults, are compiled with the plugin (architecture 8.1, 8.3, 16.6). *The question:*
the inspector has no default-getter bodies for classes from the class path, so the defaults of an annotation class from
a library without the plugin cannot be read; `values` then holds the explicit arguments (D4).

**P4 — Meta-annotations of annotation classes without descriptor.** **Decided on 2026-12-02:** they are stored once per
module that uses them (architecture 8.5, 9.2). *The question:* 8.5 said "once"; that holds per annotation class where it
has a descriptor, while one without is stored in a carrier class's specification and an index entry of each module that
uses it (D5). *Reason given:* they are few, and the alternative, a type table in the module index, would grow the index
format for little.

**P5 — Static members of Java classes.** **Decided on 2026-12-02:** static members appear as members of an
`ObjectDescriptor` whose `instance` is a marker (architecture 7.4). *The question:* no Java object exists for the
statics; the companion of kind `Object` hands out a runtime marker, its members accept any non-null target, its
run-time class is the Java class and its binary name `p.C$` names no JVM class (D8). Frameworks see static members as
members of an `ObjectDescriptor`, as they see a Scala object's.

**P6 — Java-only modules.** **Decided on 2026-12-02:** a module with Java classes and no TASTy is described through a
carrier TASTy file handed to the inspector at the generator's entry point; phase 3 implements it (architecture 9.1,
18). *The question:* the TASTy inspector needs at least one TASTy file, so such a module is reported (R116) and not
described (D11). The report proposes one small TASTy file of `scala-ee-reflection-api`; the extractor already ignores
what is not under the class directory.

**P7 — The phase-2 golden test and scans.** **Decided on 2026-12-02:** they join the root's lists; phase 3 implements
it (architecture 14.1, 18). *The question:* the phase-2 fixtures have their own golden test, scan and negative check in
a separate block at the end of `build.sbt`, so that the root's lists stayed untouched for phase 3 (D15).

**P8 — The defaults of an occurrence written through a secondary constructor.** **Decided on 2026-12-02:** every
annotation occurrence records which constructor it calls, as an extension record that a reader of format 2 skips; the
runtime then fills `values` with the defaults of that constructor, not the primary one's. It is built with the next
change of the annotation records, not now (architecture 8.1). *The question* (section 17 of the phase-2 report, after
the fix of the corpus regression): the runtime fills `values` with the defaults of the primary constructor also for an
occurrence written through a secondary constructor, whose parameters are different ones, so its `values` show those
defaults beside the secondary constructor's arguments. *Alternative named by the report:* merge defaults only when
every explicit name is a parameter of the primary constructor; cheap, but wrong for overloads that share names. The
fixtures do not have this case, and the corpus was not searched for it.

## Decisions on the questions of phase 3 (revision 7)

The phase-3 report gave evidence and a proposal for each of Q-3, Q-13, Q-17 and Q-18 (`docs/phase3/report.md`, section
10; E-42). The owner decided them on 2026-12-02; the decision leads each paragraph.

**Q-3 — Support for sbt 1.x.** **Decided on 2026-12-02:** no sbt 1 support in 1.0. The generator's command line is the
integration point for other build tools; a thin sbt 1 plugin comes only on demand (architecture 5.5, 12.4, 16.6).
*The question:* sbt 1 has no action cache of the kind the plugin uses throughout (the cached generator task, the declared
archive, uncached inputs, the `platform` key), and the plugin is Scala 3 source of sbt 2's metabuild, while an sbt 1
plugin is compiled with Scala 2.12. *The report's estimate:* a second plugin source tree of about 500 lines with its own
scripted tests, two to three days, and every later change to the wiring made twice.

**Q-13 — Partial extraction.** **Decided on 2026-12-02:** no partial extraction in 1.0; revisit when a measured module's
edit cycle approaches the budget, with the conditions of section 10.2 of the phase-3 report (architecture 12.3, R1).
*The question:* the probe gave 69 ms for one TASTy file and 2,127 ms for all 1,012 of the synthetic module, so an edit
would save at most about 0.6 to 1.3 s of its 2.29 s edit cycle, against a budget of 4 s; a correct partial run must
also find the subclasses of a changed class, the array element types its signatures name, every class when the
dependency classpath or the selection changed, and the classes whose TASTy Zinc left stale. *The conditions:* keep the
previous run's model next to the archive; re-extract the recompiled classes, their subclasses in the module and the
array element types their signatures name; fall back to a full run whenever the dependency classpath or the selection
changed or a TASTy file is unreadable; accept it only if the scenarios of 14.3 still give incremental equal to clean.

**Q-17 — Mitigation for R20.** **Decided on 2026-12-02:** an unreadable TASTy file in the module's own class directory is
an error of the generator task by default, which stops the build; R111 stays a warning for library classes; the
generator still describes the rest (R4); an upstream report to Zinc is the owner's to file. Built in the follow-up
of phase 3 (`docs/phase3/report.md`, section 16): `compile` runs the pass and fails with the R111 errors; the corpus run keeps R111 a warning for library classes through the generator option `--own-unreadable` (architecture 12.1, 12.3, 14.3, R20). *The question:* under sbt 2 automatic recompilation is not possible from a
plugin, because the action cache restores the stale output until `clean`; degradation per annotation is not possible,
because the inspector rejects the whole file and every file that refers to its classes; a diagnostic alone, the state
of phase 3, lets a plain `compile` pass with classes missing from the registry, and `run`, `test` and `package` then
work with a registry that lacks them.

**Q-18 — TASTy of generated classes in the JAR.** **Decided on 2026-12-02:** the `$$Reflection` TASTy files are left out
of the JAR; `Module.tasty` stays. Built in the follow-up of phase 3, which shrank the synthetic module's JAR by 37 % (architecture 12.1). *The question:* they are the
largest part of a described module's JAR, 37 to 46 % compressed, and nothing reads them at run time or when downstream
modules compile; tools that scan TASTy do, and the first run of the adoption test adopted a `$$Reflection` class because
a glob matched it. `Module.tasty` stays, because the Scala 3 compiler needs it to compile the module list of Scala.js
and Scala Native.

## Decisions on the proposals of phase 5 (revision 8)

The phase-5 report put nine proposals to the owner (`docs/phase5/report.md`, section 11; E-45). Each was accepted as
recommended on 2026-12-03; the decision leads each paragraph. The follow-up of phase 5 built items 3 and 4; item 2 was
re-decided the same day as option (a), after the follow-up found option (b) unworkable (revision 9).

**1 — The stored form of a key.** **Decided on 2026-12-03:** full JVM method descriptors (`find(I)Ljava/lang/String;`);
the key is the descriptor without its return type (architecture 11.3, 10.9). *The question:* 11.3 stored the key only;
the return type lets the generator apply the JDK's return-type rule across the traits of a shape and the runtime convert
a value-class result, at about 28 bytes per key in a proxyable trait's class file.

**2 — A value-class result under a shared generic key.** **Re-decided on 2026-12-03, option (a):** such a trait stays not
proxyable (R131), as phase 5 built it, because the JDK passes the same `java.lang.reflect.Method` to both proxy methods of
one key, so no handler can tell which was called; `Method.getReturnType` is not allowed at the proxy boundary, and
ADR-007 is unchanged (architecture 11.3, 11.4). *History:* the owner first chose option (b), allowing
`Method.getReturnType` so that a miss could pick the entry by the full descriptor; it rested on the report's assumption
that the JDK passes two `Method`s for one key. The follow-up built it and found the assumption false (section 17.1 of
the phase-5 report): the proxy class of `[LabelHolder]` has both `get()String` and `get()Object`, and the JDK hands both
the `Method` of the foremost interface that contains the method, obtained with `Class.getMethod`, which returns the most
specific return type; only a shape with the generic interface foremost passes each method its own `Method`, and the
generator's shapes, minimal sets in canonical order, do not guarantee that. The attempt was reverted. The report named
a third option, (c): register such a class's shape with the generic declaring trait added and placed first, and pick by
`getReturnType`; it would change 11.4 twice and rest on the JDK's "foremost interface" rule, and was not chosen.
*The question:* a member returning a value class under a key that a generic member it overrides shares with another
return type (`NameBox extends GBox[Name]`).

**3 — Shapes from producer result types and parameter annotations.** **Decided on 2026-12-03:** two meta-annotations,
`@proxiedResult`, whose annotation on a method, `val` or `def` requests the shape of the result type, and
`@proxiedParameter`, whose annotation on a parameter requests the shape of the parameter's type. Built in the follow-up of
phase 5, with R136 and R137, and with `@proxiedResult` taking precedence over `@proxied` on a member (architecture 11.4,
12.5). *The question:* 11.4 gives a member annotation one meaning, intercepting the declaring class; the CDI draft needs
producer results (RR-3) and `@Delegate` parameters (RR-22).

**4 — A class without proxyable trait that requests a shape.** **Decided on 2026-12-03, option (b):** `@proxied(optional
= true)`, whose requests report R130 as an info; an interceptor binding stays a warning. Built in the follow-up of phase
5: R130 is an info when every route from the annotation to `@proxied` says `optional = true` (architecture 11.5, 12.5).
Whether `@proxiedResult` and `@proxiedParameter` take the same argument is open (Q-45). *The question:* 11.5 requires
R130, while the CDI draft asks for no diagnostic for such a class (RR-21); options were keeping the warning, the optional
flag, or dropping R130.

**5 — Request inheritance.** **Decided on 2026-12-03:** kept; a downstream annotation that must not be inherited carries
`@notInherited` (architecture 11.4). *The question:* phase 5 built requests inherited from base classes and traits as
effective annotations are (8.7), while CDI reads type-level annotations from classes only.

**6 — `ProxyTesting`.** **Decided on 2026-12-03:** kept as a documented test seam until a test kit exists in phase 6
(architecture 11.6, 18). *The question:* a public object of the runtime with a factory of another creation function,
used by the native-image check with JSON-only registration and by unit tests.

**7 — The native budget's measurement (Q-40).** **Decided on 2026-12-03:** the budget stays on metadata alone, measured as
the median of three builds of the realistic module, and a change between two commits is judged by the executables with
metadata (architecture 14.4; Q-40 closed). *The question:* the third executable, "without metadata, application
reachable", moved by 102 KB and 410 KB between builds of one commit, so metadata alone moved between 397.3 and 426.8
bytes per member for code that was the same; the executables with and without metadata were stable to about 30 KB.

**8 — Allocation with interceptors on C2.** **Decided on 2026-12-03:** (a) the allocation criterion of 19 is stated as met
without interceptors and with one on both JITs, and for every chain on the Graal JIT, with the C2 figure for longer
chains recorded in 11.8; (b) a phase-6 experiment looks for a context form that C2 can scalar-replace through a
recursive chain, with a JMH check (architecture 11.8, 18, 19). *The question:* with three interceptors on C2 the three
context values, 120 bytes, escape; the contexts are values by design (11.6).

**9 — The comparison with 11.8.** **Decided on 2026-12-03:** 11.8's table is replaced by phase 5's measurements, made
beside AP0-P on one day, and stays "indicative" (architecture 11.8). *The question:* against AP0-P's old figures the
native path without interceptors was 0.35 ns over and C2 with three interceptors 22 ns against 13 for two, while AP0-P
itself measured up to 11.24 ns and 24.4 ns on the same day.

## Decision on Q-P11 of the Scala EE Property Framework (revision 9)

**Q-P11 — Scala.js before 1.0.** **Decided on 2026-12-03:** Scala EE Reflection supports Scala.js for its core before
1.0, not only after it. The core is the registry, descriptors, members, annotations, the plugin for Scala.js projects and
the module list. Proxies stay JVM-only. Scala Native artifacts are published and linked in CI, without a support promise
before 1.0. The work package "Scala.js core" runs now, on its own branch and before phase 4: it publishes the Scala.js and
Scala Native rows of the `projectMatrix` builds permanently, adds conformance tests on Node.js for the core, a Scala.js
sample build and CI (architecture N6, 13.7, 18). *The question*, raised by the Scala EE Property Framework: N6 made
Scala.js and Scala Native goals after 1.0 (decided 2026-12-01); a downstream framework that targets Scala.js needs the
reflection core there earlier. What existed: the generated code runs unchanged on both platforms, the discovery seam and
the module list are built, and a link check runs the AP0 domain fixture on Node.js and natively (E-26, E-42, E-45).

## Decisions on the proposals of the Scala.js core (revision 10)

The report of the Scala.js core put seven proposals to the owner (`docs/platforms/scalajs-core.md`, section 10; E-48).
Each was accepted as proposed on 2026-12-03; the decision leads each paragraph.

**P1 — A `@static` field on Scala.js.** **Decided on 2026-12-03:** described, not readable, with R112 as an info
(architecture 13.7, 12.5). *The question:* Scala 3's Scala.js back end crashes on any read or write of a `@static` field
from outside its class, and `fullLinkJS` refuses the class; the author cannot change that, so a warning would fire for
every such field in every Scala.js build. Alternatives were R112 as a warning, or leaving the property out.

**P2 — The lines that print platform semantics.** **Decided on 2026-12-03:** the seven lines stay and stay pinned, and
14.1 is corrected (architecture 14.1, 13.7, R24). *The question:* phase-1 checks 16, 20 and 44, three private-access
lines and phase-1 check 47 differ between the JVM and Node.js exactly as 13.7 describes; rewriting them would change
lines that are compared with native images today.

**P3 — The runtime's scope on Scala.js and Scala Native.** **Decided on 2026-12-03:** a compile-scope dependency, as
built (architecture 12.2). *The question:* the linkers read `Compile / fullClasspath`, which holds no `Runtime`
dependency; the alternative, a configuration of the plugin's own on those platforms, would keep the POM's scope at
`runtime` with more plugin code.

**P4 — A size budget for Scala.js.** **Decided on 2026-12-03:** none; `jsSize` is reported in CI without a gate
(architecture 13.7, 14.2). *The question:* the growth per class, 4,507 bytes raw and 237 with gzip, is stable against the
platforms spike and small compressed.

**P5 — The Scala 3 defect with `@static` on Scala.js.** **Decided on 2026-12-03:** it is to be reported upstream, by the
owner, with the reproduction in the evidence of E-48 (architecture 13.7). *The question:* a report to scala/scala3 is a
publication, so only the owner files it.

**P6 — Phase 2's Java checks on Scala.js.** **Decided on 2026-12-03:** `[SKIP]` lines with the reason, counted in the
summary, as built (architecture 14.1, 13.7). *The question:* Scala.js compiles no Java sources; the alternative was to
leave the checks out silently.

**P7 — `Type.toString` of constants.** **Decided on 2026-12-03:** it follows the kind, like `show` (architecture 6.3).
*The question:* the registry dumps printed constant types with `toString`, so `Float` and `Double` constants differed
between the JVM and Node.js; the change leaves every JVM text as it was. The alternative was to revert it and pin the
four dump lines.

## Decision on generated proxies for traits and classes (revision 11)

**Class proxies on every platform.** **Decided by the owner on 2026-12-03:** "Ja, Klassen-Proxies! damit wir auf jeder
Plattform den gleichen Mechanismus haben." Generated proxies for traits and classes replace the JDK interface proxies of
phase 5, the same mechanism on the JVM, in a native image, on Scala.js and on Scala Native (architecture ADR-029, which
supersedes ADR-023; section 11). *The question:* ADR-023 allowed only JDK interface proxies, which exist on the JVM and in
a native image only, need a trait for every contextual or intercepted bean, do not intercept self-invocation and need
key tables and a native-image registration per shape (E-45).

Milestone 1 of that work stopped, as its brief required, with five decisions; the owner took them **as recommended on
2026-12-03** ("Ja, wie empfohlen"; `docs/proxies/generated-proxies.md`, section 10):

* **D1 — Interception: the proxy is the instance (S4).** A generated subclass, constructed once with the class's own
  arguments, runs the chain and ends in `super`; self-invocation is intercepted, `proceedToTarget` serves CDI's RR-27.
  *Rejected:* delegating proxies for interception, which cannot intercept self-invocation.
* **D2 — Client proxies of classes only after a build-time inertness check (S5).** *Rejected:* unchecked placeholders
  (S1), an author's proxy constructor (S2) and a companion opt-in (S3), which milestone 1 showed to throw or corrupt
  state silently.
* **D3 — A reachable `val`, `lazy val` or concrete `var` blocks a delegating proxy.** *Rejected:* the `StableRealizable`
  macro, which `-Xcheck-macros` rejects, and a compiler plugin that changes user classes.
* **D4 — A syntactic inertness rule with a fixed allowlist.** *Rejected:* an author's assertion of inertness, which is S2
  again.
* **D5 — ABI 4.** *Reason:* the proxy part of the dispatch contract changed, and ADR-028 requires a new version for that, also before 1.0. *Rejected:* keeping ABI 3.

## Decisions of 2026-12-03 under the owner's standing instruction (revision 11)

The owner instructed on 2026-12-03: "Arbeite das Projekt komplett durch, nimm bei jeder Entscheidung deine eigene
Empfehlung und frag nicht nach." The decisions below were taken under that instruction, each by the recommendation of
the report that raised it or, where the report gave none, of the session that decided it; the decision leads each
paragraph, then the reason and the alternative not taken. They can be revisited like any owner decision.

### The open points of the generated proxies

From the closing summary of `docs/proxies/generated-proxies.md` (11.7; E-50).

**(1a) — R138 and R139 for classes that also have a trait shape.** **Decided on 2026-12-03:** reported only for a class
without a trait shape (architecture 11.4, 12.5). *Reason:* for a class with a proxyable trait the missing class form
changes nothing a user can act on; the info would be noise in every build. *Rejected:* reporting them for every
requesting class.

**(1b) — Which class forms a request generates.** **Decided on 2026-12-03:** a request can name its class forms, S4, S5 or
both, with both as the default; built in 6a-P (architecture 11.4, 11.8). *Reason:* an open class with both forms costs
27.9 KB of native executable and 6.4 KB of class files more, and a program that creates any delegating proxy of a module
carries every S5 class of it; CDI needs S5 only for normal scopes. The default keeps today's behaviour. *Rejected:*
always both forms, which makes every program pay for forms it never uses; and inferring the forms from the scope, which
would put CDI's semantics into Reflection.

**(1c) — The constructor S4 uses.** **Decided on 2026-12-03:** the public primary constructor only; CDI's RR-28
(secondary and `@Inject` constructors) is decided in 6a-P against the CDI draft (architecture 11.4, 11.9). *Reason:*
the primary constructor is the one every Scala class has and the one the inertness rules reason about; a second
constructor form doubles the generated cases before a consumer has asked for it in code. *Rejected:* supporting every
public constructor now.

**(2) — The reason texts in the index (Q-44).** **Decided on 2026-12-03:** stored once in the index's string table, under
ABI 4; built in 6a-P (architecture 10.9, 11.8). *Reason:* the same text costs 132 bytes per final requesting class,
13,200 bytes in the 100-shape module, and up to 163 bytes per non-proxyable trait; ABI 4 is not released, so the change
needs no further ABI version. *Rejected:* a reason code expanded by the runtime (Q-44's first form), which moves the
texts into the runtime of every program and couples the runtime to the generator's wording; and keeping the texts as
they are.

**(3) — Section 19's allocation criterion.** **Decided on 2026-12-03:** "nothing beyond the generated override's argument
array and boxes"; under it phase 5's verdicts stand (architecture 11.8, 19). *Reason:* the criterion spoke of the JDK
proxy's own array and boxing, and no JDK proxy is left; the generated override builds exactly that array. *Rejected:*
"zero allocation", which the design does not reach with an `Array[Any]` dispatch, and dropping the criterion.

**(4) — Three interceptors in a native image.** **Decided on 2026-12-03:** the path is profiled in 6b; without a fix there,
11.8's new values become the reference of the overhead criterion (architecture 11.8, 19). *Reason:* 1.7 ns (+14 %) over
phase 5 with every other variant faster, while the harness's own baselines moved by up to 0.7 ns between runs; a
regression of that size deserves a profile before it is accepted. *Rejected:* accepting the new values now, without a
profile; and holding the merge of the generated proxies for it.

**(5) — Proxies and the Scala.js core.** **Decided on 2026-12-03:** proxies join the Scala.js core's support promise before
1.0; on Scala Native they run like everything else, without a promise (architecture 13.7, N6). *Reason:* the owner's
reason for class proxies was one mechanism on every platform, and the phase-5 suite already passes on Node.js; leaving
proxies out of the promise would keep a JVM-only exception that no longer exists. *Rejected:* keeping proxies outside
the promise until after 1.0.

**(6) — The report's statements.** **Decided on 2026-12-03:** revision 11 of the architecture document adopts them.
*Rejected:* none; the alternative was a document that describes JDK proxies after they are gone.

### The proposals of phase 4

From `docs/phase4/report.md`, section 11 (E-51).

**P1 — Q-7: signature skeletons by default.** **Decided on 2026-12-03:** `--signature-skeletons` is on by default; the
default changes in 6a-T (architecture 6.5, 12.4). *Reason:* without them `ArrayBuffer[String] <: Seq[String]` is
`Unknown`, `unify` against `Repository[String]` is `Undecided`, and 35.6 % of the oracle's pairs are `Unknown`; CDI's
RR-8 needs them; they cost 2 to 5 % of the encoded specifications in the corpus and about 14 KB of the realistic
module's native image, under the spread between builds. *Rejected:* keeping them off and letting consumers see
`Unknown`.

**P2 — Q-8: an index of extension methods.** **Decided on 2026-12-03:** no generated index; a lazy registry query over the
described extension methods with the conformance algebra, built only when a consumer asks for it, after 1.0
(architecture 9.4, 18). *Reason:* no consumer has asked, and an index would cost metadata in every module. *Rejected:* a
generated index by receiver type now.

**P3 — Members of library ancestors (milestone 5).** **Decided on 2026-12-03:** the term **library descriptor** (P3 (a)),
so that "skeleton" keeps 6.5's meaning; design (b) to (e) of the report accepted: a full descriptor of a library
ancestor, generated by the first module with a described subclass unless a build manifest lists it, its metadata class
in that module's generated package, visible and resolved like an adopted class, for every accessible ancestor whose
members are flattened today. Built after 1.0, as an opt-in build setting; in 1.0 flattening stays as documented
(architecture 6.5, 7.4, ADR-012, 18). *Reason:* milestone 5 turned out three to five days of work with design questions
of its own, and its gain is concentrated in modules whose classes extend the standard collections; 1.0's semantics do
not depend on it. *Rejected:* building it before the freeze, which would delay 1.0 for an optimisation of metadata size;
and dropping it.

**P4 — The type document as built.** **Decided on 2026-12-03:** `MetadataModule.types` as an additive SPI member under ABI
4, and the document `anjunar-types 1` with format-3 type records (architecture 9.2, 10.1, 10.9). *Reason:* additive, as
ADR-028 allows; modules without it answer `Unknown`. *Rejected:* a new ABI version for it.

**P5 — Format 3 only where needed.** **Decided on 2026-12-03:** a specification with a bound lambda parameter is format 3,
every other stays format 2 (architecture 10.9). *Reason:* readers of format 2 keep reading everything they could.
*Rejected:* format 3 for every specification of a release.

**P6 — `subtypesOf` and generic subclasses.** **Decided on 2026-12-03:** a generic subclass is not returned for an applied
type argument; `unify` finds it (architecture 6.8, 9.4). *Reason:* `subtypesOf[Repository[User]]` answers "is every
instance a `Repository[User]`", and for `GenericRepository[T]` that is false; CDI's bean resolution is `unify`'s job
(RR-7). *Rejected:* returning generic subclasses from `subtypesOf`, which would make its answer depend on an unstated
instantiation.

**P7 — The rest of phase 4.** **Decided on 2026-12-03:** milestone 6, the renderer's limits (parameters of opaque types and
CDI's RR-20, F-bounds, higher-kinded members, top-level definitions), goes into 6a-T, before the freeze; refinements
stay unsupported. Milestone 5 becomes the library descriptors after 1.0 (P3); milestone 7 is settled by P1 and P2
(architecture 6.10, 7.4, 16.6, 18, 19). *Reason:* RR-20 is a CDI requirement and the limits are part of the API users
see at 1.0; milestone 5 is not. *Rejected:* the report's order, milestone 6 then 5, both before 1.0.

### Further decisions

**Q-45 — `optional` on `@proxiedResult` and `@proxiedParameter`.** **Decided on 2026-12-03:** yes, as on `@proxied`;
built in 6a-P with CDI's RR-21 (architecture 11.4, 12.5). *Reason:* one rule for every request: a producer of normal
scope whose result type has no proxy form gets R136 as an info, as a class does with R130. *Rejected:* requests of
different strength by annotation, which CDI would have to explain to its users.

**Q-43 — JDK interfaces in proxy shapes.** Not decided here: it is assigned to 6a-P with CDI's RR-15, because the answer
depends on what the CDI draft needs from `java.sql.Connection`-like interfaces, and since ABI 4 a shape needs a member
list written from described members (architecture 11.3, 16.4).

**The cut of phase 6.** **Decided on 2026-12-03:** phase 6 is cut into 6a-T (milestone 6 of phase 4, P1, the value-class
`null` check, `@unreflected` on members, P8 of phase 2, CDI's RR-13 and RR-23), 6a-P (`ofInstance` for generated
proxies, decisions (1b), (1c) and (2), CDI's RR-3, RR-12, RR-15, RR-19, RR-21, RR-24, RR-28 and RR-29, the open proxy
points, the phase-5 leftovers) and 6a-X (Scala Native sample, scripted test and check suites; Scala.js with Scala Next;
scenarios and the ABI run with 3.10.1; the 16 class files that differ between Linux and Windows; a check of the
collection types the runtime instantiates), which run in parallel; then 6b (performance, native, build-time
initialisation and RR-14, the native-image notes of 13.2, megamorphic call sites, Q-2 from measurements, RR-5); then 6c
(API and ABI freeze, the experimental features of 16.5, MiMa and TASTy-MiMa in CI, a test kit instead of
`ProxyTesting`, the user guide, the framework-author guide with the RR-10 contract, the compatibility matrix, 1.0)
(architecture 18, 19). *Reason:* the three 6a parts touch disjoint code and can run on separate branches; measuring
(6b) needs their code; freezing (6c) needs the measurements. *Rejected:* one phase 6 in sequence, which serialises
independent work; and freezing before measuring, which would freeze what 6b may need to change.

**R26 — The soundness of the inertness rule.** Recorded as a risk on 2026-12-03 (architecture 16.1): the rule is closed
by construction, but that its listed forms are inert is reasoned, not proven; a wrong acceptance would run a side effect
once more per delegating class proxy. Mitigation: the rule stays conservative, the allowlist widens only with a test
per entry, and the trait route remains.

## Decisions of phase 6a-X (revision 12)

Taken by session 6a-X on 2026-12-03 under the owner's standing instruction of that day ("nimm bei jeder Entscheidung
deine eigene Empfehlung und frag nicht nach"), each as its report recommends (`docs/phase6/platforms.md`, 10.1; E-53),
and adopted in revision 12 unchanged. The decision leads each paragraph, then the reason and the alternative not taken.

**X1 — The 16 class files that differ between Linux and Windows.** **Decided on 2026-12-03:** fixed, not excluded: Scala
and Java sources are `text eol=lf` in every working tree (`.gitattributes`), and the job `determinism` fails on any
difference of class or IR files (architecture 12.3, 14.2). *Reason:* the cause was found and reproduced: TASTy
positions of the inlined `DefaultArguments.get` in a CRLF checkout of the api's sources; with LF sources the files are
identical, so a strict comparison costs nothing and catches the next difference. *Rejected:* excluding the 16 files
from the comparison, which would hide any future difference in them.

**X2 — The check of collection types on the runtime path (R7).** **Decided on 2026-12-03:** `collectionUsageCheck` reads
the class files of api and runtime, pins every `new`, call, module read and lambda among the collection classes, calls
by method name, keeps the list exact in both directions, and enforces it with Scala 3.9.0, whose output is published
(architecture 14.4, R7). *Reason:* both cases of phase 4 were calls (`indices`, `distinct`) whose instantiated classes
live inside the library, so only a check by method catches them; a use that disappears must leave the list, or it
grows stale. *Rejected:* checking classes only; an allowlist without the "no longer used" rule.

**X3 — The link mode of the Scala Native suites.** **Decided on 2026-12-03:** debug mode, Scala Native's default
(architecture 13.7). *Reason:* the checks check the generated code and the runtime, not the optimiser; `release-fast`
takes several times the link time for ten executables. *Rejected:* `release-fast`.

**X4 — Where the Scala Native suites run in CI.** **Decided on 2026-12-03:** on Linux only; the scripted test on Linux and
Windows (architecture 13.7, 14.2). *Reason:* Windows is covered by the local runs of the report, the scripted test and
the link check; a Windows row would add about 30 minutes of a second runner for a platform without a support promise.
*Rejected:* a Windows row of `scala-native`.

**X5 — `TrieMap` for the invocation attributes.** **Decided on 2026-12-03:** the runtime keeps its own map on every
platform, although `TrieMap` links and works on Scala Native 0.5.13 (architecture 13.7). *Reason:* proxies are inside
the Scala.js support promise, and Scala.js does not link `TrieMap`; one implementation for every platform is simpler
than a platform seam. *Rejected:* `TrieMap` on the JVM and Scala Native only.

**X6 — Phase-1 check 11 on Scala Native.** **Decided on 2026-12-03:** the check tests element classes only where the
platform has them (`Platform.arrayComponentTypes`, false on Scala Native, where every reference array is an
`ObjectArray`) and prints the class names, which are pinned (architecture 13.7). *Reason:* `newArray` creates arrays of
the right length holding the elements on every platform; the element class is a platform property, not a defect.
*Rejected:* a pinned failure.

**X7 — The Scala version of scripted tests and samples.** **Decided on 2026-12-03:** their builds read the system property
`scala.version`, which the plugin's build passes on from `SCALA_EE_SCALA_VERSION`, and the test scripts name output
directories with globs (`scala-3*`) (architecture 14.2). *Reason:* one switch for every build and script; sbt 2's
`exists`, `absent` and `delete` take globs. *Rejected:* one input task per test build.

**X8 — Scala Next in CI.** **Decided on 2026-12-03:** three jobs, `scala-next`, `scala-next-platforms` and
`scala-next-scenarios` (architecture 14.2). *Reason:* all of it in one job would exceed the time limit; the three run in
parallel. *Rejected:* one job beyond its time limit.

**X9 — The Scala Native step's memory.** **Decided on 2026-12-03:** at most two Scala Native links at a time
(`Tags.limit(NativeTags.Link, 2)`), and `verify-static.ps1` gives sbt the CI jobs' heap (`-Xmx6g`) unless `SBT_OPTS` is
set (architecture 14.2). *Reason:* with sbt's default heap the step ran out of memory twice on a shared machine; a
bigger heap alone leaves ten parallel links unbounded, and the limit alone does not fit in 1 GB. *Rejected:* only one
of the two; serial links, slower and not needed with the heap.

**X10 — Scala 3.10's `@preview` definitions.** **Decided on 2026-12-03:** a definition annotated
`@scala.annotation.internal.preview` is not described, like an `@experimental` one (R114) (architecture 12.5). *Reason:*
the first corpus run with 3.10.1 failed on `scala.annotation.unroll`, which generated code can use only with
`-preview`; with 3.9.0 nothing changes. *Rejected:* compiling generated code with `-preview`, which would make every
user's build depend on preview features.

**X11 — The Windows runners' LLVM.** **Decided on 2026-12-03:** the jobs that link Scala Native on Windows (`plugin`,
`link-check`) upgrade LLVM from Chocolatey first (architecture 14.2). *Reason:* the image's Visual Studio C++ headers
refuse its Clang ("expected Clang 22 or newer"); the step can go when the image ships a newer Clang. *Rejected:*
leaving the Scala Native scripted test and link check out on Windows.

## Decisions of phase 6a-T (revision 12)

Taken by session 6a-T on 2026-12-03 under the same instruction, each as its report recommends
(`docs/phase6/types.md`, sections 13 and 16; E-54), and adopted in revision 12 unchanged. None changes the ABI.

**T1 — Dispatch of a member whose direct case does not type-check.** **Decided on 2026-12-03:** a private generic helper
per member that declares the class's and the member's type parameters with their declared bounds, casts target and
arguments to types written in terms of them and calls the member with them; the dispatch case calls the helper without
type arguments (architecture 7.4, 10.5). *Reason:* an F-bound, a higher-kinded parameter, a lower and an upper bound or
a bound naming another type parameter has no instantiation at the upper bound that type-checks; inside the helper the
parameters are abstract, so every cast erases as the compiler's own call would, and no cast to `Nothing` is written.
Only members that need it get a helper; every other member's code is unchanged. *Rejected:* a cast to a wildcard type
(`Ordered[?]`), which does not satisfy an F-bound; leaving such members not invocable.

**T2 — Names in helpers.** **Decided on 2026-12-03:** backticked `` `invoke$n` ``, type parameters `C0`, `M0` and
lambda parameters `L0_0` without `$`, and type lambdas without variance annotations (architecture 10.5). *Reason:* Scala
3.9 warns about a type parameter whose name holds a `$` even in backticks (E230), and allows variance only in a type
definition. *Rejected:* `$` in type parameter names.

**T3 — The run-time class of an opaque parameter.** **Decided on 2026-12-03:** the erasure of the opaque type's
underlying type; the dispatch case casts to the opaque type (architecture 6.10, 10.5). *Reason:* validation then rejects
`null` and a wrong class as for the underlying type, and outside the opaque type's scope the cast is a cast to its upper
bound. *Rejected:* `Object` for every opaque parameter, which would let any value through validation to a
`ClassCastException` in generated code.

**T4 — Top-level definitions.** **Decided on 2026-12-03:** one descriptor per file, the wrapper object `p.<file>$package`,
when it declares a public term; its members are invoked through the wrapper (architecture 7.4, 9.1). *Reason:* the
wrapper's name is writable in source with Scala 3.9.0 and 3.10.1, and a class literal names it. *Rejected:* calls
through the package path, which resolve overloads across all files of the package, so one file's descriptor could
dispatch to another file's member; one descriptor per package, which no class literal names.

**T5 — R113.** **Decided on 2026-12-03:** a lambda of the parameter's arity to `Nothing` in the class literal and in target
types (`classOf[IterableFactoryDefaults[?, [L0_0] =>> Nothing]]`); R113 stays where that is not enough (architecture
12.5). *Reason:* it meets every upper bound where `?` exceeds the compiler's recursion limit; all 14 R113 classes of
scala-library are described and compile. *Rejected:* `Class.forName`, dynamic loading ruled out by ADR-026; leaving
such classes undescribed.

**T6 — `erased` definitions.** **Decided on 2026-12-03:** described, not invocable or readable, with the reason "erased
definition or erased parameter", as inline methods are (architecture 7.4, 10.3). *Reason:* the corpus found
`scala.compiletime.erasedValue` once wrappers were described; a dispatch case that calls it does not compile.
*Rejected:* treating them as experimental (R114), which would hide the whole wrapper; leaving wrappers with erased
members out.

**T7 — Signature skeletons by default, as built.** **Decided on 2026-12-03:** `--signature-skeletons` defaults to `true`;
`--signature-skeletons false` and the fixtures' `AP0_SIGNATURE_SKELETONS=false` switch them off; no plugin setting
(architecture 6.5, 12.4). *Reason:* the owner's decision on P1 of phase 4; the generator option is reachable through
`reflectionGeneratorOptions`, and every size budget holds with skeletons on. *Rejected:* a plugin setting, an API
addition just before the freeze for what a generator option does.

**T8 — The Q-7 check.** **Decided on 2026-12-03:** the check asks the compiler (`scala.compiletime.testing.typeChecks`)
instead of a hard-coded answer (architecture 6.5). *Reason:* the phase-4 expectation that `ArrayBuffer[String]`
conforms to `Seq[String]` was wrong, `Seq` being `immutable.Seq`; the compiler is the oracle. *Rejected:* keeping the
phase-4 expectation.

**T9 — `null` for a value-class parameter.** **Decided on 2026-12-03:** rejected with `ArgumentTypeException`, decided by
the token as for primitives, for parameters, property values and type parameters bounded by a value class, in the
shared runtime (architecture 10.3). *Reason:* Scala unboxes `null` silently to the zero value, so without the check a
call succeeds with wrong data; the existing exception already names the case. *Rejected:* a new exception type, an API
addition just before the freeze; keeping the zero value.

**T10 — `@unreflected` on members.** **Decided on 2026-12-03:** the member is left out, a getter with its setter, one R122
info each; on the primary constructor it is left out as a private one is (architecture 9.1, 12.5). *Reason:* the user
asked for it explicitly; every dispatch case is independent, so no other member depends on the one left out.
*Rejected:* a warning; ignoring it on the primary constructor; an error for a member other generated code uses.

**T11 — P8 of phase 2, as built.** **Decided on 2026-12-03:** one `x K` record per class, after the last member, naming each
occurrence by its position in the instance order and the `SymbolId` of the constructor it calls (architecture 8.1,
10.9). *Reason:* one record for a rare case; a reader of format 2 without it merges the primary constructor's defaults,
as before. *Rejected:* records at each annotation's place, six forms for one case; merging only when every explicit
name is a primary parameter, wrong for overloads that share names.

**T12 — CDI's RR-23.** **Decided on 2026-12-03:** nothing is copied from a Java-defined ancestor element (architecture
8.7). *Reason:* the R102 came from the class-file reader's `@throws` on `AutoCloseable.close`, copied into every Scala
`close()`; ADR-022 models no Java annotation, and the Scala annotations on Java elements are the reader's artefacts.
*Rejected:* suppressing R102 for occurrences without a source position, which would keep a copied annotation nobody
wrote.

**T13 — CDI's RR-13.** **Decided on 2026-12-03:** not built; CDI keeps `@Typed(classOf[A], classOf[B])` with raw classes,
which 8.6 carries as `ClassRef` (architecture 8.6, 11.9). *Reason:* CDI calls it not needed; `typeArguments` on
`AnnotationData` before the freeze would widen the frozen API for no consumer, and could come later as an additive
record. *Rejected:* building it now.

**T14 — A collection use the merge with 6a-X found.** **Decided on 2026-12-03:** the called-constructor positions of
`x K` are read as a `collection.Seq[Int]`, whose `apply` and `length` are pinned, instead of an `ArrayBuffer[Int]`
(architecture 14.4). *Reason:* 14.4 asks to write such code with the types already listed before pinning a new method;
the change is three lines in a decoder that runs once per described class. *Rejected:* `collectionUsageUpdate` with
`ArrayBuffer.apply$mcII$sp`.

## Decisions of phase 6a-P (revision 13)

Taken by session 6a-P on 2026-12-03 under the owner's standing instruction of that day ("nimm bei jeder Entscheidung
deine eigene Empfehlung und frag nicht nach"), each as its report recommends (`docs/phase6/proxies-index.md`, 11.1 and
13; E-55), and adopted in revision 13 unchanged. The decision leads each paragraph, then the reason and the alternative
not taken. P-M1 to P-M3 are the decisions of the report's section 13, the merge of `master` `a5ecf08`.

**P-1 — `Reflection.ofInstance` of a generated proxy.** **Decided on 2026-12-03:** for an intercepted subclass (S4)
and a delegating class proxy (S5) it is the descriptor of the bean class the generated class extends, read from
`getSuperclass`, without a call on the proxy, so also during an S4 constructor and for a proxy without target; for a
trait proxy it is `None` (architecture 7.1, 11.5). *Reason:* `ofInstance` names the class the value is an instance of,
and `isInstance` agrees; resolving the target would call the `TargetSource`, a contextual lookup with side effects, and
fails without target; a shape of several traits has no single descriptor. *Rejected:* the target's descriptor for a
delegating proxy; the trait's descriptor for a single-trait shape.

**P-2 — `ProxyFactory.proxyShapeOf`.** **Decided on 2026-12-03:** a new method gives the shape of a delegating proxy
(trait or S5, contextual or without target), `None` for an S4 instance, also under construction, and for a plain value
(11.6). *Reason:* CDI and tools must tell a client proxy from an intercepted instance and from a bean, and the handle
knows its shape at no cost. *Rejected:* no new method, frameworks keeping the shape themselves.

**P-3 — Proxy reasons as index symbols.** **Decided on 2026-12-03:** the reasons of `x q`, `x u` and `x v` become
symbols of the index's symbol table, after every other symbol, referenced by the new sub-tags `x Q`, `x U`, `x V`; the
reader accepts both forms (10.9). This builds decision (2) of 2026-12-03 and resolves Q-44. *Reason:* additive under
ABI 4 without the bytes of the text form; a reader of before skips the new records and reports "no reason recorded",
only a poorer message; the symbol table is the index's one string table. The realistic module's reasons fell from 5,175
to 518 bytes. *Rejected:* writing `x q/u/v` beside the new records for readers of before; a separate reason table `x r`.

**P-4 — The class forms on the request.** **Decided on 2026-12-03:** `@proxied(optional, delegating = true,
intercepted = true)`; `delegating` covers the trait shape and, for a class, S5; `intercepted` covers S4. A class gets
the union over its requests, a request through meta-annotations the union over its routes to `@proxied`; a trait
request without the delegating form registers nothing (11.4). This builds decision (1b) and CDI's RR-30. *Reason:* a
trait shape is a delegating proxy, so an interception-only request (CDI's `@InterceptorBinding`) would register a class
it never uses; one annotation keeps the meta-annotation routes, `optional` and the forms together; the defaults are
phase 5's behaviour; a build setting cannot tell two annotations of one class apart. *Rejected:* forms that govern S5
and S4 only, the trait shape always registered; one annotation per form (`@proxiedDelegating`, `@proxiedIntercepted`);
a build setting.

**P-5 — Diagnostics for forms not requested.** **Decided on 2026-12-03:** R138 and R139 only for a form the requests
need; a form not requested is not generated, and its index reason says so (11.4, 12.5). *Reason:* `classShape` and
`interceptable` keep answering why, as for every other missing form. *Rejected:* no reason recorded for a form not
requested.

**P-6 — CDI's RR-3, class result types.** **Decided on 2026-12-03:** a class result type without proxyable trait gets
its delegating class proxy (S5) only, not S4 (11.4, 11.9). *Reason:* a producer constructs its product itself, so
`newIntercepted` never creates it; a producer's interception is a delegating proxy with a fixed target (CDI's ADR-C17).
*Rejected:* both forms.

**P-7 — Q-45 and class parameter types.** **Decided on 2026-12-03:** `optional` on `@proxiedResult` and
`@proxiedParameter`, R136 and R137 infos when every route says so, as for `@proxied`; a parameter type that is a class
gets no S5 (11.4, 11.5). *Reason:* one rule for every request; a decorator's delegate is typed by the decorated types,
which its delegate proxy implements as traits (CDI 9.4). *Rejected:* S5 for class parameter types too.

**P-8 — CDI's RR-19, self-invocation.** **Decided on 2026-12-03:** an info R150 per class whose requested
interception no intercepted subclass serves and a delegating proxy does, naming each call through `this` (written,
implicit or a self alias; not `super`, not constructors) in the class's own method bodies to a member the proxy
delegates, with caller and line (11.5, 12.5). *Reason:* only the framework knows which members are bound, so the
generator cannot call a self-call wrong; without requested interception a self-call loses nothing; inherited bodies are
reported on their own class. *Rejected:* a warning; a report for every class with a delegating proxy; inherited bodies
too.

**P-9 — S5 and private state of another instance.** **Decided on 2026-12-03:** no S5 when the code of the class, of
an ancestor class or of their companion objects reaches a member that is not public on an instance other than `this`;
R138 names it and its line; S4 is unaffected (11.4). *Reason:* a call on the proxy would read placeholders silently;
ancestors and companions reach the same private state; S4 runs on real state. *Rejected:* generating S5 and documenting
the hazard; checking the class's own body only.

**P-10 — The inertness rule.** **Decided on 2026-12-03:** the rule set stays closed as built (literals, constructor
parameters, `None`, `Nil`, empty allowlisted collections by `empty`, an empty factory call or an allocation with
literal arguments, atomics and locks, `uninitialized`; lazy vals, objects and definitions are not run), with one
negative fixture per expression form that is not inert; `uninitialized` is recognised by owner, not by the package
object's name (11.4, R26). *Reason:* a closed list is auditable; a lambda captures `this`, which on the proxy is
placeholders; arithmetic on placeholders gains nothing. *Rejected:* admitting side-effect-free expressions (arithmetic,
lambdas, conditionals).

**P-11 — Placeholders of S5.** **Decided on 2026-12-03:** value classes (over `Long` and `Double`), repeated and
`using` constructor parameters are passed as `null.asInstanceOf[T]`; a by-name parameter becomes a by-name parameter of
the proxy class, forwarded to the superclass, and the creation fills it through the SPI's `ByNameCall` with an
anonymous `Function0` whose value is `null.asInstanceOf[T]`; a by-name parameter whose type names a class type
parameter is not proxyable; opaque types of this and, since the merge with 6a-T, of other modules render and work
(10.1, 11.4; check 24). *Reason:* `null.asInstanceOf[V]` of a value class over a primitive is its zero, of a reference
its null, and the target, not the proxy, holds the state; a placeholder passed by name compiles to a closure, which
ADR-006 forbids in generated code; a `null` thunk throws where an inert initialiser evaluates the parameter.
*Rejected:* a placeholder per kind (`0L`, a dummy value class); a `null` thunk.

**P-12 — Extension methods.** **Decided on 2026-12-03:** overridden as extension methods (`extension (p0: T) override
def m...`), since E164 forbids a plain override; one whose receiver is not the one parameter of its first clause (a
leading `using` clause) is not proxyable, R131 or R138 (11.4). *Reason:* a trait or bean with an extension method is
ordinary Scala; the receiver form covers it, and the leading-`using` form is rare. *Rejected:* not proxyable at all.

**P-13 — Given members.** **Decided on 2026-12-03:** an abstract given is overridden like any `def`; a given alias is
final, so a trait with one is not proxyable and a class with one has no S5 (its S4 leaves it alone), with "a given
alias, which Scala makes final" in R131 or R138 (11.4, 16.6). *Reason:* Scala makes given aliases final; the diagnostic
names the cause, and an abstract given in a trait is the remedy. *Rejected:* treating given aliases specially by
overriding the alias's lazy val.

**P-14 — `js.Any` types.** **Decided on 2026-12-03:** a type that extends `scala.scalajs.js.Any` is not proxyable and
has no class proxies (R131, R130), recognised by name and tested on the JVM with a stand-in in the negative library
(11.4, 16.6). *Reason:* a generated Scala class cannot extend a JavaScript trait, and the build should not fail in
generated code. *Rejected:* generating and letting the Scala.js compiler fail.

**P-15 — Serialisation.** **Decided on 2026-12-03:** generated proxies are not serializable; on the JVM
`ObjectOutputStream` throws `NotSerializableException` naming the handle class, and a native image without
serialisation registrations refuses the proxied class itself, with `MissingSerializationRegistrationError`; R151, an
info, where a proxied type declares `java.io.Serializable` in its source, not for case classes, enums and objects
(11.4, 16.6; check 26). *Reason:* a transient handle would deserialise a proxy that silently skips interception;
serializable handles need serializable interceptors and target sources, which is CDI passivation work (its phase C4).
*Rejected:* a transient handle; serializable handles.

**P-16 — CDI's RR-28, the constructor of the class proxies.** **Decided on 2026-12-03:** a new build-time marker
`@proxiedConstructor`, on a constructor or on an annotation class (CDI's `@Inject`), chooses the public constructor
both class proxies call; the index records it as `x I` after the intercepted class's records when it is not the primary
one, and `newIntercepted` validates against it; a chosen secondary constructor must be inert for S5; two chosen
constructors give no class proxies; a protected primary constructor is not supported, and R130, R138 and R139 suggest
`@proxiedConstructor` (10.9, 11.4, 16.6). This builds decision (1c). *Reason:* Reflection knows no CDI names (the
marker pattern of `@proxied`); a subclass calls one superclass constructor, so one subclass per constructor multiplies
classes; the descriptor lists public constructors only, and generated metadata cannot call a protected one. *Rejected:*
recognising CDI's `@Inject` by name; one intercepted subclass per public constructor; describing protected constructors.

**P-17 — CDI's RR-24, member annotations.** **Decided on 2026-12-03:** `ClassRegistry.memberAnnotatedWith[A]` and
`memberMetaAnnotatedWith[A]` list the classes whose constructors, properties, methods or their parameters carry `A` in
their effective annotations, stereotypes as in `metaAnnotatedWith`; the index records the annotation classes per entry
as `x M` after `x c`, and the module flag `x w` before the first entry says that it does; a module without the flag has
its classes' specifications decoded on the first query; which member carries the annotation is left to the descriptor
(9.4, 10.9). *Reason:* a class list is what a CDI bean scan needs first, and it then reads the descriptor anyway;
per-member records cost a string per member in every index; without the flag a reader could not tell "no member
annotations" from "generated before 6a". *Rejected:* one `x M` per member with its id; a query that returns members; no
module flag.

**P-18 — CDI's RR-12, source positions.** **Decided on 2026-12-03:** a side file `<module id>.positions` beside the
build manifest, format `anjunar-positions 1` (a file table `f`, one `p SymbolId file line column` per class,
constructor, property and method in `SymbolId` order, the end record `z`), with `SourcePositions.resource(moduleId)`
and `SourcePositions.parse` in the API; paths as the generator's diagnostics name them, never absolute; none for
members flattened from ancestors outside the module; the runtime never reads it, and native images do not contain it
(9.2). *Reason:* the index and the specifications are on the run-time path and in every native image (the budgets of
14.4); the manifest is the generator's input on dependency class paths and would grow for every downstream generator
run. *Rejected:* positions in the index or the class specifications; positions in the build manifest.

**P-19 — CDI's RR-15 and Q-43, JDK interfaces.** **Decided on 2026-12-03:** yes, on request: a literal
`reflectionAdopt` name that matches no TASTy file and has a class file in the JDK or on the class path is adopted from
the class file as in 9.6, with the Java interfaces it extends that declare members and that no module describes (R152,
an info); its metadata class lives in the module's generated package, because `java.*` and the packages of named JDK
modules cannot hold classes of the class path; a name without class file is R153; a Java bean setter is matched by name
and parameter type (9.6, 11.4; check 29). *Reason:* explicit over transparent, the build names what it describes, as
for library classes; the JDK proxies were replaced by generated ones on 2026-12-03; CDI's standard producer pattern
(`def connection: java.sql.Connection`) needs it. *Rejected:* adopting every JDK interface a shape request names,
without a setting; JDK proxies for them; no JDK interfaces.

**P-20 — CDI's RR-29, ancestors of another module.** **Decided on 2026-12-03:** the build manifest records, per
described class that a generated class of another module can extend, its members as the class proxies need them (`c`
records, in specification order, with why generated code cannot call a member); a class whose described base class is
of another module gets both class proxies (9.2, 11.4; check 23). *Reason:* the manifest is already the generator's
input on dependency class paths, with the trait records `p` and `q` for the same purpose; decoding generated classes at
build time would tie the generator to the runtime's codec of that module's ABI; describing the ancestor again
duplicates work and ignores the upstream module's own accessibility findings. *Rejected:* decoding the ancestor's
specification from the dependency's module class; describing the ancestor again from its TASTy.

**P-21 — Measuring the forms.** **Decided on 2026-12-03:** the size harness measures the forms by requests
(`@proxied(intercepted = false)`, `@proxied(delegating = false)`) at 1 and 100 classes, against `master`'s `@proxied`
at 1, 10 and 100 (11.8). *Reason:* the harness isolates proxies from metadata with its descriptor-only program, as
phase 5 and milestone 6 of the generated proxies did; the realistic module has no proxy requests. *Rejected:*
hand-written requests on the realistic module.

**P-M1 — The letter of RR-28's index record.** **Decided on 2026-12-03:** at the merge with 6a-T the index record of
the constructor an intercepted subclass calls moved from `x K` to `x I`; part T's class-specification record keeps `x
K` (10.9). *Reason:* the two never meet in one decoder, but one letter with two meanings invites a wrong reader, and no
reader of before knew either record, so renaming costs nothing before the freeze. *Rejected:* both as `x K`.

**P-M2 — Three collection calls the merge's check found.** **Decided on 2026-12-03:** `Seq.sortBy` in the codec's
positions encoder, `Vector.iterator` in `SourcePositions.parse` and `Iterable.foreach` in the registry's
member-annotation index go through calls the list already pins; the list stays at 309 entries (14.4). *Reason:* 14.4
asks for code with the types already listed first, and each change is one line, as T14 of 6a-T. *Rejected:*
`collectionUsageUpdate` with three entries.

**P-M3 — `verify-static.ps1` and its environment.** **Decided on 2026-12-03:** the script restores
`SCALA_EE_SCALA_VERSION` and `SBT_OPTS` in the calling process when it ends, also on a terminating error (14.2).
*Reason:* `-ScalaVersion 3.10.1` left the variable set, so a later build from the same process ran with 3.10.1, which
invalidated one run of the checks driver. *Rejected:* clearing the variable in each caller, as the checks driver first did
(named here; the report records the fix, not an alternative).

## Decisions of phase 6b (revision 14)

Taken by session 6b on 2026-12-04 under the owner's standing instruction of 2026-12-03 ("nimm bei jeder Entscheidung
deine eigene Empfehlung und frag nicht nach"), each as its report recommends (`docs/phase6/performance.md`, sections 3
to 7 and 13; E-56), and adopted in revision 14 unchanged but for B9, whose first part the main session's decision for
6c on 16.5 replaces. B-O1 and B-O4 are 6b's open points 1 and 4, decided by the main session on 2026-12-04. None
changes the ABI, the SPI or the generated code. The decision leads each paragraph, then the reason and the alternative
not taken.

**B1 — A context form C2 can scalar-replace (decision 8(b) of phase 5).** **Decided on 2026-12-04:** form D: chain
positions 0 to 2 have context classes of their own, from position 3 a generic one, and the call's member, target,
chain, handle and attributes are one shared `InvocationState`; built in the runtime (architecture 11.8). *Reason:* C2
inlines a method at most twice into one inline chain and at most 15 calls deep; with one context class the third
position was never inlined and its context escaped. With form D no runtime method occurs twice in a call's chain, and
C2 scalar-replaces chains of up to three interceptors of different classes: a trait proxy with three interceptors 22
→ 7.7 ns on C2. The API is unchanged. *Rejected:* smaller contexts of one class (forms B, C), which C2 still
allocates; raising C2's inlining limits, which is the application's JVM option and did not help.

**B2 — The native three-interceptor path (decision (4) of 2026-12-03).** **Decided on 2026-12-04:** no further
change; 6b's values (its section 2.6) replace 11.8's as the reference of section 19's overhead criterion (11.8, 19).
*Reason:* since 6b three interceptors cost 12.65 ns in the native image with 11.8's harness, 1.4 ns less than before,
and as much as before in a program with four interceptor classes. *Rejected:* a context form for the native image
alone, selected at run time, so that both forms are in every image.

**B3 — The first call per shape on HotSpot.** **Decided on 2026-12-04:** no change (11.8). *Reason:* the cost is the
trait descriptor's own first use (loading its metadata class, decoding its specification, building its member
descriptors), which an application that uses the descriptor pays anyway; JDK 25's AOT cache takes 64 % of it off.
*Rejected:* decoding a trait's specification when its proxy class is created, which moves the cost to every proxy
creation.

**B4 — 56 bytes per call of a trait proxy over `Exotic` on C2.** **Decided on 2026-12-04:** accepted (11.8).
*Reason:* they are the generated override's argument array and two boxes, which criterion (3) of 2026-12-03 allows; C2
cannot remove them because `Exotic`'s dispatcher is over its inlining limit. *Rejected:* splitting large dispatchers
into methods of a few cases, against the class-file budget's margin of 90 bytes.

**B5 — The native size of a proxy (open issue 8 of 6a-P).** **Decided on 2026-12-04:** the handles' cold paths (first
resolution of a member, first evaluation of a chain, the call with interceptors, the target-less call, a wrong target)
are private methods of their own; built and kept (11.8). *Reason:* the native compiler inlines the handle's `invoke`
into every override whenever the handle field holds one class; with the cold paths out of line an inlined override
carries a field read, two checks and the call, 15 to 36 % less per shape or class where the compiler inlines.
*Rejected:* leaving them inline, so that every inlined override carries the first resolution and the message building.

**B6 — The handle's `invoke` never inlined.** **Decided on 2026-12-04:** not shipped; the guides of 6c may name
`-H:NeverInline` for the two handles as an application's own size option, experimental and GraalVM-version dependent
(11.8, 13.2). *Reason:* the option is experimental in GraalVM 25.3 and needs `-H:+UnlockExperimentalVMOptions`;
shipping it means a `native-image.properties` in the runtime JAR, which no framework JAR has by design. *Rejected:*
shipping the option in the runtime JAR.

**B7 — The descriptor's argument array.** **Decided on 2026-12-04:** the argument checks run without a loop for up to
four arguments, one small method per count, the loop kept for five and more (10.8, 14.4). *Reason:* escape analysis
replaces no array read at a variable index, so the loop kept the caller's array allocated on every inlined call; with
constant indices the Graal JIT allocates nothing for `invoke` and `newInstance`, C2 nothing up to one argument. One
method for all counts was 647 bytes, over C2's `FreqInlineSize`, and made `invoke` without arguments slower.
*Rejected:* keeping the loop; one method for every count.

**B8 — The four alternatives of 10.8.** **Decided on 2026-12-04:** none is built for 1.0; primitive-specialised entry
points and function views are rejected, call-site handles by macro and `invokeUnchecked` are candidates after 1.0,
additive and without ABI change (7.6, 10.8). *Reason:* a `Long` read through `get` allocates nothing once the JIT
inlines the descriptor, so a specialised entry point has no box to remove and would cost a dispatcher per kind against
the class-file margin; `p.get` is already a function; a call-site handle needs the static type, where the caller can
make the direct call itself, and is an API question; `invokeUnchecked` saves under 1 ns per `get` and gives up the
check of each call's target. *Rejected:* building any of them in 6b.

**B9 — 16.5.** **Recommended by 6b on 2026-12-04:** build-time initialisation stays an experimental opt-in in 16.5;
call-site handles by macro and `invokeUnchecked` leave 16.5 as candidates after 1.0. *Taken for the second part; the
first part replaced:* the main session decided for 6c that registry initialisation at image build time is a documented
opt-in of the application, a verified configuration for the versions of the compatibility matrix, not part of the 1.x
compatibility promise (architecture 16.5). *Reason of the replacement, as this revision reads the main session's decision:* "experimental" would tell CDI, whose build-time
container (RR-14) builds on it, that the option line may disappear in 1.x, while CI verifies it on every run; "not part
of the compatibility promise" says what is true, that it depends on GraalVM's class-initialisation rules. *Rejected:*
keeping it experimental as 6b recommended.

**B10 — Build-time initialisation (13.4, CDI's RR-14).** **Decided on 2026-12-04:** an opt-in option line of the
application, `--initialize-at-build-time=com.anjunar.scalaee.reflection,scala`, verified in CI
(`ap0Native/nativeCompareBuildTimeInit`); not the default (13.4). *Reason:* limited to the framework's packages GraalVM
rejects the image, because the registry is made of Scala collections initialised at run time; with the Scala library
every program tried builds and runs unchanged, without registry bootstrap at run time and with no larger image, but
initialising the Scala library at build time is the application's decision. *Rejected:* the default through a
`native-image.properties` in the runtime JAR; a list of single Scala classes, which depends on the module and breaks
with a new Scala library; removal, which leaves RR-14 without its foundation.

**B11 — The native-image notes of 13.2.** **Decided on 2026-12-04:** both are GraalVM's own, nothing to change
(13.2). *Reason:* "Binary includes Java deserialization" appears for a Java hello world without options, and "2
warnings" for every build, because the driver always passes `-H:DriverWarningsCount=2`. *Rejected:* options that hide
them, which would hide real warnings too.

**B12 — Q-2, the default discovery scope.** **Decided on 2026-12-04:** `All` stays the default (9.1, ADR-018).
*Reason:* `Annotated` took 37 % off the realistic module's native growth with two root concepts marked, but a class no
root reaches has no descriptor and the caller learns it at run time, which contradicts "the user must not register
anything" for libraries that work on any user class; the saving depends entirely on what the frameworks mark.
*Rejected:* `Annotated` as the default; a default that depends on the platform, which would make the JVM and the native
image describe different classes.

**B13 — CDI's RR-5, a root-driven scope.** **Decided on 2026-12-04:** four root rules in the `Annotated` scope,
built: meta-annotation chains to `@reflect` (at most 16 links), `@reflect` inherited from a base class or trait of any
module, annotation classes with a meta-annotation, and the classes and traits of requested proxy shapes with their
signature closure (9.1, 11.9). *Reason:* that is CDI's discovery as its draft states it; the scripted test
`scope-annotated` covers each rule and the negative cases. *Rejected:* leaving CDI to mark every root with `@reflect`.

**B14 — Q-39, a parallel first read of the generated sources.** **Decided on 2026-12-04:** built and always on
(`FirstRead.warm` in the sbt plugin), no setting (12.1). *Reason:* on a machine without on-access scanning the read
hits the page cache and costs next to nothing; with it, it takes 7 to 10 s off a clean build of 1,112 classes.
*Rejected:* a setting to switch it off; leaving it out.

**B15 — The budget of megamorphic call sites.** **Decided on 2026-12-04:** at most direct + 15 ns per call at 64
receiver classes, the monomorphic budget; measured direct + 3.4 to 4.2 ns (14.4). *Reason:* 14.4 set it "when
measured", and an open row should not survive 1.0. *Rejected:* leaving the row without a budget; a budget relative to
`java.lang.reflect`, which is no stable reference on JDK 25 (a constant `Method` is folded, one in a field is not).

**B16 — `verify-static.ps1` at the merge of `df95dec`.** **Decided on 2026-12-04:** both changes kept: the caller's
`SCALA_EE_SCALA_VERSION`, `SBT_OPTS`, `LLVM_BIN` and `SBT_LOCAL_CACHE` are restored at the end and on a terminating
error (14.2). *Reason:* 6a-P's trap and 6b's two further variables address the same leak. *Rejected:* taking one side.

**B17 — The ABAB driver.** **Decided on 2026-12-04:** committed as `scripts/measure-abab.ps1` beside
`measure-phase1.ps1` (14.4). *Reason:* the load accounting of 6b's series can then be repeated. *Rejected:* keeping it
outside the repository.

**B18 — The type-document decode on the first `typeInfo`.** **Decided on 2026-12-04:** no change for 1.0 (9.4).
*Reason:* about 2 ms of decode once per JVM, outside the bootstrap. *Rejected:* decoding per symbol on demand through
an index of the document's entries, a format addition for 2 ms.

**B-O1 — `subtypesOf` with type arguments.** **Decided on 2026-12-04 by the main session:** after 1.0, without API
change (9.4). *Reason:* it decides conformance for every candidate on every call (114 to 128 µs on the synthetic
module), no budget applies, and a cache per applied type is internal; a framework keeps its result meanwhile.
*Rejected:* a cache before the freeze.

**B-O4 — 48 bytes per four-argument `invoke` on C2.** **Decided on 2026-12-04 by the main session:** after 1.0,
without API change (14.4). *Reason:* the allocation is the caller's array and its wrapper, as before 6b, within the
allocation budget; a smaller compiled `invoke` that C2 inlines again is an internal runtime change. *Rejected:*
changing the runtime before the freeze.

## Decisions of phase 6c (revision 15)

Taken by session 6c on 2026-12-04 under the owner's standing instruction of 2026-12-03 ("nimm bei jeder Entscheidung
deine eigene Empfehlung und frag nicht nach"), each as its report recommends (`docs/phase6/freeze.md`, sections 2 to 10
and 14; E-57), and adopted in revision 15 unchanged. They close Q-6 (F-13), Q-36 (F-5), Q-37 (F-14), Q-41 (F-12) and
Q-42 (F-15). None changes the ABI: ABI 4 is the ABI of 1.x (F-8). The review findings F1 to F11 of the section-A commit
follow in their own subsection. The decision leads each paragraph, then the reason and the alternative not taken; where
the report gives no reason of its own, the reason is this revision's wording and says so.

**F-1 — `Property` collides with the Property Framework's own type (its Q-P2).** **Decided on 2026-12-04:** keep the
name; the Scaladoc and the user guide show `import com.anjunar.scalaee.reflection.{Property as MemberProperty, *}`
(architecture 7.3). *Reason:* Scala 3's renaming import solves a collision at the use site at no cost to anyone else,
and the API's member names follow one scheme (`Property`, `Method`, `Constructor`, `Field`, `Parameter`). *Rejected:*
`PropertyMember`, `PropertyDescriptor`, or an alias, two names for one type.

**F-2 — Flatten the registry onto `Reflection`.** **Decided on 2026-12-04:** no (7.1). *Reason:* `Reflection` has the
five entry points an application needs; a framework works with `ClassRegistry`, which a test can also pass around;
adding the registry's 19 members twice doubles the surface to freeze. *Rejected:* the registry's members duplicated on
`Reflection`.

**F-3 — An extension `x.reflect`.** **Decided on 2026-12-04:** not in 1.0 (7.1). *Reason:* `Reflection.ofInstance(x)`
is the same, and an extension on `AnyRef` enters every scope that imports the package; it can be added later.
*Rejected:* the extension in 1.0.

**F-4 — Renames before the freeze.** **Decided on 2026-12-04:** none for taste; the deprecated
`ScalaEeReflectionPlugin.MainClass` removed, the entry point being `compiler.Main` (12.2). *Reason:* every rename
before 1.0 costs every consumer (CDI, Property, Validation) a migration for no behaviour, and the inventory found no
misleading name. *Rejected:* renaming for consistency before 1.0.

**F-5 — Q-36, `ClassKind.JavaAnnotation`.** **Decided on 2026-12-04:** the case removed, and the codec no longer
decodes the word; `AnnotationSite.Type` kept and documented as reserved (7.2). *Reason:* no build ever produced
`JavaAnnotation`, since Java annotation interfaces are not described (ADR-022), and an unused case of a closed enum
promises something that never comes; type annotations are carried structurally by `Type.Annotated`, typed instances of
them are an addition after 1.0, and removing `AnnotationSite.Type` now would make that addition a new case of a closed
enum. *Rejected:* stating the case unused; removing `AnnotationSite.Type`.

**F-6 — `private[reflection]` for `SpecCodec` and the `Specs` records.** **Decided on 2026-12-04, corrected by review
finding F3:** moved to `internal` with `TypeFactory` (5.4). *Reason:* see F3 below: generated code never links to them.
*Rejected:* the draft's "none; documented as SPI", whose reason, binary compatibility with generated code, was wrong.

**F-7 — The experimental features of 16.5.** **Decided on 2026-12-04:** build-time initialisation of the registry
promoted to a documented opt-in of the application, a verified configuration for the versions of the compatibility
matrix, outside the 1.x promise (F9); one registry per class loader and opt-in accessors for qualified-private members
removed from 1.0; call-site handles derived by macro and `invokeUnchecked` removed, candidates after 1.0 (16.5, 13.4).
*Reason:* the 6c criterion of 19 asks for each feature to be promoted or removed; build-time initialisation is checked
by CI on every push, its restriction can be stated exactly, and CDI's build-time bootstrap (RR-14) builds on it; the
other four were never built, a registry per class loader is outside the closed world, no consumer asked for
qualified-private accessors, and 6b found the handles and `invokeUnchecked` additive, without ABI change. *Rejected:*
keeping a feature "experimental" in 1.0 (6b's recommendation B9 for the first).

**F-8 — The ABI of 1.0.** **Decided on 2026-12-04:** ABI 4 is the ABI of 1.x; a new ABI only with a new major release
(5.4, ADR-028). *Reason:* nothing in the freeze changes the generated code's contract: `spi.Abi.Version` stays 4, the
format versions stay, and every addition since the generated proxies was an `x` record that older readers skip.
*Rejected:* a new ABI 5 for 1.0, which no change to generated code asks for.

**F-9 — Compatibility after 1.0.** **Decided on 2026-12-04:** semantic versioning with the rules of
`docs/guide/compatibility.md`: patch releases fix bugs and add nothing; minor releases add API, plugin keys, generator
options, diagnostic codes and additive format records; major releases may break after a deprecation of at least one
minor release; traits frameworks implement never gain an abstract member before 2.0; API enums are closed within 1.x;
the SPI is binary-stable within 1.x; a 1.x runtime reads every module of a 1.y generator with y ≤ x; api and runtime
come from one release (5.4). *Reason:* this revision's wording: the report states the rule and the review made it
enforceable (F1, F2, F4 to F6); downstream frameworks need to know what a minor release may do. *Rejected:* binary
compatibility only, without TASTy; no promise for the SPI.

**F-10 — How compatibility is checked.** **Decided on 2026-12-04:** MiMa for api, test kit (JVM rows) and plugin,
TASTy-MiMa for api and test kit with their Scala.js rows and the plugin, against the baselines of
`project/compatibility-baselines.txt`, published from their tags into a scratch Ivy home by
`scripts/verify-compatibility.ps1` and the CI job `compatibility`; section E of `scripts/verify-abi-compat.ps1` with E3
(F7, F8, F11; 14.2). *Reason:* the runtime is no API, its contract with generated code is the ABI, which section E
checks by running archived generated code; TASTy-MiMa sees what MiMa cannot, the TASTy that downstream Scala 3
compilations read. *Rejected:* MiMa only; checking the runtime with MiMa.

**F-11 — Test kit.** **Decided on 2026-12-04:** `scala-ee-reflection-testkit`, for the JVM, Scala.js and Scala
Native, depending on the api only, with `InterceptorChain`, `RecordingInterceptor`, `StubHandler`,
`SwitchableTargetSource` and `Stubs` (11.6). *Reason:* it replaces phase 5's `ProxyTesting`, removed with the JDK
proxies, with test doubles of the interception API that keep its semantics, so that frameworks test interceptors
without a proxy. *Rejected:* test doubles in each framework.

**F-12 — Q-41, a triggered plugin.** **Decided on 2026-12-04:** no second, triggered plugin (12.2). *Reason:* "one
line of configuration" (19) is met by `addSbtPlugin` and `enablePlugins`; an `allRequirements` trigger would describe
every project of a build, including projects that must stay undescribed (a framework's own modules, build tooling), and
a single-project build gains one line. *Rejected:* an `allRequirements` companion plugin for single-project builds.

**F-13 — Q-6, a generator extension point.** **Decided on 2026-12-04:** none in 1.0; the framework guide documents
the pattern CDI built, a validation task after the second pass over `Runtime / fullClasspath` in a forked JVM (5.5).
*Reason:* a generator plug-in SPI would freeze the generator's model as API; an extension point remains possible as an
addition. *Rejected:* a generator plug-in SPI.

**F-14 — Q-37, deprecation warnings in generated code.** **Decided on 2026-12-04:** `-Wconf:cat=deprecation:s` in the
second pass only (12.1). *Reason:* the warnings are about the application's deprecated members, which its own
compilation already reports; generated TASTy gains nothing. *Rejected:* `@nowarn` on every generated class, an
annotation in every generated TASTy file (E-40's cost); silencing the base configuration, which would hide the
application's own warnings.

**F-15 — Q-42, the registry's diagnostics through the API.** **Decided on 2026-12-04:** `ClassRegistry.warnings:
Seq[String]`, a method with the default `Nil`, the warnings of assembly in the order they arose as `"<kind>:
<message>"`, in 1.0 only `RegistryConflict`; the runtime still writes each to standard error; `Property.getAny`, raised
with it, deferred (9.6). *Reason:* a method with a default needs no change in another registry implementation, and a
stable kind prefix leaves room for more kinds without a new type; reading has `get` and `typed[W]`, so `getAny` has no
need `setAny` has. *Rejected:* a logger SPI, an interface for one message kind; a typed warning class, an API type for
one kind.

**F-16 — Version and publishing.** **Decided on 2026-12-04:** `version.sbt` is `1.0.0-SNAPSHOT` until the release
commit, which sets `1.0.0` and is tagged `v1.0.0` by the main session (F10); the POM's description, home page, SCM and
developer from the repository, no e-mail address; `sbt-pgp` and the Central Portal configured; no licence invented;
nothing published (18, 19). *Reason:* publishing, the licence, the namespace and the credentials are the owner's; the
repository had no licence and Maven Central requires one, so it was the owner's first release step
(`docs/guide/release.md`). *Rejected:* a `0.x` release first; inventing a licence; `1.0.0` on the branch before the
release commit (the draft). *After 6c, on `master`:* the owner chose the MIT licence (`ac44447`), and publishing was
aligned with the owner's other `com.anjunar` repositories (`a4eb2f5`): `publishAllSigned` stages the signed bundle in
`target/sona-staging`, and `scripts/publish-central.ps1` uploads it through the Central Portal API, from the clean tag
only, with the credentials `SONATYPE_CENTRAL_USERNAME` and `SONATYPE_CENTRAL_PASSWORD` or
`~/.sbt/sonatype_central_credentials`; the namespace `com.anjunar` is already verified, and the signing key is that of
the other repositories (architecture 12.2). *Fulfilled on 2026-12-05:* the release commit `12364f9` set `1.0.0` and
carries the annotated tag `v1.0.0`, and `82e99fb` set `1.0.1-SNAPSHOT` (architecture E-58); nothing is on Maven Central
yet.

**F-17 — Where the guides live.** **Decided on 2026-12-04:** `docs/guide/` (user guide, framework authors,
compatibility, API 1.0, release), README and CHANGELOG at the root (Appendix B). *Reason:* this revision's wording: the
guides are versioned with the code they describe and reviewed with it. *Rejected:* a separate documentation site.

### Review findings F1 to F11 (Fable review of `f88b1ee`), decided by the main session

A review of the section-A commit `f88b1ee` by a Fable session of the main session on 2026-12-04 found eleven points and
some nits, written **Fn** without a hyphen. The main session decided each; session 6c applied them on top of `f88b1ee`
and checked them in its section B (`docs/phase6/freeze.md`, 11 and 14.1; E-57).

**F1 — api and runtime of different releases.** **Decided on 2026-12-04 by the main session:** a release handshake in
1.0.0: `spi.Abi.release`, a non-inline method of the api, returns the api's release; the runtime compares it with its
own first thing at registry assembly and throws a `ReflectionException` naming both versions and the fix; the sbt
plugin fails the build when a resolved api or runtime is not of `reflectionVersion`, on the base configuration's
`dependencyClasspath`, before anything compiles; the framework guide states the one-release rule for frameworks that
depend on the runtime, as scala-ee-cdi does (5.4, 12.2). *Reason:* the compatibility rule promised one release for api
and runtime without anything enforcing it; a framework that requires a newer api with an application that keeps the
plugin's older runtime would fail later and obscurely (`NoSuchMethodError` in `internal`), which no MiMa run catches.
*Rejected:* documentation only; the plugin silently raising the runtime to the api's release, which hides a version
decision in the build; an inline constant, which would compare the runtime with itself.

**F2 — Forward reading.** **Decided on 2026-12-04 by the main session:** the reader is forward compatible: it skips
`x` records between declarations and ignores unknown modifier words in type information and class specifications; an
optional index record `x r <major.minor>`, written first after the header and never by the 1.0 generator, names the
release whose reader a module needs, and a 1.0 reader rejects a later one with `MetadataAbiException` naming both (5.4,
10.9). *Reason:* the compatibility rule said a newer minor generator's module is read as far as the runtime knows the
format, but the 1.0 reader failed on unknown `x` records in type information and on unknown modifier words, and an
addition an older reader cannot skip needs a way to say so before 2.0. *Rejected:* a new ABI for every unskippable
addition (F-8); writing `x r` always.

**F3 — The codec in `spi`.** **Decided on 2026-12-04 by the main session:** `SpecCodec`, the `Specs.scala` records
and `TypeFactory` moved to `internal`, which MiMa and TASTy-MiMa exclude; generated code links only to `ClassMetadata`,
`MetadataModule`, `ProxyModule`, `ProxyHandle`, `GeneratedProxy`, `InterceptedProxy`, `ByNameCall`, `DefaultArguments`,
`PrivateAccess` and, on Scala.js and Scala Native, `ModuleList`; no generated class references `internal` (5.4).
*Reason:* the draft froze the codec and every specification record as binary-stable SPI for 1.x on a wrong premise;
frozen, they would have blocked every format change that is not a pure addition. *Rejected:* keeping them in `spi` with
a "not API" note, which MiMa would still check.

**F4 — Traits gaining members.** **Decided on 2026-12-04 by the main session:** members added to public traits in 1.x
always have an implementation; the test kit's `Stubs`, so that tests do not implement the API's traits. Section B found
that neither MiMa nor TASTy-MiMa reports a concrete addition and both report an abstract one, so the rule needs no
filter (5.4, 11.6). *Reason:* scala-ee-cdi implements `Annotation` in production code and tests implement `Member`; an
abstract addition would break both. *Rejected:* declaring the traits sealed, which breaks existing implementations now;
no rule.

**F5 — Case classes as results.** **Decided on 2026-12-04 by the main session:** `Modifiers` and `MethodModifiers`
final classes over a bit set; `ParameterList`, `ModuleInfo`, `SubtypeCandidate`, `SourcePosition`, `TypeInfo.ClassInfo`
and the test kit's `RecordedCall` final classes with accessors, `equals`, `hashCode`, `toString` and package-private
constructors, printed as the case classes were; the `Type` cases, `TypeParameterInfo`, `AnnotationData` and
`AnnotationValue` stay case classes, closed (7.2, 7.3). *Reason:* a case class cannot gain a field without breaking
`copy`, `apply`, `unapply` and every pattern, and results are what a later release most likely extends. *Rejected:*
final case classes with private `copy` and `apply`, whose `unapply` still freezes the arity; adding fields only in 2.0.

**F6 — Default arguments.** **Decided on 2026-12-04 by the main session:** no default parameters on evolving entry
points: `ProxyFactory.newProxy` in three overloads (without options, with `ObjectMethods`, with `ProxyOptions`),
`newTargetless` and `newIntercepted` with and without `ProxyOptions`, `InterceptorChain.run` with and without a target,
`TypeLookup.of` with and without parameters; `@proxied` keeps its defaults, and a later parameter adds a constructor of
the 1.0 arity (11.6). *Reason:* a default argument is compiled into the caller, so adding a parameter with a default
later is binary-incompatible; named arguments are the annotation idiom, and generated code calls `new proxied(a, b, c)`
for typed instances. *Rejected:* default arguments everywhere; secondary constructors for `@proxied` now.

**F7 — A compatibility check that fails open.** **Decided on 2026-12-04 by the main session:** without a tag
`scripts/verify-compatibility.ps1` compares with HEAD, visibly ("no released baseline yet"), only while the version is
not above the baseline; after that a missing tag fails; the baseline commit is always printed; the baselines are a set
of published versions (14.2). *Reason:* the draft compared with the last commit whenever the tag was missing, so a
checkout without tags would have passed any incompatible change. *Rejected:* a single baseline in `build.sbt`; failing
without a tag before 1.0.0 exists, when the check could not run at all.

**F8 — Archived JARs only decoded.** **Decided on 2026-12-04 by the main session:** section E of the ABI run calls
every invocable constructor, method and readable property of the archived ABI 4 modules of `0d22ece` and creates and
calls proxies of every kind, compiled against the current api; a `LinkageError` fails; `v1.0.0` becomes the archived
build once tagged (14.2). *Reason:* decoding proves the metadata, not that the generated code still links against the
1.x api and runtime, which is what an ABI promise is about. *Rejected:* decoding only; a hand-written list of calls,
which misses classes the modules add.

**F9 — Build-time initialisation.** **Decided on 2026-12-04 by the main session:** "a verified configuration for the
matrix versions, not part of the 1.x compatibility promise" in the guides; a registry error while the image is built
fails the build; strict mode applies in the builder unless the build sets
`-Dcom.anjunar.scalaee.reflection.strict=false`; the CI check extended to the phase-5 proxy program and a registry
conflict (13.4, 16.5). *Reason:* the option depends on GraalVM's and Scala's initialisation behaviour, which this
project does not control, and the two defects let a broken image build pass. *Rejected:* promising it for 1.x; removing
it from 1.0, on which CDI's build-time bootstrap (RR-14) builds.

**F10 — The version before the release.** **Decided on 2026-12-04 by the main session:** `1.0.0-SNAPSHOT` until the
release commit; the main session sets `1.0.0` and the tag `v1.0.0`; the owner then publishes from the tag (18, 19).
*Reason:* a branch that says `1.0.0` before the release would publish snapshots as the release and make the
compatibility check compare 1.0.0 with itself. *Rejected:* `1.0.0` on the branch (the draft). *Fulfilled on
2026-12-05:* the release commit `12364f9` with the annotated tag `v1.0.0`, then `1.0.1-SNAPSHOT` on `82e99fb`
(architecture E-58).

**F11 — Plugin internals.** **Decided on 2026-12-04 by the main session:** `reflectionBench` out of `autoImport`, a
`private[sbt]` key; `GeneratorRunner`, `OutputArchive`, `ReflectionReport` and the generated `PluginInfo` moved to
`com.anjunar.scalaee.reflection.sbt.internal`, excluded from MiMa and TASTy-MiMa (12.2). *Reason:* public objects of a
published plugin are frozen by MiMa whether documented or not, and the build needs these four, so `private[sbt]` is no
option for them. *Rejected:* `private[sbt]` for all, which `build.sbt` and `project/` cannot reach; leaving them public
with a "not API" note.

**Nits and unchanged points.** The test kit's suite runs in CI's Scala.js jobs; TASTy-MiMa checks the Scala.js rows of
api and test kit; `TypeAlgebra.builtIn` is a lookup method, with a CHANGELOG migration; the CDI repository stays
untouched. The licence stays the owner's, with the Central namespace, the credentials and the upload; the release
commit and the tag `v1.0.0` are the main session's.

## Decision on Q-38 (revision 15)

**Q-38 — R115 and `@reflect` on classes that are not annotation classes.** **Decided on 2026-12-05 by the main
session, under the owner's standing instruction of 2026-12-03:** confirmed as built (E-42): R115 applies only to
annotation classes, those that extend `scala.annotation.Annotation`; `@reflect` on any other class makes that class a
discovery root of the `Annotated` scope (architecture 8.2, 9.1). *Reason:* it is what phases 2 and 3 built, what the
1.0 guides describe and what the frozen 1.0 API promises; changing it now would be a behaviour change after the freeze.
*Rejected (this revision's wording):* R115 as an error on every class marked `@reflect` that is not an annotation
class, as 8.2 alone could be read before the merge of phases 2 and 3.
