# Scenario 9 (assumption A-6): lib and app on Scala 3.10.1, the generator compiled with 3.9.0 runs
# on the 3.10.1 TASTy Inspector. Negative control: the 3.9.0 inspector on 3.10.1 TASTy.
# Appends to evidence/summary.txt. Usage: spikes/sbt-wiring/scripts/run-scenario9.ps1
. "$PSScriptRoot/lib.ps1"
Set-Location $Root
Remove-Item Env:SPIKE_FORK, Env:SPIKE_INSPECTOR -ErrorAction SilentlyContinue
$env:SPIKE_SCALA = '3.10.1'

# TASTy header: magic 5C A1 AB 1F, then major, minor, experimental as single-byte naturals (high bit set).
function Get-TastyVersion([string]$File) {
  $b = [IO.File]::ReadAllBytes((Resolve-Path $File))
  '{0}.{1}' -f ($b[4] -band 0x7f), ($b[5] -band 0x7f)
}

Restore-Baseline
Reset-Build
$o = Invoke-Sbt s9-scala-3.10.1 'show lib/scalaVersion; show generator/scalaVersion; show lib/reflectionToolClasspath; app/run; lib/test'
$libTasty = Get-TastyVersion 'target/out/jvm/scala-3.10.1/lib/classes/spike/lib/Track.tasty'
$genTasty = Get-TastyVersion 'target/out/jvm/scala-3.9.0/generator/classes/spike/generator/Main.tasty'
"TASTy of lib (3.10.1): $libTasty`nTASTy of generator (3.9.0): $genTasty" | Set-Content -Encoding utf8 evidence/s9-tasty-versions.txt
Write-Result 'S9' ($o -match 'scala3-tasty-inspector_3/3.10.1' -and $o -match 'spike.lib.Track via lib: length=12.5m' -and $o -match 'providers on the Test classpath: lib, lib-test' -and $libTasty -ne $genTasty) `
  "lib/app on 3.10.1 (TASTy $libTasty), generator compiled with 3.9.0 (TASTy $genTasty) ran on the 3.10.1 inspector; app/run and lib/test pass (evidence/s9-*)"

# Negative control: the 3.9.0 inspector cannot read 3.10.1 TASTy, so the tool configuration is needed.
$env:SPIKE_INSPECTOR = '3.9.0'
Reset-Build
$o = Invoke-Sbt s9-negative-inspector-3.9.0 'lib/Reflect/compile'
Write-Result 'S9n' ($o -match 'reflection generator failed|error') `
  'control: with the 3.9.0 inspector on 3.10.1 classes the generator fails (evidence/s9-negative-inspector-3.9.0.log)'

Remove-Item Env:SPIKE_SCALA, Env:SPIKE_INSPECTOR -ErrorAction SilentlyContinue
Reset-Build
Restore-Baseline
