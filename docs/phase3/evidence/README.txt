Evidence of the phase-3 report (docs/phase3/report.md), Windows 11, 2026-12-02. Every file is a .txt file because
.gitignore ignores *.log. Absolute paths name this machine's checkout, worktree or temporary directories.

m1-sample.txt                  scripts/verify-sample.ps1: samples/hello with the published plugin, its lines
scripted.txt                   sbtScalaEeReflection/scripted before the merge with phase 2 (snapshot of 0554100)
scripted-merged.txt            the same on the merged code (d150d58), scope-annotated again on 5794494
m3-manifest-example.txt        the build manifest of ap0-ann-app (described classes and copied-annotation hashes)
m4-incremental.txt             scripts/verify-incremental.ps1 -FreshCache -Batch on the merged code: the steps of 14.3
m4-incremental-s4b.txt         scenario 9 (s4b) alone, before the merge, after the correction of its check
m4-annotations-incremental.txt scripts/verify-annotations-incremental.ps1 -Batch on the merged code, summary
m4-private-incremental.txt     scripts/verify-private-incremental.ps1 -Batch on the merged code, summary
m5-bsp.txt                     scripts/verify-bsp.ps1: what sbt's BSP server tells an IDE, summary
m5-bsp-exchange.txt            the JSON-RPC exchange of that run (requests -->, responses and notifications <--)
m6-report-phase1.txt           reflectionReport of ap0-phase1, first 100 lines
m6-no-module-lookup.txt        noModuleLookup: the JVM and native-image lines without any metadata module
m7-link-check.txt              linkCheck: fastLinkJS on Node.js, nativeLink, JVM; the lines compared
q13-probe.txt                  the generator over the synthetic module and over 1, 10, 100 of its TASTy files
q18-sizes.txt                  sizes of the generated classes' TASTy in JARs and class directories
final-static.txt               scripts/verify-static.ps1 on the merged code (d150d58), Scala 3.9.0, JVM and native image
final-static-3.10.1.txt        the same with SCALA_EE_SCALA_VERSION=3.10.1 on 5794494 (link check skipped), phase-2 checks
measure-before.txt             scripts/measure-phase1.ps1 on a detached snapshot of master 7a682cf: clean, edit, static
measure-after.txt              the same on a detached snapshot of 5794494, with the native and bench parts
measure-before-native.txt      the native part on the snapshot of 7a682cf, measured right after
realistic-measurements.txt     ap0Realistic/measureNative on the snapshot of 5794494 (build 1)
realistic-measurements-2.txt   the same again (build 2 of the same code)
realistic-measurements-before.txt  ap0Realistic/measureNative on the snapshot of 7a682cf
m2-first-read-probe.txt        where the declare step's 9.4 s went: task timings before and after, file-system probe
corpus-run.txt                 ap0Corpus/corpusRun on da3e157 (after the second merge of master)
final-checks-merged.txt        on da3e157: verify-static.ps1, phase 2's checks and dump, the realistic dump, the
                               realistic archive against 5794494, result files compared with the run on d150d58
scripted-final.txt             sbtScalaEeReflection/scripted on da3e157
scenarios-final.txt            the three scenario scripts on da3e157

Follow-up after the merge into master (report section 16), branch claude/phase3-followup:
q18-after.txt                  JAR sizes without the $$Reflection TASTy files (Q-18), same measure as q18-sizes.txt
followup-duplicates.txt        ap0DupConflict/duplicateChecks: 9.6 at run time, JVM and native image
ci-run-46961188734.txt         the first CI run with phase 3's jobs (master 72d36b5): jobs, the failing step, determinism
followup-checks.txt            the checks of the follow-up: static set, phase-2 checks, realistic dump, corpus run,
                               scripted tests, scenarios, BSP probe, sample
