Evidence of docs/rename-q1.md (the rename of Q-1), 2026-12-02, Windows 11, GraalVM 25.3.4.1, sbt 2.1.2.

The code under test is f9b8125 on branch claude/rename-q1-945b19; master is 2a6ab68. Every sbt run used a private action
cache (SBT_LOCAL_CACHE), empty when its run or chain of runs began; the static runs started from a clean target
directory. Native images were built one at a time
with -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces (project/Ap0.scala).

Rename checks
  golden-oracles-vs-substitution.txt    the golden oracles after ap0GoldenUpdate against master's oracles under the
                                        plain text substitution of the package: 107 of 115 files identical; the other
                                        8 differ only in the checksum record (z) of five encoded texts and in three
                                        byte counts of the decoded models (+12 per framework symbol)
  class-files-synthetic.txt             the synthetic module's generated class files, master against the rename:
                                        +24 bytes per class (4,480.9 -> 4,505.0, budget 4,500); javap of all 1,114
                                        files identical after renaming except the TASTY attribute
  leftovers.txt                         the search for the old names outside the records, and what it finds

Static checks, Scala 3.9.0 (scripts/verify-static.ps1 -FreshCache -Extra ap0Realistic/registryDumpNative=...)
  static-master-2a6ab68-summary.txt     master, run the same way from a detached snapshot (the baseline)
  static-3.9.0-summary.txt              the rename: every step, the native executables, the result files with their
                                        SHA-256, and verify-static's own raw COMPARE against the baseline
  compare-with-master-3.9.0.txt         every result file against master's after the rename is applied to master's
                                        text, measured times and column padding normalised: 0 unexplained differences
                                        (the registry dumps of the fixture, the synthetic and the realistic module are
                                        byte-identical; the synthetic calls output differs only in renamed names)
  static-3.9.0-*.txt                    the small result files of that run (conformance on the JVM and in a native
                                        image with the comparison, fixture registry dumps, golden test, forbidden-API
                                        scans, agent trace, no-module check, extension, annotation and phase-1 checks,
                                        concurrency, allocation, isolation, size limit of a class with 1,000 members);
                                        the synthetic and realistic dumps (10 MB each) and the synthetic calls are
                                        compared in compare-with-master-3.9.0.txt and not kept

Scenario scripts, Scala 3.9.0, each with -Batch, from a detached snapshot of f9b8125
  scenarios-incremental-summary.txt     scripts/verify-incremental.ps1 -FreshCache: 23 PASS, s4b FAIL as expected
                                        (R20, -Known s4b; "unexpected: none"), as on master and in phase 1b
  scenarios-annotations-summary.txt     scripts/verify-annotations-incremental.ps1: 5 of 5 PASS
  scenarios-private-summary.txt         scripts/verify-private-incremental.ps1: 4 of 4 PASS
  abi-compat-2a6ab68-summary.txt        scripts/verify-abi-compat.ps1 (default -OldCommit 2a6ab68), at 1b3247a: 11 of 11 PASS
  abi-compat-591cabe-summary.txt        scripts/verify-abi-compat.ps1 -OldCommit 591cabe, at 1b3247a: 11 of 11 PASS
                                        (the first runs, at f9b8125, failed check C only, through the script bug
                                        that 1b3247a fixes; see docs/rename-q1.md 3)

Size limits, corpus, realistic module (the size-and-corpus job of CI), Scala 3.9.0
  size-large-module.txt                 ap0LargeModule/largeCheck: a module of 10,000 classes, JVM, with
                                        SBT_OPTS=-Xmx6g -Xss4M as in CI
  size-corpus.txt                       ap0Corpus/corpusRun: the generator over the Scala 3 library, scala3-compiler and
                                        scalatest-core
  size-realistic-stats.txt              ap0Realistic/largeCheck: class sizes of the realistic module, JVM

Scala 3.10.1 (scripts/verify-static.ps1 -ScalaVersion 3.10.1 -FreshCache; the static checks of CI's Scala Next job)
  static-3.10.1-summary.txt             every step; COMPARE against the 3.9.0 run of the rename (identical except times and
                                        the scan's count of bytecode references, which the compiler version changes)
