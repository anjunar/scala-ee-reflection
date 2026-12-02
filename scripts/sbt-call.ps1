# One sbt call for the scenario scripts (docs/phase1/completion.md, milestone 10).
#
# Default: the thin client (`sbt --client`), so that every call of a script goes to one server, started on the first call.
# With SCALA_EE_SBT_ONESHOT=true every call is a one-shot `sbt --server -batch` instead, and `shutdown` does nothing: the
# thin client never returned on GitHub's Windows runner (CI run 46784417140, step "Effective annotations - incremental
# scenarios across modules": the first `sbt --client` call ran for 69 minutes until the job was cancelled). The action
# cache (SBT_LOCAL_CACHE) and Zinc's analysis are on disk, so incremental builds behave alike in both modes.
#
# Usage: & "$PSScriptRoot/sbt-call.ps1" "<commands>" 2>&1 | ...
param([Parameter(Mandatory)][string]$Commands)

if ($env:SCALA_EE_SBT_ONESHOT -eq 'true') {
  if ($Commands.Trim() -eq 'shutdown') { return }
  & sbt --server -batch $Commands
} else {
  & sbt --client $Commands
}
