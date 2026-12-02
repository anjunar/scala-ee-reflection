# Usage: scripts/sbtc.ps1 <log name or -> "<sbt commands>" [-Evidence <dir>]
# Runs commands through the sbt thin client against the root build's server (started on first use) and saves the
# output to <Evidence>/<log>.txt (default docs/phase1/evidence; docs/ap0 is the read-only record of AP0). The thin
# client works from PowerShell only on this machine (runtime-half.md 5.10); from Git Bash use
# `sbt --server -batch <commands>` instead.
param(
  [Parameter(Mandatory)][string]$Log,
  [Parameter(Mandatory)][string]$Commands,
  [string]$Evidence = (Join-Path (Split-Path -Parent $PSScriptRoot) 'docs/phase1/evidence')
)
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$sw = [Diagnostics.Stopwatch]::StartNew()
$out = @(& "$PSScriptRoot/sbt-call.ps1" $Commands 2>&1 | ForEach-Object { "$_" } |
  Where-Object { $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' -and $_.Trim() -ne '' -and $_ -notmatch '\[0J$' })
$sw.Stop()
$out += "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s"
if ($Log -ne '-') {
  New-Item -ItemType Directory -Force $Evidence | Out-Null
  $out | Set-Content -Encoding utf8 (Join-Path $Evidence "$Log.txt")
}
$out
