Evidence of docs/phase2/report.md (phase 2: the annotation model of section 8 and Java classes as described types),
2026-12-02, Windows 11, Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0 unless a file says 3.10.1.
Native images were built one at a time with -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces
(project/Ap0.scala). Every sbt run of a script used a private action cache (SBT_LOCAL_CACHE), empty when it began.

Experiments
  tasty-experiments.txt                 the TASTy facts of report section 2: sites and target meta-annotations,
                                        argument trees (blocks, arrays, varargs, enum cases, objects), default
                                        getters, meta-annotations of library classes, Java classes through the
                                        class-file reader; javap of rendered typed instances (no ClassTag)

Static checks, Scala 3.9.0, branch at 61a2272 (scripts/verify-static.ps1 -FreshCache -Compare <master's results>
-Extra phase-2 checks, phase-2 registry dump, realistic registry dump)
  static-3.9.0-summary.txt              every step (all ok), the native executables, the result files with SHA-256
                                        (also of the large dumps not copied here), and the comparison with master's
                                        result files of docs/rename-q1-evidence/static-3.9.0-*.txt
  static-3.9.0-*.txt                    the result files: unit tests, golden test, scans, large class, agent trace,
                                        conformance (JVM, native, compare), fixture registry dumps, no-module, extension
                                        corpus, effective annotations, phase-1 checks, concurrency, allocation,
                                        isolation, phase-2 checks (24 of 24, JVM and native), phase-2 registry dumps
  phase2-negative.txt                   the negative check (bba3af1): @reflect violations fail the generator with
                                        R115/R102 errors and positions; Java classes of a module without Scala source
                                        are reported (R116)

  phase2-forbidden-api-scan.txt         ADR-007 scan of the generated classes of ap0/phase2/annotations and ap0/phase2/java
  phase2-golden-test.txt                the golden test of the phase-2 fixtures against ap0/phase2/*-metadata
  golden-oracle-changes.txt             the oracles of the existing fixtures, master against the branch: which
                                        generated sources changed (only by the new records) and which model lines

Measurements (report section 9), from detached snapshots: branch bba3af1 (phase2-snap-branch), master 00a4d67
(phase2-snap-master); scripts/measure-phase1.ps1 and ap0Realistic/measureNative
  measure-branch-summary.txt            branch, first round: clean (5 runs), edit (5), static volume, native (synthetic,
                                        three executables), generator bench; under the heaviest load of the day
  measure-branch-load-start.txt         the process list when it began (other sessions' JVMs)
  measure-master-summary.txt            master: static volume, native (synthetic), generator bench
  measure-{branch,master}-realistic.txt the realistic module's native measurement (three executables)
  measure-{branch,master}-realistic-stats.txt   its classes and members (1,088; 17,659)
  measure-times-{master,branch}-{1,2}.txt       build times, master and branch alternately, three clean builds and
                                        three edits per round; measure-times-order.txt gives the order and times
  measure-{branch,master}-synthetic-native-rerun.txt   ap0Synthetic/measureNative again, back to back: the same sizes
                                        for the executables with metadata and reachable, the one without 4 KB apart
                                        on the branch; JVM and native bootstrap
  measure-native-bootstrap-alternating.txt      the two with-metadata executables, ten cold runs each, alternately

Static checks, Scala 3.10.1, snapshot of bba3af1 (scripts/verify-static.ps1 -FreshCache -ScalaVersion 3.10.1 -Extra
phase-2 checks, phase-2 registry dump)
  static-3.10.1-summary.txt             every step ok, result files with SHA-256 (the phase-2 dumps equal 3.9.0's)
  static-3.10.1-*.txt                   phase-2 checks (JVM, native), golden test (against the 3.9.0 oracles), conformance
                                        compare, phase-1 and annotation checks (native), forbidden-API scan
  static-3.10.1-phase2-golden-negative-scan.txt   the phase-2 golden test, negative check and scan with 3.10.1

Scenarios, -Batch, bba3af1
  scenarios-incremental-summary.txt     14.3 scenarios 1 to 8 and their restores: 23 of 24, the known s4b (R20)
  scenarios-annotations-summary.txt     effective annotations across modules (a1, a2, b1 to b3): 5 of 5
  scenarios-private-summary.txt         private access: two edits, two stale pairs: 4 of 4
  scenarios-abi-compat-summary.txt      the ABI compatibility run against 2a6ab68: every check

Addendum (report section 17): the corpus regression after the merge (CI run 46933626640) and its fix 1e49e68
  addendum-before-fix.txt               the generator of 7a682cf on the new fixture p2.Overloads: the CI's E134 for
                                        @specialized on a type parameter, E007 for two parameter lists, E134 nested;
                                        the silent case @Wide("w": Any) with scala-cli
  addendum-corpus-run.txt               ap0Corpus/corpusRun after the fix: PASS; the twelve R102 lines of the fix
  addendum-phase2-negative.txt          the negative check with its overload part: eight R102 warnings, five instances
                                        written, none of the others
  addendum-phase2-golden-test.txt       the phase-2 golden test against the rewritten oracles
  addendum-phase2-forbidden-api-scan.txt  the ADR-007 scan of the phase-2 generated classes
  addendum-static-summary.txt           scripts/verify-static.ps1 -FreshCache at 1e49e68 with the phase-2 checks and
                                        dump, compared with the result files of static-3.9.0-*.txt
  addendum-static-*.txt                 its result files that differ from static-3.9.0-*.txt (the phase-2 checks with
                                        check 25, the phase-2 dumps with the new fixture classes)
  addendum-3.10.1-phase2.txt            Scala 3.10.1: the phase-2 golden test against the 3.9.0 oracles, checks (JVM),
                                        negative check and scan
