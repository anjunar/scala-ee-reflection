# Phase 2: the annotation model and Java classes as described types

| | |
|---|---|
| Date | 2026-12-02 |
| Scope | Phase 2 of `docs/ARCHITECTURE.md` (18, 19): annotation sites and structural data (8.1, 8.4), arguments, defaults, nested, repeated and meta-annotations (8.5, 8.6), `@reflect` annotation classes (8.2), Java annotations in the report (ADR-022), Java classes, interfaces, enums and records as described types (7.4) |
| Environment | Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 (and 3.10.1 for the Next axis), scala-cli for the TASTy experiments |
| Branch | `claude/phase2-2d6400`, cut from `master` at `00a4d67`; commits in section 11 |
| Status | @@STATUS@@ |

Marks: **[V]** verified in this work, with the evidence file named (in [`evidence/`](evidence/), `README.txt` lists
every file); **[D]** taken from documentation or an earlier report of this repository (named); **[A]** assumed or
inferred. `docs/ARCHITECTURE.md`, the earlier reports and evidence under `docs/` and `spikes/**` were not changed;
nothing was pushed or merged into `master`; `publishLocal` was not run.

@@BODY@@
