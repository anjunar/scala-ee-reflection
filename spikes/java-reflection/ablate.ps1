# Registration ablation of the AP0-R pre-study (docs/ap0r/prestudy.md, Part 2 points 8 and 9).
# Needs `.\build.ps1 generate` and `.\build.ps1 jvm` first (out\cp.txt, out\jars\*.jar).
#   full        the generated metadata as the conformance image uses it
#   noMembers   proxy shapes and types, but no method registrations of the fx.px traits and classes
#   noShapes    method registrations, but no proxy shape entries
#   cpReversed  the full conformance program with fixture2.jar ahead of fixture.jar on the class path (point 8 ordering)
param([string[]]$Variants = @('full', 'noMembers', 'noShapes', 'cpReversed'))
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$out = Join-Path $PSScriptRoot 'out'
$cp = (Get-Content (Join-Path $out 'cp.txt') -Raw).Trim()
$fixtureJar = (Resolve-Path 'out/jars/fixture.jar').Path
$fixture2Jar = (Resolve-Path 'out/jars/fixture2.jar').Path
$flags = @{ full = @(); noMembers = @('--omit-members-of', 'fx.px.'); noShapes = @('--no-proxy-shapes') }
foreach ($v in $Variants) {
  $dir = Join-Path $out "ablate/$v"
  Remove-Item -Recurse -Force $dir -ErrorAction SilentlyContinue
  New-Item -ItemType Directory -Force $dir | Out-Null
  if ($v -eq 'cpReversed') {
    $entries = $cp -split ';' | Where-Object { $_ -ne $fixtureJar -and $_ -ne $fixture2Jar }
    $vcp = (@($fixture2Jar, $fixtureJar) + $entries) -join ';'
    $main = 'conformance.Main'
  } else {
    $genArgs = @('fx-fixture', 'out/fixture-classes', "out/ablate/$v/res", "out/ablate/$v/report", 'verifier/Verify.java') + $flags[$v]
    & scala-cli run generator --server=false -- @genArgs 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -match '^generator' }
    & jar --create --file "$dir/fixture.jar" -C out/fixture-classes . -C "out/ablate/$v/res" .
    $vcp = $cp.Replace($fixtureJar, (Join-Path $dir 'fixture.jar'))
    $main = 'conformance.ProxyMain'
    & java -cp $vcp $main | Set-Content (Join-Path $dir 'jvm.txt')
  }
  Push-Location $dir
  try {
    $t0 = Get-Date
    & native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -cp $vcp $main -o image 2>&1 | ForEach-Object { "$_" } | Set-Content build.txt
    "$v`: native build exit $LASTEXITCODE, " + [int]((Get-Date) - $t0).TotalSeconds + ' s'
    & .\image.exe | Set-Content native.txt
  } finally { Pop-Location }
}
