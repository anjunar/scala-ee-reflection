Evidence of docs/phase1/spi-finalisation.md (2026-12-01, Windows 11, this machine). Text files only; .gitignore excludes *.log.
Scratch paths are shortened to <scratch>. Every differential run compares its result files with a run of scripts/differential-ap0r.ps1
on a detached snapshot of master 9c8d640 (17:17 to 17:32).

Milestone 1, discovery seam
  m1-differential.txt                 differential run on a snapshot of milestone 1 against master, file by file, with digests

Milestones 2 and 3, constant kinds and dispatch on AnyRef
  m2-m3-differential.txt              differential run on a snapshot of milestones 1 to 3 against master
  m3-class-file-sizes.txt             generated class files of the synthetic module before and after milestone 3 (first form)
  m3-abi-compat.txt                   master's and milestone 3's generated classes, each with master's and the new runtime
  m3-large-class.txt                  size-limit check: a class with 1,000 members (range-split dispatch methods)
  m3-correction-s5a.txt               why incremental scenario s5a failed with milestone 3's first form, and which forms avoid it
  m3-native-variants.txt              native executables of the synthetic main with four generated forms (second correction)

Milestone 4, one dispatch method with an operation code
  m4-prototype-diff.txt               the prototype (emitter and SPI) and a generated sample
  m4-class-file-sizes.txt             class files and generated sources of seven variants
  m4-second-pass-a-*.txt, -b-*.txt    second-pass compiler profiles, one JVM per variant (sittings a and b)
  m4-second-pass-c-interleaved.txt    second-pass compiler profiles, all variants interleaved in one JVM (sitting c, the basis)
  m4-load-*.txt                       process list and CPU load before each profile

Milestone 5, descriptor layer
  m5-differential.txt                 differential run on a snapshot of milestones 1 to 5 against milestones 2 and 3 and against master
  m5-suite-against-old-runtime.txt    the new DescriptorCallSuite against the descriptor code before milestone 5
  m5-incremental-summary.txt          scripts/verify-incremental.ps1 -FreshCache on that snapshot (s5a fails: milestone 3's first form)

Final states
  final-differential.txt              differential run with the first correction of milestone 3 (e1507f7 form, a cast in every case)
  final-incremental-summary.txt       incremental scenarios with the first correction
  final2-differential.txt             differential run of the final state (fb1fae9 form, match ascribed)
  final2-incremental-summary.txt      incremental scenarios of the final state

Milestone 6, measurements (scripts/measure-phase1.ps1 -Parts jmhjson,calls[,native]; each directory: summary.txt, the JMH JSON
results, the timed loops (calls-bench.txt), the sbt logs and the machine load before each part)
  m6-master-static/                   master, static backend
  m6-master-dynamic/                  master, dynamic backend
  m6-final-static/                    8b8594d (first correction's generated form), static backend, with the native part
  m6-final2-static/                   fb1fae9 (final), static backend, with the native part
  m6-final-dynamic/                   8b8594d, dynamic backend (the dynamic backend does not use the generated dispatch code)
  m6-tables.txt                       the comparison tables of section 7, built from the summaries
