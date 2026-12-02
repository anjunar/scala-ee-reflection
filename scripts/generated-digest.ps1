# Phase 3, milestone 4 (architecture document 12.3, 19 phase 3): generated sources and resources byte-identical across
# Linux and Windows. Writes one line per generated file of every module with the plugin that the build has compiled,
# "<sha256> <kind> <path>", sorted, where kind is source, resource or class (the second pass's class files, reported
# but not required to match). With -Compare <a> <b> it compares two such files, written on two systems, and fails if a
# generated source or resource differs or is missing on one side.
#
# Usage (PowerShell, project root):
#   scripts/generated-digest.ps1 -Out target/evidence/digests/<os>.txt
#   scripts/generated-digest.ps1 -Compare linux.txt windows.txt -Out comparison.txt
param([string]$Out = '', [string[]]$Compare = @())

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot

if ($Compare.Count -eq 2) {
  function Read-Digest([string]$File) {
    $m = @{}
    Get-Content $File | Where-Object { $_ -notmatch '^#' -and $_.Trim() -ne '' } | ForEach-Object { $f = $_ -split ' ', 3; $m[$f[2]] = @($f[0], $f[1]) }
    $m
  }
  $a = Read-Digest $Compare[0]; $b = Read-Digest $Compare[1]
  $lines = @(); $same = @{ source = 0; resource = 0; class = 0 }; $bad = 0
  foreach ($k in (@($a.Keys) + @($b.Keys) | Sort-Object -Unique)) {
    $kind = if ($a.ContainsKey($k)) { $a[$k][1] } else { $b[$k][1] }
    if (-not $a.ContainsKey($k)) { $lines += "only in $([IO.Path]::GetFileName($Compare[1])): $kind $k"; if ($kind -ne 'class') { $bad++ } }
    elseif (-not $b.ContainsKey($k)) { $lines += "only in $([IO.Path]::GetFileName($Compare[0])): $kind $k"; if ($kind -ne 'class') { $bad++ } }
    elseif ($a[$k][0] -ne $b[$k][0]) { $lines += "differs: $kind $k"; if ($kind -ne 'class') { $bad++ } }
    else { $same[$kind]++ }
  }
  $summary = @(
    "# generated-digest.ps1 -Compare $($Compare -join ' ')",
    "identical: $($same.source) generated sources, $($same.resource) generated resources, $($same.class) class files of the second pass",
    "differences in generated sources or resources: $bad; all differences: $($lines.Count)"
  ) + $lines
  if ($Out) { New-Item -ItemType Directory -Force (Split-Path -Parent $Out) | Out-Null; $summary | Set-Content -Encoding utf8 $Out }
  $summary | Out-Host
  if ($bad -gt 0) { exit 1 }
  exit 0
}

$rows = @()
$targets = Get-ChildItem -Directory (Join-Path $Root 'target/out/jvm') -ErrorAction SilentlyContinue | ForEach-Object { Get-ChildItem -Directory $_.FullName }
foreach ($module in $targets) {
  foreach ($pair in @(@('src_managed/reflect', 'source'), @('resource_managed/reflect', 'resource'), @('reflect-classes', 'class'))) {
    $dir = Join-Path $module.FullName $pair[0]
    if (-not (Test-Path $dir)) { continue }
    Get-ChildItem -Recurse -File $dir | Where-Object { $pair[1] -ne 'class' -or $_.Extension -eq '.class' } | ForEach-Object {
      $rel = ($module.Name + '/' + $pair[0] + '/' + [IO.Path]::GetRelativePath($dir, $_.FullName)).Replace('\', '/')
      $rows += '{0} {1} {2}' -f (Get-FileHash -Algorithm SHA256 $_.FullName).Hash.ToLowerInvariant(), $pair[1], $rel
    }
  }
}
$rows = $rows | Sort-Object { ($_ -split ' ', 3)[2] }
$header = "# generated-digest.ps1, $(Get-Date -Format s), $([Runtime.InteropServices.RuntimeInformation]::OSDescription): $($rows.Count) files"
if (-not $Out) { $Out = Join-Path $Root 'target/evidence/digests/digest.txt' }
New-Item -ItemType Directory -Force (Split-Path -Parent $Out) | Out-Null
(@($header) + $rows) | Set-Content -Encoding utf8 $Out
Write-Host "$header -> $Out"
