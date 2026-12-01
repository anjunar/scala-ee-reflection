# Helpers for the scenario scripts. Dot-source this file: . "$PSScriptRoot/lib.ps1"
$script:Root = Split-Path -Parent $PSScriptRoot
$script:Summary = Join-Path $Root 'evidence/summary.txt'

function Invoke-Sbt([string]$Log, [string]$Commands) {
  $out = & "$PSScriptRoot/sbtc.ps1" $Log $Commands
  $out | Where-Object { $_ -match 'reflectionGenerate|compiling|providers|via |^  \w|Exception|error|\+ |passed|failed|elapsed' } |
    ForEach-Object { "    $_" } | Out-Host
  return ($out -join "`n")
}

function Reset-Build { & "$PSScriptRoot/reset.ps1" | Out-Host }

function Restore-Baseline {
  Set-Location $Root
  Copy-Item scenarios/Meters.scala.valueclass lib/src/main/scala/spike/lib/Meters.scala
  Copy-Item scenarios/Vehicle.scala.baseline lib/src/main/scala/spike/lib/Vehicle.scala
  Copy-Item scenarios/Obsolete.scala lib/src/main/scala/spike/lib/Obsolete.scala
  Remove-Item -ErrorAction SilentlyContinue lib/src/main/scala/spike/lib/Added.scala
}

# Records SHA-256 and last-write time of every compiled or generated file of lib and app.
function Save-Snapshot([string]$Name, [string]$Scala = '3.9.0') {
  Set-Location $Root
  $rows = foreach ($p in 'lib', 'app') {
    foreach ($d in 'classes', 'reflect-classes', 'test-classes', 'reflect-test-classes',
                   'src_managed/reflect', 'src_managed/reflect-test',
                   'resource_managed/reflect', 'resource_managed/reflect-test') {
      $dir = "target/out/jvm/scala-$Scala/$p/$d"
      if (Test-Path $dir) {
        Get-ChildItem -Recurse -File $dir | Sort-Object FullName | ForEach-Object {
          $rel = [IO.Path]::GetRelativePath($Root, $_.FullName).Replace('\', '/')
          '{0} {1} {2}' -f (Get-FileHash -Algorithm SHA256 $_.FullName).Hash.Substring(0, 16), $_.LastWriteTimeUtc.Ticks, $rel
        }
      }
    }
  }
  $rows | Set-Content -Encoding utf8 "evidence/snap-$Name.txt"
  return $rows
}

# Classifies every file: ADDED, REMOVED, CHANGED (content), TOUCHED (rewritten, same content).
function Compare-Snapshot([string]$Before, [string]$After, [string]$Out) {
  $a = @{}; $b = @{}
  Get-Content "$Root/evidence/snap-$Before.txt" | ForEach-Object { $f = $_ -split ' ', 3; $a[$f[2]] = $f }
  Get-Content "$Root/evidence/snap-$After.txt" | ForEach-Object { $f = $_ -split ' ', 3; $b[$f[2]] = $f }
  $lines = @()
  $same = 0
  foreach ($k in ($a.Keys + $b.Keys | Sort-Object -Unique)) {
    if (-not $a.ContainsKey($k)) { $lines += "ADDED    $k" }
    elseif (-not $b.ContainsKey($k)) { $lines += "REMOVED  $k" }
    elseif ($a[$k][0] -ne $b[$k][0]) { $lines += "CHANGED  $k" }
    elseif ($a[$k][1] -ne $b[$k][1]) { $lines += "TOUCHED  $k" }
    else { $same++ }
  }
  $lines += "unchanged: $same"
  if ($Out) { $lines | Set-Content -Encoding utf8 "$Root/evidence/$Out.txt" }
  $lines | ForEach-Object { "    $_" } | Out-Host
  return ($lines -join "`n")
}

function Write-Result([string]$Scenario, [bool]$Pass, [string]$Evidence) {
  $line = '{0,-4} {1,-5} {2}' -f $Scenario, ($(if ($Pass) { 'PASS' } else { 'FAIL' })), $Evidence
  Add-Content -Encoding utf8 $Summary $line
  Write-Host "==> $line"
}
