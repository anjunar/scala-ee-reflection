Evidence for docs/phase1/completion.md. Every file is a text file (.txt, because .gitignore ignores *.log).
Machine: Windows 11 Pro, 28 logical CPUs, 32 GiB; Oracle GraalVM 25.3.4.1 (JDK 25.0.4.1), sbt 2.1.2, Scala 3.9.0.

Final verification (detached worktree of fa91f86; scripts/verify-static.ps1 and the scenario scripts):
  final-static-summary.txt            verify-static.ps1: every step and its result, compared with the run of 370611b
  final-phase1-checks-jvm.txt         the 46 phase-1 checks on the JVM
  final-phase1-checks-native.txt      the same in a native image (lines identical to the JVM's)
  final-golden-test.txt               golden test of the generator (all oracles)
  final-forbidden-api-scan.txt        forbidden-API scan of api, runtime and generated classes
  final-forbidden-api-scan-synthetic.txt  the same for the synthetic module
  final-conformance-compare.txt       AP0 conformance, JVM against native image
  final-concurrency-phase1-jvm.txt, final-concurrency-phase1-native.txt,
  final-concurrency-synthetic-jvm.txt, final-concurrency-synthetic-native.txt
                                      32 threads at first access (milestone 5)
  final-allocation.txt                allocation per call, Graal JIT and C2 (milestone 9)
  final-isolation.txt                 error isolation (milestone 7, R4)
  final-large-class.txt               the 1,000-member class (milestone 6)
  final-large-module.txt              the 10,000-class module (milestone 6)
  final-no-module.txt                 a program without metadata
  final-ext-checks-jvm.txt, final-ext-checks-native.txt
  final-annotation-checks-jvm.txt, final-annotation-checks-native.txt
  final-incremental.txt               scripts/verify-incremental.ps1 (14.3 scenarios; s4b the known failure of R20)
  final-annotations-oneshot.txt       scripts/verify-annotations-incremental.ps1 in the one-shot mode CI uses on Windows
  final-private.txt                   scripts/verify-private-incremental.ps1
  final-abi-compat-summary.txt        scripts/verify-abi-compat.ps1 (591cabe's generator and runtime)
  final-corpus.txt                    ap0Corpus/corpusRun (milestone 8) with the generator of fa91f86
  final-driver.txt                    the stages of the final run, with start times and durations

Budgets (scripts/measure-phase1.ps1; summary of each run):
  m1-measure.txt                                      right after milestone 1 (c09303d), standard synth.Main
  m1-class-file-sizes.txt                             class-file sizes of that run
  m1-measure-worst-case-before-correction.txt         c09303d with worst-case-synth-main.patch.txt: 12,465 B per class
  m1-measure-after-correction.txt                     81a1f6b (newArray only where needed), standard
  m1-measure-worst-case-after-correction.txt          81a1f6b with the patch
  final-measure.txt                                   fa91f86, standard: clean, edit, static, native
  final-measure-worst-case.txt                        fa91f86 with the patch: native
  worst-case-synth-main.patch.txt                     the patch: every entry point of milestone 1 reachable

Earlier runs of this work:
  m8-corpus-first-run.txt             the first corpus run (generator of e7abb67)
  m8-corpus-final-run.txt             the corpus run at the end of milestone 8 (e6cd0a5)
  m10-static-summary.txt              verify-static.ps1 on 370611b (the calls step failed)
  m10-abi-compat-summary.txt          verify-abi-compat.ps1 on 370611b (failed: section 8, D15)
  m10-findings.txt                    the differing call line, and the order and outcome of that run's stages
  ci-run-46784417140.txt              the CI run on master 421bbd9: jobs, steps, the JDK 17 lines of the failed step

Second round (section 13 of the report; detached worktree of 7d958ce, the ABI run repeated on 1a8036d):
  round2-driver.txt                   the stages of the run
  round2-static-summary.txt           verify-static.ps1, compared with the final run of fa91f86
  round2-annotations-batch.txt        verify-annotations-incremental.ps1 -Batch
  round2-private-batch.txt            verify-private-incremental.ps1 -Batch
  round2-incremental-batch.txt        verify-incremental.ps1 -FreshCache -Batch
  round2-abi-compat-7d958ce-failed.txt  verify-abi-compat.ps1 -Batch on 7d958ce (the escaping defect)
  round2-abi-compat-summary.txt       verify-abi-compat.ps1 -Batch on 1a8036d (Q-23: A1, A2, B)
