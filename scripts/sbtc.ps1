# Usage: scripts/sbtc.ps1 <log name or -> "<sbt commands>"
# Runs commands through the sbt thin client against the root build's server (started on first use) and saves the
# output to docs/ap0/evidence/<log>.log. The thin client works from PowerShell only on this machine (runtime-half.md
# 5.10); from Git Bash use `sbt --server -batch <commands>` instead.
param([Parameter(Mandatory)][string]$Log, [Parameter(Mandatory)][string]$Commands)
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$sw = [Diagnostics.Stopwatch]::StartNew()
$out = @(& sbt --client $Commands 2>&1 | ForEach-Object { "$_" } |
  Where-Object { $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' -and $_.Trim() -ne '' -and $_ -notmatch '\[0J$' })
$sw.Stop()
$out += "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s"
if ($Log -ne '-') { $out | Set-Content -Encoding utf8 (Join-Path $root "docs/ap0/evidence/$Log.log") }
$out
