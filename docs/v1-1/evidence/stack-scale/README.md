# The generator at the Anjunar stack's shape: 58 modules, 1,290 described classes (E-60)

The Anjunar stack plan's A-R5 (`IdeaProjects/ANJUNAR-STACK-PLAN.md`, approved by the owner on 2026-12-08): "Measure the
generator at the stack's shape (about 60 modules, 1,600 classes) before C2 relies on it". The stack audit
(`IdeaProjects/ANJUNAR-STACK-AUDIT.md` 6.1) found that nothing was measured near 60 modules (the largest test has three
levels), and that any change of an upstream JAR runs every dependent module's generator again.

## Setup

Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0. `sbt-scala-ee-cdi` 1.1.0-SNAPSHOT (Scala EE
CDI's `master` at `693b467`, published locally), which brings `sbt-scala-ee-reflection` **1.0.1**; Scala EE Property
1.0.0. Reflection 1.1.0 changes nothing the generator's time depends on (E-59), so 1.0.1 stands for it.

The build is `spikes/stack-scale` (`generate.mjs`): 58 sbt modules at the shape of the stack's JVM side
(`IdeaProjects/_stack/anjunar-stack` at `4402d10f`): platform-jvm (124 files), platform-lexical, the domain and REST
module of each of the 27 features, the adventure feature's narrative module and the server, with the stack's
dependencies between the domain modules and its 1,603 main source files, one class each. Every module has the plug-ins
with `reflectionScope := Annotated`; 1,290 classes are described: 588 `@Entity` classes with Property's holders, 534
beans (266 `@ApplicationScoped`, 102 `@Singleton`, 166 `@RequestScoped`), 166 `@Dto` classes and the two annotation
classes; 313 helper objects are not. Three trees from the same sources:

| Tree | What it is |
|---|---|
| plugins | the build as the stack would have it: the generator in the plug-in's cached class loader (the default) |
| plain | the same sources without the plug-ins, the APIs as libraries: what the compiler alone costs |
| fork | the plug-ins with `reflectionFork := true`: the generator in a forked JVM per module |

`measure.ps1` holds `IdeaProjects\LOADRUN.lock`, pins itself and its children to the P-cores (affinity `0xFFFF`) and
runs each tree in its own sbt server with a fresh `SBT_LOCAL_CACHE`, so that nothing is replayed from sbt's cache:
`clean; compile`; a body change in platform-jvm (`PlatformHelper1.normalize`, a class that is not described); a public
member in user-domain (`UserEntity1.extra`, a described entity); both undone; and, for plugins and fork,
`stack-server/run` (Scala EE CDI's E-C67). Run 1 (20:12 to 20:36): all three trees, two rounds. Run 2 (20:39 to 20:49):
clean compiles of plain and plugins only, three rounds, because plain varied. `summary.txt` holds both runs' `run.txt`,
the output of `summarize.mjs` and four per-module tables; the logs themselves are not kept.

**The machine was not quiet.** The lock keeps the family's load runs apart, but during the runs other sessions' JVMs ran
on all cores: the JSON mapper's checks until 20:42, then an sbt server, two native-image builds and two application
servers (seen at 20:43). The plain build took 28 to 53 s with nothing changed between rounds. The figures below are
therefore medians with their ranges, and ratios are of medians; a quiet machine would narrow the ranges, not move the
findings. An unpinned trial before the runs, on a busier machine, took 256 s with the plug-ins against 74 s without.

sbt's summary line counts "N errors" in every tree, plain included: these are its action cache's events for results it
did not store (`sbt.util.ActionCache`, `ActionCacheEvent.Error`), not failures. No log has an `[error]` line, and every
command exited 0.

## Results

**Clean compilation of the 58 modules** (sbt's elapsed time of `clean; compile`; in brackets the client's wall time,
with the server's start and the loading of 58 projects, 165,784 settings):

| Tree | Rounds (s) | Median | Wall, median |
|---|---|---|---|
| plain | 53, 28, 45, 41, 34 | 41 s | 63 s |
| plugins | 74, 69, 84, 65, 68 | 69 s | 88 s |
| fork | 120, 106 | 113 s | 128 s |

* With the plug-ins the clean build takes **1.7 times** the plain one (medians; 1.4 to 2.5 round by round). The
  generator's own time is **16.8 to 20.6 s** per clean build over 1,290 classes, 13 to 16 ms a class; the second pass
  compiles 1,406 generated sources in 58 modules.
* **The generator's runs are serialised.** All 58 modules run in the same cached class loader (the same generator, API
  and inspector JARs give one key), and `GeneratorRunner.runInProcess` synchronises on the loader, because the inspector
  and the compiler are not meant to run concurrently in one loader (ADR-002). The modules' times including the wait add
  up to 56 to 72 s per clean build against 17 to 21 s of generator work; in run 1's first round `inquiry-rest`, 4
  classes, waited 2.7 s for a run of 0.2 s.
* **Forking is no way out.** Each forked generator starts cold (4 to 5 s a module, 240 to 290 s in all), and the clean
  build takes 106 to 120 s, 1.6 times the plug-ins' default.

**Incremental compilation** (run 1, two rounds each; sbt's elapsed time):

| Change | plain | plugins | fork | Generators run; files written |
|---|---|---|---|---|
| Body of `PlatformHelper1.normalize` in platform-jvm (not described) | 9, 7 s | 25, 26 s | 66, 86 s | all 58; none |
| Public member `extra` of `UserEntity1` in user-domain (described) | 9, 9 s | 34, 22 s | 68, 110 s | 51 (user-domain and every module that depends on it); 2, in user-domain |
| Both undone | 5, 7 s | 11, 9 s | 45, 25 s | none (sbt's cache) |

* Zinc recompiles one source in the first pass in both cases, as without the plug-ins. **The generator runs for every
  downstream module**, because its inputs include the content hashes of the dependency class path (12.3, "Metadata
  invalidation"): a body change in a class nobody describes costs 58 generator runs, 12.0 to 12.7 s of generator time,
  and writes nothing; the build takes 25 s instead of 7 to 9 s. A new member of an entity costs 51 runs and one file of
  the second pass.

## Findings

* **F-R5-1. At the stack's size the plug-in build costs 1.7 times a plain one, and an edit in a low module costs about
  three times.** The clean build is within the budget the synthetic module has (at most 2 times, 14.4), measured here on
  the whole build rather than on the generator and the second pass alone. The incremental cost is the larger one for the
  stack's developers: an edit in platform-jvm costs 25 s instead of 8 s on this machine.
* **F-R5-2. The serialised in-process generator.** At 58 modules the generator's runs queue behind one lock. A small
  pool of class loaders for one key, so that the generators of independent modules run at once, would take the wait off
  the build's critical path; each loader holds its own inspector and compiler classes. **[P]** for 1.1 or later, not
  built: it needs a measurement of the memory per loader and of the parallel speed-up.
* **F-R5-3. Downstream generators rerun on any upstream change.** The generator of a module reads, of its dependencies,
  their manifests and the TASTy of the classes its own signatures reach (skeletons, inherited annotations), not every
  byte of their JARs. A key on what it reads, or on Zinc's API hashes of the dependency's classes together with its
  manifest, would let a body change pass without a run **[P]**, not built: Zinc's API hash must be shown to cover what
  the generator reads (annotations, inline bodies, the classes behind a manifest).
* `reflectionFork` is for a JDK other than sbt's, as 12.1 says, not for speed.
* What this does not show: the stack's own classes (its entities have more members, its services more dependencies),
  Scala.js modules, a CI machine, the IDE's import (BSP).
