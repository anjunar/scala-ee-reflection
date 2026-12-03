Evidence of docs/phase5/report.md (phase 5: JDK interface proxies and interception). Every file is a .txt, because
.gitignore excludes *.log. Paths inside the files are those of the machine that ran them (detached snapshots
p5-snap and p5-before; the scratchpad of the session).

Checks (report sections 5, 6, 13)
  m1-verify-static.txt, m1-forbidden-api-scan.txt    verify-static.ps1 after milestone 1 (e690c4a)
  verify-static-58b7b74.txt                          verify-static.ps1 after milestones 2 to 5 and shapeFor (58b7b74)
  log-link-check-no-clang.txt                        its link check, failed for want of clang in the sbt server
  final-verify-static.txt                            verify-static.ps1 on ade1838, Scala 3.9.0, every step ok
  final-*.txt                                        its result files (golden test, scans, phase-5 checks, check 9,
                                                     agent trace, negative check, key test, link check)
  final-verify-static-3.10.1.txt                     the same set with Scala 3.10.1
  final-checks.txt                                   phase 2's negative check, the realistic dump, the scenarios
  corpus-run-ade1838-failed.txt, corpus-run.txt      the corpus run before and after the fix of 8301fe0
  final-scripted.txt                                 the nine scripted tests on 8301fe0, scratch Ivy home
  abi-probe.txt                                      runtimes and modules of master and 8301fe0 crossed
  driver-checks.txt                                  the script that ran the checks after verify-static

Measurements (report section 8), master cf90778 against 8301fe0, nothing else building
  measure-synthetic-before.txt, -after.txt           scripts/measure-phase1.ps1 -Parts clean,edit,static,native
  realistic-measurements-{before,after}-{1,2,3}.txt  ap0Realistic/measureNative, three builds each (Q-40)
  call-overhead.txt                                  ap0Phase5Checks/callOverhead (Graal JIT, C2, native image)
  jmh-graal.txt, jmh-graal-2.txt, jmh-c2.txt         ap0Phase5Jmh/Jmh/run -prof gc
  ap0p-overhead.txt, ap0p-jmh-graal.txt, -c2.txt     AP0-P's own harness and benchmark, same machine, same day
  size-and-first-use.txt                             ap0Phase5Size100/sizeMeasure (1, 10, 100 shapes; first use)
  classfiles.txt                                     generated class files of the phase-5 modules; realistic changes
  measure-driver-summary.txt, driver-measure.txt     the order of the measurement steps and the scripts

Follow-up after the merge (report section 17)
  followup-ci-run-47007701403.txt                    the first CI run with phase 5 (master f40e476), every job passed
  followup-item2-jdk-method.txt                      which Method the JDK passes for one key with two return types
  followup-item2-attempt.diff.txt                    the reverted attempt at decision 2 (b)
  followup-verify-static.txt, -3.10.1.txt            verify-static.ps1 on d63c6e9, Scala 3.9.0 and 3.10.1
  followup-checks.txt                                phase 2, realistic dump, corpus run, scripted tests, scenarios
                                                     (d63c6e9), and the final run on 70ca4f4
  followup-phase5-*.txt                              the phase-5 result files of the final run (70ca4f4)
