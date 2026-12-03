# Phase 3, milestone 4 (architecture document 12.3, 19 phase 3): generated files byte-identical across Linux and Windows.
# Writes one line per generated file of every module with the plugin that the build has compiled, on every platform
# (target/out/jvm, target/out/sjs1, target/out/native0.5), "<sha256> <kind> <path>", sorted, where kind is source,
# resource or class (the second pass's output: class files, and Scala.js IR or Scala Native IR next to them). With
# -Compare <a> <b> it compares two such files, written on two systems, and fails if a generated file differs or is
# missing on one side.
#
# Phase 6 (docs/phase6/platforms.md, work item 4): class files are compared as strictly as sources and resources. Until
# then 16 of them differed between Linux and Windows and were only reported: generated code expands
# DefaultArguments.get, an inline method of scala-ee-reflection-api, and the TASTy of the expansion records offsets in the
# api's source file, which a CRLF checkout shifts. .gitattributes keeps Scala and Java sources LF everywhere since.
# -ReportClasses restores the old behaviour (class differences listed, not failed), for comparing older digests.
#
# Usage (PowerShell, project root):
#   scripts/generated-digest.ps1 -Out target/evidence/digests/<os>.txt
#   scripts/generated-digest.ps1 -Compare linux.txt windows.txt -Out comparison.txt [-ReportClasses]
param([string]$Out = '', [string[]]$Compare = @(), [switch]$ReportClasses)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot

if ($Compare.Count -eq 2) {
  function Read-Digest([string]$File) {
    $m = @{}
    Get-Content $File | Where-Object { $_ -notmatch '^#' -and $_.Trim() -ne '' } | ForEach-Object { $f = $_ -split ' ', 3; $m[$f[2]] = @($f[0], $f[1]) }
    $m
  }
  function Test-Counted([string]$Kind) { -not ($ReportClasses -and $Kind -eq 'class') }
  $a = Read-Digest $Compare[0]; $b = Read-Digest $Compare[1]
  $lines = @(); $same = @{ source = 0; resource = 0; class = 0 }; $bad = 0
  foreach ($k in (@($a.Keys) + @($b.Keys) | Sort-Object -Unique)) {
    $kind = if ($a.ContainsKey($k)) { $a[$k][1] } else { $b[$k][1] }
    if (-not $a.ContainsKey($k)) { $lines += "only in $([IO.Path]::GetFileName($Compare[1])): $kind $k"; if (Test-Counted $kind) { $bad++ } }
    elseif (-not $b.ContainsKey($k)) { $lines += "only in $([IO.Path]::GetFileName($Compare[0])): $kind $k"; if (Test-Counted $kind) { $bad++ } }
    elseif ($a[$k][0] -ne $b[$k][0]) { $lines += "differs: $kind $k"; if (Test-Counted $kind) { $bad++ } }
    else { $same[$kind]++ }
  }
  $summary = @(
    "# generated-digest.ps1 -Compare $($Compare -join ' ')$(if ($ReportClasses) { ' -ReportClasses' })",
    "identical: $($same.source) generated sources, $($same.resource) generated resources, $($same.class) class and IR files of the second pass",
    "differences that fail the comparison: $bad$(if ($ReportClasses) { ' (class files only reported)' }); all differences: $($lines.Count)"
  ) + $lines
  if ($Out) { New-Item -ItemType Directory -Force (Split-Path -Parent $Out) | Out-Null; $summary | Set-Content -Encoding utf8 $Out }
  $summary | Out-Host
  if ($bad -gt 0) { exit 1 }
  exit 0
}

$rows = @()
# target/out/<platform>/scala-<version>/<module>
$targets = Get-ChildItem -Directory (Join-Path $Root 'target/out') -ErrorAction SilentlyContinue |
  ForEach-Object { Get-ChildItem -Directory $_.FullName } | ForEach-Object { Get-ChildItem -Directory $_.FullName }
$compiled = @('.class', '.sjsir', '.nir')
foreach ($module in $targets) {
  $prefix = [IO.Path]::GetRelativePath((Join-Path $Root 'target/out'), $module.FullName).Replace('\', '/')
  # The JVM's modules keep the path of phase 3 (<module>/...), so that digests of earlier runs still compare.
  if ($prefix.StartsWith('jvm/')) { $prefix = $module.Name }
  foreach ($pair in @(@('src_managed/reflect', 'source'), @('resource_managed/reflect', 'resource'), @('reflect-classes', 'class'))) {
    $dir = Join-Path $module.FullName $pair[0]
    if (-not (Test-Path $dir)) { continue }
    Get-ChildItem -Recurse -File $dir | Where-Object { $pair[1] -ne 'class' -or $compiled -contains $_.Extension } | ForEach-Object {
      $rel = ($prefix + '/' + $pair[0] + '/' + [IO.Path]::GetRelativePath($dir, $_.FullName)).Replace('\', '/')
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
