# Architecture draft 0.9: open decisions for the project owner

Date 2026-12-02. Companion to `docs/ARCHITECTURE.md`, draft 0.9.

## Summary of the revision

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

## Decisions

Each decision is an open question in 16.4 of the architecture document, with the report that proposes it and the
evidence. The recommendation is the report's, not a decision of this draft. "Needed by" is when the work that follows
depends on the answer.

**Q-14 — Invocation budgets.** *Needed by the end of phase 1.* The first invocation benchmarks exist (14.4; E-29,
`docs/phase1/spi-finalisation.md` section 8). Proposed for the static backend, warm, single-threaded, at a monomorphic
call site: the public API at most 10 ns above the SPI on HotSpot and in a native image; at most the direct call plus
15 ns on HotSpot; no allocation by the descriptor layer beyond the caller's varargs array and the result; through the
SPI on HotSpot at most 5 ns for get, set and invoke with up to four arguments, and at most the direct call plus 2 ns for
construct; the error path not budgeted; megamorphic call sites set once measured. Today's worst cases are 7.5 ns, 9.6 ns
and 2.6 ns, so the budgets leave about a factor of two. *Recommendation:* adopt them; gate the allocation budget in every
CI run and the time budgets in a nightly run on a quiet runner. *What it changes:* 14.4 gains the table as budgets, Q-14
closes, and CI gains an allocation gate and a nightly job.

**Q-21 — The class-file budget.** *Needed by the end of phase 1.* The budget of at most 3 KB per generated class is
missed: 4,478 bytes per class with the module class (E-24, E-29, E-31). What remains is the constant pool of the dispatch
code (2.1 KB), the encoded specification (0.95 KB) and debug attributes that Scala 3.9 cannot switch off (0.5 KB). Even
every reduction considered would leave about 4 KB. *Recommendation* (E-24, E-29): re-base the budget on the measured 4.3
to 4.5 KB. *Alternative:* a module-wide type and symbol table in the index, estimated at 150 to 300 bytes per class,
not tried. *What it changes:* re-basing changes one row of 14.4 and the first-step acceptance criterion of 19 is met; the
alternative changes the encoded format (10.9) and needs a measurement first.

**Q-22 — How the clean-build budget is judged.** *Needed by phase 3.* Generator plus second pass may cost at most twice
plain compilation. Measured: 2.21 with the generator's sbt task, 1.59 with the generator's own time (E-31). The
difference is sbt storing the 1,014 generated sources in its action cache synchronously, about 9.7 s per clean build on
Windows (E-24). *Recommendation* (E-24): count it as build-integration cost that phase 3 owns, and report the
generator's own time and the task time separately. *To decide:* which of the two figures the budget applies to, and
whether phase 3 must bring the task time under it. *What it changes:* the verdict of one row of 14.4 and the phase-3
acceptance criterion on build overhead.

**Q-23 — A content-dependent ABI version.** *Needed before the first published artifact.* A module that contains a
class with a private accessor declares ABI 3; every other module declares 2; the runtime accepts 2 to 3 (5.4; E-31).
ABI 3 exists because a runtime of ABI 2 would skip the new records and dispatch private members as public ones without
the layout check. *Recommendation* (E-31): keep the version content-dependent and record it in 5.4 and 10.1, which
draft 0.9 does as the current state. *Alternative:* one version for every module of a generator release; an ABI 2
runtime would then reject modules it could read. *What it changes:* if kept, nothing; otherwise the generator and 5.4.

**Q-24 — Stale copies of annotations across versions (R23).** *Needed by phase 3.* Within an sbt build, copies of an
ancestor's annotations follow every change, because the generator's cache key covers the dependency classpath (Q-20,
closed by E-31). A copy can still go stale when the run-time class path holds another version of the ancestor than the
one the module was generated against, for example after dependency eviction; the run time cannot see it.
*Recommendation* (E-31): record a hash of each ancestor's copied annotations in the build manifest (9.2), let a
downstream generator that sees the ancestor on its own class path compare it and warn, and keep copies across modules,
since forbidding them would drop the annotations of every library trait. *What it changes:* the manifest format and
the plugin work of phase 3; R23 would then be mitigated.

**Q-25 — The caller's argument array.** *Needed by the end of phase 1.* For speed, the array of a varargs call reaches
the dispatcher without a copy (10.3; E-29). A caller that passes its own `Array[Any]` with `arr*` and changes it from
another thread during the call can make the dispatcher see a value that validation never saw. E-29 leaves the choice to
the architecture document. *Options:* accept and document it, which is the current code; or copy on every call, which
costs what the descriptor layer's rework removed. *What it changes:* a sentence in 7.3 and 10.3, or a copy in the
runtime and a few nanoseconds per call.

**Q-26 — `Member.isAccessible`.** *Needed by phase 2.* It is in the API of 7.3 but not implemented: non-public members
are described only through the class author's accessor, so every described member is accessible (E-31).
*Recommendation* (E-31): document it as `true` for every described member, or drop it. *Third option:* describe
non-public members of classes without an accessor as metadata only, as draft 0.8 allowed, which gives `isAccessible` a
meaning and makes private members visible to frameworks that only read metadata. *What it changes:* 7.3, 7.4 and the
generator's selection of members.

**Q-27 — Setter override chains in the effective view.** *Needed by phase 2.* The effective view of a property follows
overridden getters only; an annotation written on a trait `var` sits on its getter (8.7; E-31). *Recommendation*
(E-31): either add setter chains to the property row of 8.7 or drop setters from it. *What it changes:* 8.7 and, if
added, the generator's override references for setters.

**Q-28 — Freezing the SPI shape now.** *Needed by the end of phase 1.* E-29 recommends freezing the SPI as it is:
dispatch on `AnyRef`, separate dispatch methods, `ModuleList`, with `update`, `…WithDefaults`, `newArray` and
`ByNameCall` added under the same conventions. The roadmap freezes API and ABI only in phase 6 (18). *What it changes:*
if adopted, later changes to the dispatch contract need a new ABI version even before 1.0; phases 2 to 5 would add to the
SPI only additively.

**Q-29 — A link check against JVM-only APIs.** *Needed by phase 3.* A compile-only check cannot find JVM-only APIs in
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
