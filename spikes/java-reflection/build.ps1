# Reproduces Part 1 and Part 2 of the AP0-R pre-study (docs/ap0r/prestudy.md).
#   .\build.ps1 generate   compile both fixture modules, run generator + verifier, package three JARs
#   .\build.ps1 jvm        compile runtime + conformance, run the conformance program on HotSpot -> out\jvm.txt
#   .\build.ps1 native     build the conformance image (exact reachability metadata) and run it -> out\native.txt
#   .\build.ps1 all        all three, then compare the result lines
param([ValidateSet('all', 'generate', 'jvm', 'native', 'compare')] [string]$Step = 'all')
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$out = Join-Path $PSScriptRoot 'out'
New-Item -ItemType Directory -Force $out | Out-Null

function Invoke-Checked([string]$what, [scriptblock]$block) {
  $global:LASTEXITCODE = 0
  & $block
  if ($LASTEXITCODE -ne 0) { throw "$what failed with exit code $LASTEXITCODE" }
}

function Invoke-Generator([string[]]$genArgs) {
  Invoke-Checked 'generator' { & scala-cli run generator --server=false -- @genArgs 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -match '^(generator|verifier)' -or $_ -match 'rror' } }
}

function Step-Generate {
  foreach ($d in 'fixture-classes', 'fixture2-classes', 'fixture-res', 'fixture2-res', 'dup-res', 'jars') { Remove-Item -Recurse -Force (Join-Path $out $d) -ErrorAction SilentlyContinue }
  Invoke-Checked 'compile fixture' { & scala-cli compile fixture --server=false -d out/fixture-classes }
  Invoke-Checked 'compile fixture2' { & scala-cli compile fixture2 --server=false -d out/fixture2-classes }
  Invoke-Generator @('fx-fixture', 'out/fixture-classes', 'out/fixture-res', 'out/report-fixture', 'verifier/Verify.java')
  Invoke-Generator @('fy-second', 'out/fixture2-classes', 'out/fixture2-res', 'out/report-fixture2', 'verifier/Verify.java')
  # Part 2, point 8: the same module id under a second index name, in fixture2.jar and in dup.jar
  $dup = 'META-INF/scala-ee-reflection-dupcheck/module.index'
  Invoke-Generator @('fy-second', 'out/fixture2-classes', 'out/fixture2-res', 'out/report-dup1', 'verifier/Verify.java', '--index', $dup, '--no-class-resources', '--no-registrations', '--json-dir', 'fy-second-dupcheck')
  Invoke-Generator @('fy-second', 'out/fixture2-classes', 'out/dup-res', 'out/report-dup2', 'verifier/Verify.java', '--index', $dup, '--no-class-resources', '--no-registrations', '--json-dir', 'fy-second-dup')
  New-Item -ItemType Directory -Force (Join-Path $out 'jars') | Out-Null
  Invoke-Checked 'jar fixture' { & jar --create --file out/jars/fixture.jar -C out/fixture-classes . -C out/fixture-res . }
  Invoke-Checked 'jar fixture2' { & jar --create --file out/jars/fixture2.jar -C out/fixture2-classes . -C out/fixture2-res . }
  Invoke-Checked 'jar dup' { & jar --create --file out/jars/dup.jar -C out/dup-res . }
}

$jarArgs = @('--jar', 'out/jars/fixture.jar', '--jar', 'out/jars/fixture2.jar', '--jar', 'out/jars/dup.jar')

function Step-Jvm {
  Invoke-Checked 'compile conformance' { & scala-cli compile conformance runtime --server=false @jarArgs }
  $cp = (& scala-cli compile conformance runtime --server=false @jarArgs --print-class-path | Select-Object -Last 1).Trim()
  Set-Content -Path (Join-Path $out 'cp.txt') -Value $cp -NoNewline
  & java -cp $cp conformance.Main | Set-Content -Path (Join-Path $out 'jvm.txt')
  "JVM: exit $LASTEXITCODE; " + (Get-Content (Join-Path $out 'jvm.txt') | Select-Object -Last 1)
}

function Step-Native {
  $cp = (Get-Content (Join-Path $out 'cp.txt') -Raw).Trim()
  $nat = Join-Path $out 'native'
  New-Item -ItemType Directory -Force $nat | Out-Null
  Push-Location $nat
  try {
    $t0 = Get-Date
    & native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -cp $cp conformance.Main -o conformance 2>&1 |
      ForEach-Object { "$_" } | Set-Content -Path (Join-Path $out 'native-build.txt')
    $exit = $LASTEXITCODE
    "native build: exit $exit, " + [int]((Get-Date) - $t0).TotalSeconds + " s"
    if ($exit -ne 0) { Get-Content (Join-Path $out 'native-build.txt') | Select-Object -Last 30; throw 'native-image failed' }
    & .\conformance.exe | Set-Content -Path (Join-Path $out 'native.txt')
    "native: exit $LASTEXITCODE; " + (Get-Content (Join-Path $out 'native.txt') | Select-Object -Last 1)
  } finally { Pop-Location }
}

function Step-Compare {
  $j = Get-Content (Join-Path $out 'jvm.txt') | Where-Object { $_ -notmatch '^#' }
  $n = Get-Content (Join-Path $out 'native.txt') | Where-Object { $_ -notmatch '^#' }
  $diff = Compare-Object $j $n -SyncWindow 0
  if ($diff) { 'result lines differ (<= JVM, => native):'; $diff | ForEach-Object { $_.SideIndicator + ' ' + $_.InputObject } } else { "result lines identical: $($j.Count) lines" }
}

switch ($Step) {
  'generate' { Step-Generate }
  'jvm' { Step-Jvm }
  'native' { Step-Native }
  'compare' { Step-Compare }
  'all' { Step-Generate; Step-Jvm; Step-Native; Step-Compare }
}
