# AP0 measurements of architecture document 17.5, for the fixture (ap0-domain + ap0-app) and the synthetic module
# (ap0-synthetic: 1,000 generated classes, 100 companion objects, 3 supertypes, the edge cases and a main).
#
#   * build phases from sbt's own task timings (the server must run with -Dsbt.task.timings=true, see below):
#     plain compile (Compile / compileIncremental), generator (Reflect / reflectionGenerate), second pass
#     (Reflect / compileIncremental) for a clean build, a no-op build and an incremental edit of one class;
#   * generator time cold and warm (task reflectionBench: forked JVM, new class loader, cached class loader);
#   * native build time and executable size with and without metadata, time to first descriptor on the JVM and in the
#     native image (task measureNative).
#
# Start the server first, from PowerShell in the project root:
#   sbt --client shutdown
#   $env:SBT_OPTS = "-Dsbt.task.timings=true -Dsbt.task.timings.threshold=100"
#   $env:SBT_LOCAL_CACHE = <an empty directory>     # optional: no hits from earlier builds
#   sbt --client compile
# Then: scripts/measure.ps1 [-Repeat 3] [-Parts fixture,synthetic,bench,native] [-Tag -heap4g].
# Output: docs/phase1/evidence/measure<tag>-*.log, measure<tag>-summary.txt (docs/ap0/evidence is read-only).
# Superseded for phase 1 by scripts/measure-phase1.ps1, which follows the same method with more runs.
param([int]$Repeat = 3, [string[]]$Parts = @('fixture', 'synthetic', 'bench', 'native'), [string]$Tag = '')

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root
$Ev = Join-Path $Root 'docs/phase1/evidence'
New-Item -ItemType Directory -Force $Ev | Out-Null
$Summary = Join-Path $Ev "measure$Tag-summary.txt"
$Out = Join-Path $Root 'target/out/jvm/scala-3.9.0'

function Invoke-Timed([string]$Log, [string]$Commands) {
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $out = & sbt --client $Commands 2>&1 | ForEach-Object { "$_" } |
    Where-Object { $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' -and $_.Trim() -ne '' -and $_ -notmatch '\[0J$' }
  $sw.Stop()
  $text = ($out -join "`n")
  ($out + "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s") | Set-Content -Encoding utf8 (Join-Path $Ev "measure$Tag-$Log.log")
  if ($text -match '\[error\] \(') { throw "sbt failed: $Log" }
  $tasks = [ordered]@{}
  foreach ($m in [regex]::Matches($text, '(?m)^\[info\]\s+(\S[^:\r\n]*?)\s*:\s+(\d+) ms\s*$')) { $tasks[$m.Groups[1].Value] = [int]$m.Groups[2].Value }
  $total = ([regex]::Matches($text, 'Total time: (\d+) ms') | ForEach-Object { [int]$_.Groups[1].Value } | Measure-Object -Sum).Sum
  $gen = ([regex]::Matches($text, 'reflectionGenerate\[(\w+)\]: classes=(\d+) written=(\d+)') |
    ForEach-Object { "$($_.Groups[1].Value): $($_.Groups[2].Value) classes, $($_.Groups[3].Value) files written" }) -join '; '
  $comp = ([regex]::Matches($text, '\[(\w+)\] compiling (\d+) Scala sources? to [^ ]*[\\/](classes|reflect-classes)') |
    ForEach-Object { "$($_.Groups[1].Value)/$($_.Groups[3].Value): $($_.Groups[2].Value)" }) -join ', '
  return [pscustomobject]@{ Wall = [math]::Round($sw.Elapsed.TotalMilliseconds); Total = $total; Tasks = $tasks; Gen = $gen; Compiled = $comp }
}

function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }

# One line per step: sbt's total, the three phases per project, what was generated and compiled.
function Format-Step([string]$Name, $r, [string[]]$Projects) {
  $phases = foreach ($p in $Projects) {
    $c = $r.Tasks["$p / Compile / compileIncremental"]; $g = $r.Tasks["$p / Reflect / reflectionGenerate"]; $s = $r.Tasks["$p / Reflect / compileIncremental"]
    '{0}: compile {1}, generate {2}, Reflect compile {3}' -f $p, ($(if ($c) { "$c ms" } else { '-' })), ($(if ($g) { "$g ms" } else { '-' })), ($(if ($s) { "$s ms" } else { '-' }))
  }
  '{0,-40} sbt total {1,6} ms, client wall {2,6} ms | {3} | generated: {4} | compiled: {5}' -f $Name, $r.Total, $r.Wall, ($phases -join '; '), ($(if ($r.Gen) { $r.Gen } else { 'nothing' })), ($(if ($r.Compiled) { $r.Compiled } else { 'nothing' }))
}

Remove-Item -ErrorAction SilentlyContinue $Summary
Add-Line "# measure.ps1 $Tag ($($Parts -join ',')), $(Get-Date -Format s), $([Environment]::ProcessorCount) logical CPUs; phase times are sbt task timings (tasks under 100 ms are not listed by sbt: '-')"

Invoke-Timed 'warmup' 'compile; ap0Synthetic/compile' | Out-Null

$UserPath = Join-Path $Root 'ap0/domain/src/main/scala/com/acme/domain/User.scala'
$Fixture = [IO.File]::ReadAllText($UserPath)
$C0500Path = Join-Path $Root 'ap0/synthetic/src/main/scala/synth/p5/C0500.scala'
$C0500 = [IO.File]::ReadAllText($C0500Path)
$Utf8 = [Text.UTF8Encoding]::new($false)
$FixtureProjects = 'ap0Domain', 'ap0App'
$SynthProjects = , 'ap0Synthetic'

try {
  for ($r = 1; $r -le $Repeat -and ($Parts -contains 'fixture'); $r++) {
    Add-Line "## fixture, run $r (ap0-domain: 4 classes, ap0-app: 2 classes)"
    Invoke-Timed "fixture-$r-clean" 'ap0Domain/clean; ap0App/clean' | Out-Null
    Add-Line (Format-Step 'clean build (compile after clean)' (Invoke-Timed "fixture-$r-build" 'compile') $FixtureProjects)
    Add-Line (Format-Step 'no-op compile' (Invoke-Timed "fixture-$r-noop" 'compile') $FixtureProjects)
    $marker = 'p' + (Get-Random -Maximum 1000000)
    [IO.File]::WriteAllText($UserPath, $Fixture + "  val ${marker}: Int = 1`n", $Utf8)
    Add-Line (Format-Step "edit User (add val $marker), compile" (Invoke-Timed "fixture-$r-edit" 'compile') $FixtureProjects)
    [IO.File]::WriteAllText($UserPath, $Fixture, $Utf8)
    Add-Line (Format-Step 'revert the edit, compile' (Invoke-Timed "fixture-$r-revert" 'compile') $FixtureProjects)
  }
  for ($r = 1; $r -le $Repeat -and ($Parts -contains 'synthetic'); $r++) {
    Add-Line "## synthetic, run $r (1,005 sources; 1,112 described classes)"
    Invoke-Timed "synthetic-$r-clean" 'ap0Synthetic/clean' | Out-Null
    Add-Line (Format-Step 'clean build (compile after clean)' (Invoke-Timed "synthetic-$r-build" 'ap0Synthetic/compile') $SynthProjects)
    Add-Line (Format-Step 'no-op compile' (Invoke-Timed "synthetic-$r-noop" 'ap0Synthetic/compile') $SynthProjects)
    $marker = 'p' + (Get-Random -Maximum 1000000)
    [IO.File]::WriteAllText($C0500Path, $C0500.Replace("  var score: Double = 0.0`n", "  var score: Double = 0.0`n  val ${marker}: Int = 1`n"), $Utf8)
    Add-Line (Format-Step "edit C0500 (add val $marker), compile" (Invoke-Timed "synthetic-$r-edit" 'ap0Synthetic/compile') $SynthProjects)
    [IO.File]::WriteAllText($C0500Path, $C0500, $Utf8)
    Add-Line (Format-Step 'revert the edit, compile' (Invoke-Timed "synthetic-$r-revert" 'ap0Synthetic/compile') $SynthProjects)
  }
}
finally {
  [IO.File]::WriteAllText($UserPath, $Fixture, $Utf8)
  [IO.File]::WriteAllText($C0500Path, $C0500, $Utf8)
}

if ($Parts -contains 'bench') {
Add-Line '## generator time, cold and warm (reflectionBench)'
Invoke-Timed 'bench' 'ap0Domain/Reflect/reflectionBench; ap0App/Reflect/reflectionBench; ap0Synthetic/Reflect/reflectionBench' | Out-Null
foreach ($p in 'ap0-domain', 'ap0-app', 'ap0-synthetic') {
  Get-Content (Join-Path $Out "$p/reflect-bench/reflect/bench.txt") | ForEach-Object { Add-Line "$p  $_" }
}
}

if ($Parts -contains 'native') {
  Add-Line '## native image and time to first descriptor (measureNative)'
  Invoke-Timed 'native' 'ap0Native/measureNative; ap0Synthetic/measureNative' | Out-Null
  foreach ($f in "$Out/ap0-native/ap0/measure/fixture-measurements.txt", "$Out/ap0-synthetic/ap0/measure/synthetic-measurements.txt") {
    Get-Content $f | ForEach-Object { Add-Line $_ }
  }
}
Invoke-Timed 'final' 'compile; ap0Synthetic/compile' | Out-Null
