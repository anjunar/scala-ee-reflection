Evidence of the AP0-R prototype (docs/ap0r/prototype.md). Text files only (.gitignore excludes *.log).

Written by scripts/differential-ap0r.ps1 (one sbt server, both backends):
  differential-summary.txt                 switches Static/Dynamic/Static, checks per backend, isolation, comparisons
  log-*.txt                                the sbt output of every step
  <backend>-conformance-{jvm,native,compare}.txt
  <backend>-fixture-registry-dump-{jvm,native}.txt
  <backend>-synthetic-registry-dump-{jvm,native}.txt
  <backend>-synthetic-calls-{jvm,native}.txt   one line per call of every member of the synthetic module
  <backend>-forbidden-api-scan.txt
  static-forbidden-api-scan-synthetic.txt, static-agent-reachability-metadata.json.txt, static-no-module.txt,
  static-golden-test.txt                   the static backend's existing checks
  dynamic-availability-*.txt               which backend executes each member (generator output)
  dynamic-sample-*.txt                     generated resources of the dynamic backend
  {static,dynamic,dynamic-optin}-ext-checks-{jvm,native}.txt   dynamic-only categories, persistence scenario
  dynamic-optin-*.txt                      opt-in: availability, registrations, synthetic calls

Written by scripts/measure-phase1.ps1 -Backend static|dynamic from a detached snapshot worktree:
  measure-static/, measure-dynamic/        summary.txt plus the sbt output of every build and the load records

Written by hand from sbt runs (named in the report):
  jmh-*.txt                                JMH on HotSpot, both backends, Graal JIT and C2, -prof gc
