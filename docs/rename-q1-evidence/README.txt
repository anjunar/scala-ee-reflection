Evidence of docs/rename-q1.md (the rename of Q-1 and the decision on Q-35), 2026-12-02, Windows 11, GraalVM 25.3.4.1,
sbt 2.1.2.

Two states were checked. The rename: f9b8125 (the ABI script fixed in 1b3247a). The final code with the decision on
Q-35: 1812e42 (generated code compiled with -Xno-generic-signatures). Files without a suffix are from the final code;
*-before-q35.txt are from the rename. master is 2a6ab68. Every sbt run used a private action cache (SBT_LOCAL_CACHE),
empty when its run or chain of runs began; the static runs started from a clean target directory. Native images were
built one at a time with -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces (project/Ap0.scala).

Rename and class files
  golden-oracles-vs-substitution.txt    the golden oracles after ap0GoldenUpdate against master's oracles under the
                                        plain text substitution of the package: 107 of 115 files identical; the other
                                        8 differ only in the checksum record (z) of five encoded texts and in three
                                        byte counts of the decoded models (+12 per framework symbol)
  class-files-synthetic.txt             master against the rename: +24 bytes per generated class (4,480.9 -> 4,505.0,
                                        budget 4,500); javap of all 1,114 files identical after renaming except the
                                        TASTY attribute
  class-files-q35.txt                   the rename against the final code: -107 bytes per class (4,505.0 -> 4,397.9,
                                        also with Scala 3.10.1); javap identical apart from the Signature attributes
  leftovers.txt                         the search for the old names outside the records, and what it finds

Static checks, Scala 3.9.0 (scripts/verify-static.ps1 -FreshCache -Extra ap0Realistic/registryDumpNative=...)
  static-master-2a6ab68-summary.txt     master, run the same way from a detached snapshot (the baseline)
  static-3.9.0-summary.txt              the final code: every step, the native executables, the result files with their
                                        SHA-256, and verify-static's own raw COMPARE against the run of the rename
  static-3.9.0-summary-before-q35.txt   the rename, with the raw COMPARE against master
  compare-with-master-3.9.0.txt         every result file of the final code against master's after the rename is
                                        applied to master's text, measured times and column padding normalised:
                                        0 unexplained differences (registry dumps of the fixture, the synthetic and
                                        the realistic module byte-identical)
  compare-with-master-3.9.0-before-q35.txt   the same for the rename: 0 unexplained differences
  compare-q35-with-rename-3.9.0.txt     the final code against the rename: identical apart from times
  static-3.9.0-*.txt                    the small result files of the final run (conformance on the JVM and in a native
                                        image with the comparison, fixture registry dumps, golden test, forbidden-API
                                        scans, agent trace, no-module check, extension, annotation and phase-1 checks,
                                        concurrency, allocation, isolation, size limit of a class with 1,000 members);
                                        the synthetic and realistic dumps (10 MB each) and the synthetic calls are
                                        compared in the compare-*.txt files and not kept

Scenario scripts, Scala 3.9.0, each with -Batch, from a detached snapshot
  scenarios-incremental-summary*.txt    scripts/verify-incremental.ps1 -FreshCache: 23 PASS, s4b FAIL as expected
                                        (R20, -Known s4b; "unexpected: none"), as on master and in phase 1b
  scenarios-annotations-summary*.txt    scripts/verify-annotations-incremental.ps1: 5 of 5 PASS
  scenarios-private-summary*.txt        scripts/verify-private-incremental.ps1: 4 of 4 PASS
  abi-compat-2a6ab68-summary*.txt       scripts/verify-abi-compat.ps1 (default -OldCommit 2a6ab68): 11 of 11 PASS
  abi-compat-591cabe-summary*.txt       scripts/verify-abi-compat.ps1 -OldCommit 591cabe: 11 of 11 PASS
                                        (the before-q35 runs are at 1b3247a; the first runs at f9b8125 failed check C
                                        only, through the script bug that 1b3247a fixes; see docs/rename-q1.md 3)

Size limits, corpus, realistic module (the size-and-corpus job of CI), Scala 3.9.0, final code
  size-large-module.txt                 ap0LargeModule/largeCheck: a module of 10,000 classes, JVM, with
                                        SBT_OPTS=-Xmx6g -Xss4M as in CI
  size-corpus.txt                       ap0Corpus/corpusRun: the generator over the Scala 3 library, scala3-compiler and
                                        scalatest-core; generated code compiled with -Xno-generic-signatures
  size-realistic-stats.txt              ap0Realistic/largeCheck: class sizes of the realistic module, JVM

Scala 3.10.1 (scripts/verify-static.ps1 -ScalaVersion 3.10.1 -FreshCache; the static checks of CI's Scala Next job)
  static-3.10.1-summary.txt             the final code: every step; COMPARE against its 3.9.0 run (identical except
                                        times and the scan's count of bytecode references, which the compiler version
                                        changes)
  static-3.10.1-summary-before-q35.txt  the same for the rename
