Evidence of docs/phase1/phase1b.md (phase 1b, 2026-12-02). All runs on Windows 11, Oracle GraalVM 25.3.4.1, sbt 2.1.2.

Milestone 1 (fields, sealed children, trait descriptors, constructor parameters, typed), commit 9285279 and 45997de
  m1-static-summary.txt                  verify-static.ps1 at 9285279: 16 of 16 steps
  m1-phase1-checks-jvm.txt, -native.txt  checks 1 to 51 at 9285279, identical lines
  m1-concurrency-phase1-native.txt       concurrent first access with the field lists
  m1-golden-test.txt                     golden test after the oracle update
  m1-oracle-changes.txt                  which oracle files milestone 1 changed (git diff --stat)
  m1-scenarios.txt                       incremental, annotation, private-access and ABI scripts at 9285279
  m1-synthetic-native-sizes.txt          the native sizes of the synthetic module: master, the breach, the two fixes, worst cases
  m1-native-bisect-used-classes.txt      used classes, master against the breach (-H:+PrintAnalysisCallTree)
  m1-synthetic-measure-after-size-fix.txt  measureNative at 45997de (standard)
  m1-synthetic-measure-worst-case.txt    measureNative at 45997de with the worst-case patch of completion-evidence
  base-synthetic-measure-worst-case.txt  the same for master 8b3427a

Milestone 3 (Q-34, the realistic module)
  m3-realistic-stats.txt, m3-realistic-45-stats.txt   class sizes of the realistic module, 90 and 45 packages
  m3-synthetic-stats.txt                 class sizes of the synthetic module
  m3-realistic-measure.txt               measureNative, 90 packages, at 45997de
  m3-realistic-45-measure.txt            measureNative, 45 packages, at 45997de
  m3-realistic-measure-before-size-fix.txt  measureNative, 90 packages, before the fix of 45997de
  m3-realistic-dump.txt                  registry dump JVM against native image (ca0b286)

Milestone 4 (Scala 3.10.1)
  m4-large-class-3.10.1-failure.txt      the ASM limit and the fix
  m4-next-static-summary.txt             verify-static.ps1 -ScalaVersion 3.10.1 at 45997de: 16 of 16 steps
  m4-next-golden-test.txt                golden test with 3.10.1 against the 3.9.0 oracles
  m4-next-phase1-checks-native.txt       checks 1 to 51 with 3.10.1 in a native image

Final state 45997de (Scala 3.9.0)
  final-static-summary.txt               verify-static.ps1 -FreshCache: 16 of 16 steps (the EXECUTABLE list also names
                                         executables left in that checkout by earlier measurements)
  final-phase1-checks-jvm.txt, -native.txt, final-allocation.txt, final-forbidden-api-scan.txt
  final-scenarios.txt                    the four scenario scripts
  final-measure-summary.txt              measure-phase1.ps1 -Parts clean,edit,static,native,calls (budgets of 14.4)
  final-measure-native.txt, final-calls-bench.txt, final-measure-load-*.txt
