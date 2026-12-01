# Usage: scripts/sbtc.ps1 <log-name or -> "<sbt commands>"
# Runs commands through the sbt thin client against the spike's server, with the spike-local
# action cache (.sbt-cache) and an optional SPIKE_SCALA, and saves the output to evidence/<log>.log.
param([Parameter(Mandatory)][string]$Log, [Parameter(Mandatory)][string]$Commands)
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$env:SBT_LOCAL_CACHE = Join-Path $root '.sbt-cache'
$sw = [Diagnostics.Stopwatch]::StartNew()
$out = @(& sbt --client $Commands 2>&1 | ForEach-Object { "$_" } |
  Where-Object { $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' -and $_.Trim() -ne '' -and $_ -notmatch '\[0J$' })
$sw.Stop()
$out += "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 1)) s"
if ($Log -ne '-') { $out | Set-Content -Encoding utf8 (Join-Path $root "evidence/$Log.log") }
$out
