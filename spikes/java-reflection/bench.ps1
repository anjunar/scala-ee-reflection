# Part 3 of the AP0-R pre-study: warm cost per call and first-call cost, on HotSpot and in a native image.
# Needs `.\build.ps1 generate` first (out\jars\fixture.jar). Writes out\bench\*.txt.
#   HotSpot with the Graal JIT (Oracle GraalVM's default) and with C2 (-XX:-UseJVMCICompiler)
# scala-cli does not compile Java sources with --server=false, so Bench.java is compiled with javac.
param([int]$FirstRuns = 7, [switch]$NativeOnly)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$dir = Join-Path $PSScriptRoot 'out/bench'
New-Item -ItemType Directory -Force $dir | Out-Null
& scala-cli compile sizeapp runtime --server=false
if ($LASTEXITCODE) { throw 'compile runtime failed' }
$scp = (& scala-cli compile sizeapp runtime --server=false --print-class-path | Select-Object -Last 1).Trim()
$fixtureJar = (Resolve-Path 'out/jars/fixture.jar').Path
Remove-Item -Recurse -Force out/bench-classes -ErrorAction SilentlyContinue
& javac -d out/bench-classes -cp "$scp;$fixtureJar" bench/Bench.java
if ($LASTEXITCODE) { throw 'javac failed' }
$cp = (Resolve-Path 'out/bench-classes').Path + ";$scp;$fixtureJar"

if (-not $NativeOnly) {
  & java -cp $cp bench.Bench | Tee-Object (Join-Path $dir 'hotspot-graal.txt')
& java -XX:-UseJVMCICompiler -cp $cp bench.Bench | Tee-Object (Join-Path $dir 'hotspot-c2.txt')
(1..$FirstRuns | ForEach-Object { & java -cp $cp bench.Bench first }) | Tee-Object (Join-Path $dir 'first-hotspot.txt')
}

Push-Location $dir
try {
  & native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -cp $cp bench.Bench -o bench 2>&1 | ForEach-Object { "$_" } | Set-Content build.txt
  if ($LASTEXITCODE) { Get-Content build.txt | Select-Object -Last 30; throw 'native-image failed' }
  & .\bench.exe | Tee-Object 'native.txt'
  (1..$FirstRuns | ForEach-Object { & .\bench.exe first }) | Tee-Object 'first-native.txt'
} finally { Pop-Location }
