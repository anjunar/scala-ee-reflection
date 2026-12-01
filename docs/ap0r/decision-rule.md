# AP0-R decision rule: one execution backend or two

Status: accepted by the project owner on 2026-12-01, before any of the measurements it refers to existed. The rule is
fixed in advance so that the numbers cannot shape the bar they are judged against. It will be folded into
`docs/ARCHITECTURE.md` when that document is revised after AP0-R. **Decided on 2026-12-01: the static backend only**
(section "Decision" below; ADR-026 in the architecture document).

## Decision of 2026-12-01: the static backend only

After the comparison of two implementations that the amendment below asks for, the project owner decided to keep only
the static backend (generated dispatchers, ABI 2). The dynamic backend is removed from `master`; its reports and
evidence stay as the record (`docs/ap0r/prestudy.md`, `docs/ap0r/prototype.md`).

The comparison on the four criteria of the amendment:

| Criterion | Evidence | Outcome |
|---|---|---|
| Functional scope | Private and protected state, the one category the static renderer could not reach, is reachable without reflection through companion-expanded derivation, on the JVM, in a native image, on Scala.js and on Scala Native (`docs/ap0r/q10-private-access.md`). The other dynamic-only categories are "at first" limits of the static renderer (`docs/ap0r/prototype.md` 1.3). | Static, once the renderer limits are closed |
| Scala EE Persistence | Scenario (b), hydration through a private constructor and private `var` fields: 6.2 to 8.3 ns per row statically on HotSpot, about 68 ns estimated for the dynamic backend (`q10-private-access.md` 5) | Static |
| JVM development build | Edit cycle about 10 to 20 % shorter with the dynamic backend; clean build: the backend's own phases 0.5 instead of 2.2 times plain compilation (`prototype.md` 5.2) | Dynamic |
| Run-time performance and memory | After the descriptor-layer fix, static 2.3 to 3.0 times as fast through the public API on HotSpot, 1.8 to 2.0 times in the native image; native executable 13 % smaller (`docs/phase1/spi-finalisation.md` 7, `prototype.md` 5.3) | Static |

The orientation values: D not met (16 to 21 %); P1 not met (13 %); P2 met on HotSpot and at the threshold in the native
image; P3 met. The dynamic backend's one advantage, build time, did not outweigh about 1,900 lines of backend-specific
code, a second CI path, a scoped exception to ADR-007 and the parity work every later capability would need.

## Amendment of 2026-12-01: orientation values, decided on a comparison

After the first ABI 2 numbers, the project owner clarified the intent of the rule. The thresholds D and P below are
orientation values, not exclusion criteria. The decision between one and two backends is taken on an actual comparison
of two implementations, not on the edit-cycle numbers of the dispatcher backend alone. Permanent support of both
backends is not decided.

Development time is one reason for a reflection backend among several. The comparison assesses each of them:

1. **Functional scope.** Member categories the dispatcher backend does not execute under today's rules (pre-study 3.5:
   opaque types in signatures, F-bounded and higher-kinded type parameters, top-level definitions, more than 64
   default parameters, private and protected members with the class author's opt-in).
2. **Scala EE Persistence.** Hydrating entities and reaching private state with the class author's opt-in, within the
   limits of JEP 500 (final fields are never written).
3. **Simplicity of the JVM development build.** No second compilation pass, no hidden configuration, no generated
   sources.
4. **Run-time performance and memory**, measured on HotSpot and in a native image.

Scala.js and Scala Native became goals after 1.0 on the same day. They require the dispatcher backend in every
outcome; they do not exclude a second, JVM-only backend.

The numbers that led to the amendment, recorded so that the change stays traceable (`docs/phase1/abi2.md`, evidence
`docs/phase1/evidence/measure-abi2/`): on Windows the edit cycle took 7.9 to 8.0 s in sbt total, of which about 1.1 s
was work only the dispatcher backend does (the second pass and the tasks of its configuration). That bounds what a
reflection backend can save at about 14 %, or about 28 % without the 4.1 s of JAR re-packaging that both backends pay
on Windows.

Steps 1 to 4 of the order of work below are done (ABI 2: `docs/phase1/abi2.md`; pre-study: `docs/ap0r/prestudy.md`).
Next are steps 5 to 8, as a limited reflection prototype on the existing SPI.

## What is being decided

Today's design (`docs/ARCHITECTURE.md`, draft 0.6) executes application members through generated Scala dispatchers
that are compiled in a second pass. Two proposals of 2026-12-01 question that:

1. **Reflection instead of dispatchers.** Keep the TASTy analysis and the canonical model, ship the metadata as
   resources, generate the native-image registrations, and execute through cached `java.lang.reflect` members. No
   generated source, no second pass.
2. **Both.** Reflection as the development backend, dispatchers (ABI 2, ADR-024) as the production backend, behind one
   API and one model, selected at build time, with semantic parity between the two as a hard invariant.

There are three possible outcomes: the dispatcher backend alone, the reflection backend alone, or both.

## The rule

Both backends are kept for users only if **both** conditions hold.

| # | Condition | Threshold |
|---|---|---|
| D | Development: the reflection backend shortens the edit cycle compared with the dispatcher backend on ABI 2 | by at least 30 % |
| P | Production: the dispatcher backend delivers something the reflection backend does not reach | at least one of P1, P2, P3 |
| P1 | Native executable size | at least 20 % smaller than with the reflection backend |
| P2 | Synthetic bulk workloads | at least twice the throughput of the reflection backend |
| P3 | A property the reflection backend demonstrably cannot provide | a reproducible case from the pre-study or the comparison, not an argument |

Otherwise users get **one** backend. If that backend is the reflection backend, the dispatcher generator stays in the
framework's own continuous integration as a test oracle: it compiles calls for the fixture corpus, so the Scala
compiler cross-checks the JVM member mapping that the reflection backend relies on.

The rule decides between two backends and one. It does not decide which single backend remains. That follows from the
comparison against the fitness criteria below and from the stop criteria of the pre-study; no numeric bar is fixed for
it.

## How the thresholds are measured

These definitions were added when the rule was written down. They make the accepted thresholds measurable and are
meant to leave them unchanged.

* **Fixture.** The synthetic module of 1,112 described classes (`ap0/synthetic`, generated by
  `scripts/GenerateSynthetic.java`), with identical metadata coverage for both backends: the same classes, the same
  members, the same model.
* **Conditions.** One machine with no other build or session running; both backends measured in the same sitting from
  the same commit. The median of at least five runs, reported with its range.
* **D, edit cycle.** Wall time of the sbt command a developer runs after adding one `val` to one class of the fixture,
  in a warm sbt server: `compile`, including everything the plugin adds. This is the "sbt total" row of section 6.3 in
  `docs/ap0/report.md`, not the sum of the plugin's own phases. AP0 measured 6.9 to 8.8 s there, of which the second
  pass took 1.0 to 1.4 s and the generator, which both backends run, 2.4 to 3.2 s. The plugin's own phases are reported
  next to the total, because the total also contains sbt's fixed costs, such as re-packaging JARs.
* **P1, executable size.** Size in bytes of the native executable of the fixture's program, built with
  `--exact-reachability-metadata`, once per backend. The growth per described class over the same program without
  metadata is reported as well.
* **P2, bulk workloads.** Warm throughput on HotSpot and in the native image, for workloads that are defined before
  they are run. At least: reading and writing every property of many objects; constructing many objects through their
  primary constructor; calling a proxied method through three interceptors. The threshold is met if the median ratio
  across the workloads reaches 2 on HotSpot or in the native image. These are synthetic workloads on the reflection
  API. They do not benchmark dependency injection, persistence, REST or JSON frameworks, which do not exist yet.
* **P3.** For example a member category or a registration that works in a native image only with dispatchers, or a
  difference between JVM and native image that the reflection backend cannot close.

## Fitness criteria for a single backend

From the first proposal. The comparison reports against each of them.

* Scala semantic fidelity is intact; the existing conformance checks pass, with identical results on the JVM and in a
  native image.
* The public API is unchanged wherever practical; there is no silent semantic degradation.
* A native image needs no hand-maintained metadata and no tracing agent.
* No class-path scanning and no custom bytecode generation at run time.
* Run-time performance is acceptable for enterprise workloads, judged on the synthetic workloads above.

For the reflection backend in addition, from the review of that proposal:

* every mapping from a Scala member to a JVM member is verified against the class file at build time;
* the runtime resolves only members named in the metadata, never by enumeration;
* the registrations and the table of executable members are generated from the same record.

## Order of work

As set with the second proposal:

1. Complete the ABI 2 measurements (branch `claude/abi2-encoded-specs-0ca551`). They are not interrupted.
2. Carry out the pre-study (`spikes/java-reflection/`, report `docs/ap0r/prestudy.md`).
3. Validate the JVM member mapping against actual class files. Part 1 of the pre-study.
4. Verify precise native-image reflection registrations. Part 2 of the pre-study.
5. Introduce the shared execution-backend abstraction. The SPI of section 10.1 of the architecture (`ClassMetadata`,
   `MetadataModule`) already is that seam: operations by member index, with argument validation in front of them.
6. Implement the reflection backend as a second implementation of that SPI.
7. Run differential conformance tests across both backends.
8. Compare both backends on the fixture.
9. Apply this rule.
10. Revise the architecture document and the roadmap on the evidence.
