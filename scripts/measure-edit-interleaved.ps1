# AP0-R prototype (docs/ap0r/prototype.md): the edit cycle of decision rule D, static and dynamic backend alternating
# in one sbt server, so that slow drifts of the machine affect both backends alike.
#
# One fresh server with a private, empty action cache (as scripts/measure-phase1.ps1). Then -Pairs + 1 pairs, the
# first discarded. Per pair and backend: switch the backend with `set`, build once with an edit of C0500 (not measured:
# the switch regenerates everything), then build once more with another edit, which is the measured edit cycle.
# Every edit adds a `val` with a random name, so every build is a state never built before. Reported per measured
# edit: sbt's "Total time" (sbt total), plain compilation, the generator task and the generator's own time, the second
# pass, the client wall time.
#
# Usage (PowerShell): scripts/measure-edit-interleaved.ps1 -Root <checkout> -Evidence <dir> [-Pairs 5] [-SbtHeap 3g]
param(
  [Parameter(Mandatory)][string]$Root,
  [Parameter(Mandatory)][string]$Evidence,
  [int]$Pairs = 5,
  [string]$SbtHeap = ''
)

$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path $Root).Path
Set-Location $Root
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Summary = Join-Path $Evidence 'summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary
$C0500Path = Join-Path $Root 'ap0/synthetic/src/main/scala/synth/p5/C0500.scala'
$C0500 = [IO.File]::ReadAllText($C0500Path).Replace("`r`n", "`n")
$Utf8 = [Text.UTF8Encoding]::new($false)

function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }

function Invoke-Sbt([string]$Log, [string]$Commands) {
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $out = @(& sbt --client $Commands 2>&1 | ForEach-Object { "$_" } |
    Where-Object { $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' -and $_.Trim() -ne '' -and $_ -notmatch '\[0J$' })
  $sw.Stop()
  ($out + "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s") | Set-Content -Encoding utf8 (Join-Path $Evidence "$Log.txt")
  $text = $out -join "`n"
  if ($text -match '\[error\] \(' -or $text -match 'failed to connect to server') { throw "sbt failed: $Log" }
  $tasks = @{}
  foreach ($m in [regex]::Matches($text, '(?m)^\[info\]\s+(\S[^:\r\n]*?)\s*:\s+(\d+) ms\s*$')) { $tasks[$m.Groups[1].Value] = [int]$m.Groups[2].Value }
  $total = [regex]::Match($text, 'Total time: (\d+) ms')
  $gen = [regex]::Match($text, 'reflectionGenerate\[com_anjunar_ap0_synthetic\]: [^\r\n]*generator-ms=(\d+)')
  return [pscustomobject]@{ Tasks = $tasks; Wall = [math]::Round($sw.Elapsed.TotalMilliseconds); Total = $(if ($total.Success) { [int]$total.Groups[1].Value } else { 0 }); Gen = $(if ($gen.Success) { [int]$gen.Groups[1].Value } else { 0 }) }
}

function Phase($r, [string]$Key) { $v = $r.Tasks["ap0Synthetic / $Key"]; if ($v) { $v } else { 0 } }

function Format-Series([double[]]$Values, [string]$Unit) {
  $s = $Values | Sort-Object
  $median = if ($s.Count % 2 -eq 1) { $s[[int][math]::Floor($s.Count / 2)] } else { ($s[$s.Count / 2 - 1] + $s[$s.Count / 2]) / 2 }
  '{0} {1} (range {2} to {3}; runs: {4})' -f [math]::Round($median, 2), $Unit, [math]::Round($s[0], 2), [math]::Round($s[-1], 2), (($Values | ForEach-Object { [math]::Round($_, 2) }) -join ', ')
}

function Edit([string]$Name) {
  [IO.File]::WriteAllText($C0500Path, $C0500.Replace("  var score: Double = 0.0`n", "  var score: Double = 0.0`n  val ${Name}: Int = 1`n"), $Utf8)
}

Add-Line "# measure-edit-interleaved.ps1, root $Root, $(Get-Date -Format s), git $(git -C $Root rev-parse --short HEAD), $Pairs pairs (+1 discarded)"
& sbt --client shutdown 2>&1 | Out-Null
$env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ("scala-ee-measure-edit-" + (Get-Date -Format 'yyyyMMddHHmmss'))
# The server's GC log, and optionally a larger heap (-SbtHeap 3g): with the default 1 GiB, the server of this build (more projects than in
# docs/phase1/abi2.md) slowed down by about a factor of two after a few builds (docs/ap0r/prototype.md 5.2).
# The GC log path is relative to the server's directory (-Xlog cannot take a drive letter's colon unquoted).
New-Item -ItemType Directory -Force (Join-Path $Root 'target') | Out-Null
Remove-Item -ErrorAction SilentlyContinue (Join-Path $Root 'target/sbt-server-gc.txt')
$env:SBT_OPTS = ('-Dsbt.task.timings=true -Dsbt.task.timings.threshold=50 -Xlog:gc:file=target/sbt-server-gc.txt' + $(if ($SbtHeap) { ' -Xmx' + $SbtHeap } else { '' }))
Remove-Item Env:\SCALA_EE_REFLECTION_BACKEND -ErrorAction SilentlyContinue
Remove-Item Env:\SCALA_EE_REFLECTION_EXTENSIONS -ErrorAction SilentlyContinue
Add-Line "sbt server restarted; private action cache $env:SBT_LOCAL_CACHE; SBT_OPTS $env:SBT_OPTS"
$cpu = (Get-CimInstance Win32_Processor | Measure-Object -Property LoadPercentage -Average).Average
Add-Line "machine load (start): CPU $cpu %"

$results = @{ static = @(); dynamic = @() }
try {
  Invoke-Sbt 'warmup' 'ap0Synthetic/compile' | Out-Null
  for ($p = 0; $p -le $Pairs; $p++) {
    foreach ($b in 'static', 'dynamic') {
      $setting = if ($b -eq 'dynamic') { 'Dynamic' } else { 'Static' }
      Edit ('s' + (Get-Random -Maximum 100000000))
      Invoke-Sbt "pair-$p-$b-switch" "set ThisBuild / reflectionBackend := ReflectionBackend.$setting; ap0Synthetic/compile" | Out-Null
      $name = 'e' + (Get-Random -Maximum 100000000)
      Edit $name
      $r = Invoke-Sbt "pair-$p-$b-edit" 'ap0Synthetic/compile'
      $plain = Phase $r 'Compile / compileIncremental'; $g = Phase $r 'Reflect / reflectionGenerate'; $s = Phase $r 'Reflect / compileIncremental'
      $label = if ($p -eq 0) { 'discarded' } else { "pair $p" }
      Add-Line ('{0,-9} {1,-7} edit (val {2,-10}) sbt total {3,6} ms; plain compile {4,5} ms, generator task {5,5} ms (generator {6,5} ms), second pass {7,5} ms; client wall {8} ms' -f $label, $b, $name, $r.Total, $plain, $g, $r.Gen, $s, $r.Wall)
      if ($p -gt 0) { $results[$b] += [pscustomobject]@{ Total = $r.Total; Plain = $plain; Gen = $g; Own = $r.Gen; Second = $s } }
    }
  }
}
finally {
  [IO.File]::WriteAllText($C0500Path, $C0500, $Utf8)
}
foreach ($b in 'static', 'dynamic') {
  Add-Line "EDIT $b sbt total:        $(Format-Series ($results[$b] | ForEach-Object { $_.Total }) 'ms')"
  Add-Line "EDIT $b plain compile:    $(Format-Series ($results[$b] | ForEach-Object { $_.Plain }) 'ms')"
  Add-Line "EDIT $b generator task:   $(Format-Series ($results[$b] | ForEach-Object { $_.Gen }) 'ms')"
  Add-Line "EDIT $b generator itself: $(Format-Series ($results[$b] | ForEach-Object { $_.Own }) 'ms')"
  Add-Line "EDIT $b second pass:      $(Format-Series ($results[$b] | ForEach-Object { $_.Second }) 'ms')"
}
$ratios = @(); for ($i = 0; $i -lt $results['static'].Count; $i++) { $ratios += $results['dynamic'][$i].Total / $results['static'][$i].Total }
Add-Line "EDIT dynamic / static sbt total, per pair: $(Format-Series $ratios 'x')"
$cpu = (Get-CimInstance Win32_Processor | Measure-Object -Property LoadPercentage -Average).Average
Add-Line "machine load (end): CPU $cpu %"
& sbt --client shutdown 2>&1 | Out-Null
$gc = Join-Path $Root 'target/sbt-server-gc.txt'
if (Test-Path $gc) {
  Copy-Item $gc (Join-Path $Evidence 'sbt-server-gc.txt')
  $pauses = @(Get-Content $gc | ForEach-Object { if ($_ -match '(\d+[.,]\d+)ms$') { [double]($Matches[1].Replace(',', '.')) } })
  Add-Line "sbt server GC: $($pauses.Count) collections, $([math]::Round(($pauses | Measure-Object -Sum).Sum)) ms in pauses (sbt-server-gc.txt)"
}
Add-Line "# done $(Get-Date -Format s)"
