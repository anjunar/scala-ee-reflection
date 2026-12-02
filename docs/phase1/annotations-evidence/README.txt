Evidence of docs/phase1/annotations-and-private-access.md (2026-12-01, Windows 11, this machine). Text files only;
.gitignore excludes *.log. Scratch paths are shortened to <scratch>. Every verification ran on a detached snapshot
worktree of the named commit, with a freshly started sbt server and a private, empty action cache.

Milestone 1, the dynamic backend removed
  m1-baseline-master-summary.txt      scripts/verify-static.ps1 on a snapshot of master 591cabe: steps, executables, result files
  m1-verify-summary.txt               the same on a snapshot of 3af55d6, compared with master file by file
  m1-diff-against-master.txt          every result file of milestone 1 against master's, after removing the backend name
  m1-incremental-summary.txt          scripts/verify-incremental.ps1 -FreshCache (14.3) on the snapshot of 3af55d6

Milestone 2, effective annotations
  m2-verify-summary.txt               scripts/verify-static.ps1 on a snapshot of 4015dad, compared with milestone 1
  m2-diff-against-m1.txt              the result files against milestone 1, after removing the provenance suffix and the
                                      declaredAnnotatedWith queries the registry dump gained
  m2-annotation-checks-jvm.txt        the twelve conformance checks of 8.7 on the JVM ...
  m2-annotation-checks-native.txt     ... and in the native image (result lines identical; timings on standard error)
  m2-incremental-summary.txt          14.3 on the snapshot of 3424cae
  m2-annotations-incremental-summary.txt   scripts/verify-annotations-incremental.ps1 (Q-20, R23) on the snapshot of 4015dad
  m2-q20-*.txt                        the effective views of each scenario step (baseline, a1, a2, b1, b2, b3, restored)

Milestone 3, private access
  m3-verify-summary.txt               scripts/verify-static.ps1 on a snapshot of bcbd2f3, compared with milestone 2
  m3-ext-checks-jvm.txt               the corpus checks with private access, scenario (b), on the JVM ...
  m3-ext-checks-native.txt            ... and in the native image (no reflection registration)
  m3-annotation-checks-jvm.txt        the annotation checks again on milestone 3
  m3-forbidden-api-scan.txt           the scan with the generated classes of the corpus and the PrivateAccess expansions
  m3-incremental-summary.txt          14.3 on the snapshot of bcbd2f3
  m3-annotations-incremental-summary.txt   the cross-module annotation scenarios on bcbd2f3
  m3-private-incremental-summary.txt  scripts/verify-private-incremental.ps1 on bcbd2f3: a private member renamed and inserted,
                                      stale pairs; p1 counted as FAIL because the script expected the old name (report 5.5)
  m3-pa-*.txt                         the check lines of each step, the stale run (s1) and the stale compilation (s2)
  m3b-private-incremental-summary.txt the same script, p1 corrected, on a snapshot of 08f2c4e
  m3b-pa-*.txt                        its step files

Measurements (14.4, synthetic module; scripts/measure-phase1.ps1 -Parts clean,edit,static,native, then
scripts/ClassFileSizes.java over the generated classes), one snapshot after the other, nothing else of this work compiling
  measure-<tag>-summary.txt           tag master (591cabe), m2b (4015dad), m3 (bcbd2f3)
  measure-<tag>-class-file-sizes.txt  bytes of the 1,112 generated metadata classes by part
  measure-<tag>-load.txt              the processes and CPU load recorded before each part
