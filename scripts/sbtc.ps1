# Usage: scripts/sbtc.ps1 <log name or -> "<sbt commands>" [-Evidence <dir>] [-Batch]
# Runs commands against the root build and saves the output to <Evidence>/<log>.txt (default docs/phase1/evidence;
# docs/ap0 is the read-only record of AP0), through scripts/SbtClient.ps1: the thin client against the root build's
# server (started on first use), or with -Batch one `sbt --server -batch` process per call, as CI does. The thin client
# works from PowerShell only on this machine (runtime-half.md 5.10). Returns the cleaned output lines; does not throw
# when sbt reports a failure (the caller decides), only when sbt does not return within the time limit of SbtClient.ps1.
param(
  [Parameter(Mandatory)][string]$Log,
  [Parameter(Mandatory)][string]$Commands,
  [string]$Evidence = (Join-Path (Split-Path -Parent $PSScriptRoot) 'docs/phase1/evidence'),
  [switch]$Batch
)
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$logFile =
  if ($Log -eq '-') { Join-Path ([IO.Path]::GetTempPath()) ('sbtc-' + [Guid]::NewGuid().ToString('N') + '.txt') }
  else { New-Item -ItemType Directory -Force $Evidence | Out-Null; Join-Path $Evidence "$Log.txt" }
$out = @(Invoke-SbtCommands -Commands $Commands -LogFile $logFile -Batch:$Batch -NoThrow)
$status = @(Get-Content $logFile | Select-Object -Last 2)
if ($Log -eq '-') { Remove-Item -ErrorAction SilentlyContinue $logFile }
$out + $status
