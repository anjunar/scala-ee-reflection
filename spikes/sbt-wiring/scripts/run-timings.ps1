# Timings of the sbt-wiring spike: generator in a cached class loader versus a forked JVM, cold and
# warm, on the fixture and on the synthetic 1,000-class module `big`. Writes evidence/timings.txt.
# Usage: spikes/sbt-wiring/scripts/run-timings.ps1
. "$PSScriptRoot/lib.ps1"
Set-Location $Root
Remove-Item Env:SPIKE_SCALA, Env:SPIKE_INSPECTOR, Env:SPIKE_FORK -ErrorAction SilentlyContinue
$timings = Join-Path $Root 'evidence/timings.txt'
"# run-timings.ps1, $(Get-Date -Format s), $env:NUMBER_OF_PROCESSORS logical CPUs" | Set-Content -Encoding utf8 $timings
Remove-Item -ErrorAction SilentlyContinue big/edit.flag

function Add-Timing([string]$Label, [string]$Output) {
  $gen = [regex]::Matches($Output, 'reflectionGenerate\[([\w-]+)\]: (classes=\d+) .*? in (\d+) ms \(([^,)]+(, \w+)?)') |
    ForEach-Object { "gen[$($_.Groups[1].Value)] $($_.Groups[2].Value) $($_.Groups[3].Value) ms ($($_.Groups[4].Value))" }
  $scalac = [regex]::Matches($Output, '\[(\w+)\] Scala compilation took ([\d.]+) s') |
    ForEach-Object { 'scalac[{0}] {1:N2} s' -f $_.Groups[1].Value, [double]$_.Groups[2].Value }
  $compiling = [regex]::Matches($Output, '\[(\w+)\] compiling (\d+) Scala sources? to .*\\([\w-]+) \.\.\.') |
    ForEach-Object { "$($_.Groups[1].Value)/$($_.Groups[3].Value): $($_.Groups[2].Value) files" }
  $wall = [regex]::Match($Output, 'client wall time: ([\d.]+) s').Groups[1].Value
  $line = '{0,-44} wall {1,5} s | {2} | {3} | {4}' -f $Label, $wall, ($gen -join '; '), ($compiling -join ', '), ($scalac -join ', ')
  Add-Content -Encoding utf8 $timings $line
  Write-Host "==> $line"
}

Restore-Baseline

# Fixture, generator in a cached class loader (default) and in a forked JVM.
foreach ($fork in 'false', 'true') {
  $env:SPIKE_FORK = $fork
  $mode = if ($fork -eq 'true') { 'forked' } else { 'loader' }
  Reset-Build
  Add-Timing "fixture $mode, first build (cold)" (Invoke-Sbt "t-fixture-$mode-1" 'app/run')
  Copy-Item scenarios/Added.scala lib/src/main/scala/spike/lib/Added.scala
  Add-Timing "fixture $mode, add a class (warm)" (Invoke-Sbt "t-fixture-$mode-2" 'app/run')
  Remove-Item lib/src/main/scala/spike/lib/Added.scala
  Add-Timing "fixture $mode, remove it (cache hit)" (Invoke-Sbt "t-fixture-$mode-3" 'app/run')
  Add-Timing "fixture $mode, clean + build (warm)" (Invoke-Sbt "t-fixture-$mode-4" 'clean; app/run')
}

# Synthetic module of 1,000 classes.
foreach ($fork in 'false', 'true') {
  $env:SPIKE_FORK = $fork
  $mode = if ($fork -eq 'true') { 'forked' } else { 'loader' }
  Reset-Build
  Invoke-Sbt "t-big-$mode-0" 'generator/package; spi/package' | Out-Null
  Add-Timing "big $mode, first build (cold)" (Invoke-Sbt "t-big-$mode-1" 'debug; big/compile; info')
  Add-Timing "big $mode, no-op" (Invoke-Sbt "t-big-$mode-2" 'debug; big/compile; info')
  Add-Timing "big $mode, clean + build (warm)" (Invoke-Sbt "t-big-$mode-3" 'big/clean; debug; big/compile; info')
  New-Item -ItemType File -Force big/edit.flag | Out-Null
  Add-Timing "big $mode, add a field to one class" (Invoke-Sbt "t-big-$mode-4" 'debug; big/compile; info')
  Remove-Item big/edit.flag
  Add-Timing "big $mode, revert it (cache hit)" (Invoke-Sbt "t-big-$mode-5" 'debug; big/compile; info')
}

Remove-Item Env:SPIKE_FORK -ErrorAction SilentlyContinue
Reset-Build
Restore-Baseline
Get-Content $timings
