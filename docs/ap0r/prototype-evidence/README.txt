Evidence of the AP0-R prototype (docs/ap0r/prototype.md). Text files only (.gitignore excludes *.log).

Written by scripts/differential-ap0r.ps1 at 9197090 (one sbt server, both backends; section 3 of the report):
  differential-summary.txt                 switches Static/Dynamic/Static, checks per backend, isolation, comparisons
  log-*.txt                                the sbt output of every step
  <backend>-conformance-{jvm,native,compare}.txt
  <backend>-fixture-registry-dump-{jvm,native}.txt
  <backend>-synthetic-registry-dump-{jvm,native}.txt
  <backend>-synthetic-calls-{jvm,native}.txt   one line per call of every member of the synthetic module
  <backend>-forbidden-api-scan.txt
  static-forbidden-api-scan-synthetic.txt, static-agent-reachability-metadata.json.txt, static-no-module.txt,
  static-golden-test.txt                   the static backend's existing checks
  static-verify-incremental-summary.txt    scripts/verify-incremental.ps1 -FreshCache, run in the measurement snapshot
  dynamic-availability-*.txt               which backend executes each member (generator output, no opt-in)
  dynamic-sample-*.txt                     generated resources of the dynamic backend (ap0-domain)
  {static,dynamic,dynamic-optin}-ext-checks-{jvm,native}.txt   dynamic-only categories, persistence scenario
  dynamic-optin-*.txt                      opt-in: availability, registrations, synthetic calls

Written by scripts/measure-phase1.ps1 -Backend static|dynamic from a detached snapshot worktree (section 5):
  measure-static/, measure-dynamic/        sitting 1 at 354bdb9: clean, edit, static volume, JARs, native image,
                                           peak working set, generator benchmark, JMH (the dynamic JMH run failed at
                                           setup, see the report), timed-loop call costs incl. native image, memory
  measure2-static/, measure2-dynamic/      sitting 2 at 0669524: clean, edit, generator benchmark, JMH
  Each holds summary.txt, the sbt output of every build, load-*.txt (process list and CPU load), jmh-*.txt (JMH
  results), calls-bench.txt, native.txt and native-image-*.txt (image builder output), memory.txt, rss-* (run output).

Written by scripts/measure-edit-interleaved.ps1 at 0669524 (sitting 3):
  measure-edit-interleaved-1g/, -3g/       edit cycle, static and dynamic alternating in one server (1 GiB, 3 GiB
                                           server heap), summary.txt, per-build sbt output, sbt-server-gc.txt

  load-timeline.txt                        CPU load and foreign build/test processes every 10 s, 14:51 to 16:20
