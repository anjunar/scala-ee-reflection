# Measurements of the budgets of architecture document 14.4 for the synthetic module (docs/phase1/abi2.md, section 5).
# The same script measures ABI 1 (the AP0 layout) and ABI 2 (encoded specifications), with the method of AP0
# (docs/ap0/report.md, section 6):
#
#   * build phases from sbt's own task timings: plain compilation (Compile / compileIncremental), the generator
#     (Reflect / reflectionGenerate), the second pass (Reflect / compileIncremental);
#   * a private, empty action cache (SBT_LOCAL_CACHE) and a freshly started sbt server, so that nothing is restored
#     from an earlier build;
#   * every measured build reaches a state that was never built before: a clean build changes a comment in C0500 to a
#     random marker first, an edit adds a property with a random name;
#   * -Runs builds per number (default 5), reported as median and range;
#   * static volume of the generated code (lines, class files, TASTy) and the native measurements of measureNative
#     (three executables, five cold processes each).
#
# Usage, from PowerShell (the thin client does not work from Git Bash on this machine):
#   scripts/measure-phase1.ps1 -Tag abi2 [-Root <checkout>] [-Runs 5] [-Parts clean,edit,static,native,bench]
# -Root is the checkout to build (default: the one holding this script), so that a snapshot can be measured in its
# own worktree while work continues elsewhere. Evidence goes to docs/phase1/evidence/measure-<tag>/ of the checkout
# holding this script (-Evidence overrides it); file names end in .txt because .gitignore ignores *.log.
#
# AP0-R prototype (docs/ap0r/prototype.md): -Backend static|dynamic selects the execution backend through
# SCALA_EE_REFLECTION_BACKEND before the server starts (static, the default, measures exactly what it measured before).
# Every build line also records sbt's own "Total time" (the "sbt total" of docs/ap0r/decision-rule.md) and the
# generator's internal phases (extract, class-file check, write; dynamic backend). Further parts:
#   jars     sizes of the synthetic module's JAR and of the framework JARs a program needs at run time
#   rss      peak working set of the three native executables of the native part, five runs each
#   calls    warm cost per operation (ap0DynamicExtApp/benchRun: HotSpot Graal JIT, HotSpot C2, native image)
#   jmhjson  as jmh, with JMH's JSON result: median and range of the measurement iterations, allocation per operation
#   memory   heap and metaspace retained by the registry (ap0SyntheticDiff/memoryRun)
# The native part also reports the first invocation (synth.Main constructs C0500 and calls greet) on the cold JVM and
# in the native image.
param(
  [Parameter(Mandatory)][string]$Tag,
  [string]$Root = (Split-Path -Parent $PSScriptRoot),
  [int]$Runs = 5,
  [string[]]$Parts = @('clean', 'edit', 'static', 'native', 'bench'),
  [string]$Evidence = (Join-Path (Split-Path -Parent $PSScriptRoot) "docs/phase1/evidence/measure-$Tag"),
  [ValidateSet('static', 'dynamic')][string]$Backend = 'static',
  [string]$SbtJvmOptions = ''
)

$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path $Root).Path
Set-Location $Root
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Summary = Join-Path $Evidence 'summary.txt'
$Out = Join-Path $Root 'target/out/jvm/scala-3.9.0'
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
  $gen = @{}
  foreach ($k in 'generator-ms', 'extract-ms', 'check-ms', 'write-ms') {
    $g = [regex]::Match($text, "reflectionGenerate\[com_anjunar_ap0_synthetic\]: [^\r\n]*$k=(\d+)")
    $gen[$k] = if ($g.Success) { [int]$g.Groups[1].Value } else { 0 }
  }
  $decl = [regex]::Match($text, 'reflectionGenerate\[com_anjunar_ap0_synthetic\]: declared the output directories in (\d+) ms')
  $gen['declare-ms'] = if ($decl.Success) { [int]$decl.Groups[1].Value } else { 0 }
  return [pscustomobject]@{ Text = $text; Tasks = $tasks; Wall = [math]::Round($sw.Elapsed.TotalMilliseconds); Total = $(if ($total.Success) { [int]$total.Groups[1].Value } else { 0 }); Gen = $gen }
}

function Get-Phase($r, [string]$Key) { $v = $r.Tasks["ap0Synthetic / $Key"]; if ($v) { $v } else { 0 } }

function Format-Series([double[]]$Values, [string]$Unit) {
  if ($Values.Count -eq 0) { return 'n/a' }
  $s = $Values | Sort-Object
  $median = if ($s.Count % 2 -eq 1) { $s[[int][math]::Floor($s.Count / 2)] } else { ($s[$s.Count / 2 - 1] + $s[$s.Count / 2]) / 2 }
  '{0} {1} (range {2} to {3}; runs: {4})' -f [math]::Round($median, 2), $Unit, [math]::Round($s[0], 2), [math]::Round($s[-1], 2), (($Values | ForEach-Object { [math]::Round($_, 2) }) -join ', ')
}

function Save-Load([string]$Name) {
  $procs = Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^(java|native-image|scala|sbt|cl|link|javaw)' } |
    ForEach-Object { '{0,-16} {1,7} {2,8:N0} MB  {3}' -f $_.Name, $_.ProcessId, ($_.WorkingSetSize / 1MB), ($_.CommandLine -replace '\s+', ' ').Substring(0, [Math]::Min(160, ($_.CommandLine -replace '\s+', ' ').Length)) }
  $cpu = (Get-CimInstance Win32_Processor | Measure-Object -Property LoadPercentage -Average).Average
  (@("# machine load $Name, $(Get-Date -Format s): CPU load $cpu %") + $procs) | Set-Content -Encoding utf8 (Join-Path $Evidence "load-$Name.txt")
  Add-Line "machine load ($Name): CPU $cpu %, $($procs.Count) JVM/tool processes (see load-$Name.txt)"
}

Remove-Item -ErrorAction SilentlyContinue $Summary
Add-Line "# measure-phase1.ps1 -Tag $Tag, root $Root, $(Get-Date -Format s), $([Environment]::ProcessorCount) logical CPUs, $Runs runs per number"
Add-Line "# git: $(git -C $Root rev-parse --short HEAD) $(git -C $Root log -1 --format=%s)"

# A fresh server with a private, empty action cache and task timings.
& sbt --client shutdown 2>&1 | Out-Null
$env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ("scala-ee-measure-$Tag-" + (Get-Date -Format 'yyyyMMddHHmmss'))
$env:SBT_OPTS = ('-Dsbt.task.timings=true -Dsbt.task.timings.threshold=50 ' + $SbtJvmOptions).Trim()
$env:SCALA_EE_REFLECTION_BACKEND = $Backend
$env:SCALA_EE_REFLECTION_EXTENSIONS = 'false'
Add-Line "sbt server restarted; private action cache $env:SBT_LOCAL_CACHE; SBT_OPTS $env:SBT_OPTS; backend $Backend"
Save-Load 'start'

try {
  $warm = Invoke-Sbt 'warmup' 'compile; ap0Synthetic/compile; ap0SyntheticReach/compile'
  Add-Line "warm-up build: client wall $($warm.Wall) ms (not counted)"

  if ($Parts -contains 'clean') {
    $plain = @(); $gen = @(); $second = @(); $ratio = @(); $totals = @(); $genOwn = @(); $checks = @(); $declares = @()
    for ($r = 0; $r -le $Runs; $r++) {
      # A comment marker makes every clean build a state that was never built; the generated code does not change.
      $marker = Get-Random -Maximum 100000000
      [IO.File]::WriteAllText($C0500Path, $C0500 + "// marker $marker`n", $Utf8)
      Invoke-Sbt "clean-$r-clean" 'ap0Synthetic/clean' | Out-Null
      $b = Invoke-Sbt "clean-$r-build" 'ap0Synthetic/compile'
      $p = Get-Phase $b 'Compile / compileIncremental'; $g = Get-Phase $b 'Reflect / reflectionGenerate'; $s = Get-Phase $b 'Reflect / compileIncremental'
      $label = if ($r -eq 0) { 'cold (discarded)' } else { "run $r" }
      Add-Line ('clean build {0,-17} plain compile {1,6} ms, generator task {2,6} ms (generator {6} ms, of which class-file check {7} ms; declaring outputs {8} ms), second pass {3,6} ms, (generator + second pass) / plain = {4:N2}; sbt total {9} ms; client wall {5} ms' -f $label, $p, $g, $s, (($g + $s) / [math]::Max(1, $p)), $b.Wall, $b.Gen['generator-ms'], $b.Gen['check-ms'], $b.Gen['declare-ms'], $b.Total)
      if ($r -gt 0) { $plain += $p; $gen += $g; $second += $s; $ratio += (($g + $s) / [math]::Max(1, $p)); $totals += $b.Total; $genOwn += $b.Gen['generator-ms']; $checks += $b.Gen['check-ms']; $declares += $b.Gen['declare-ms'] }
    }
    Add-Line "CLEAN plain compile:            $(Format-Series $plain 'ms')"
    Add-Line "CLEAN generator task:           $(Format-Series $gen 'ms')"
    Add-Line "CLEAN generator itself:         $(Format-Series $genOwn 'ms')"
    Add-Line "CLEAN of which class-file check: $(Format-Series $checks 'ms')"
    Add-Line "CLEAN declaring outputs (sbt):  $(Format-Series $declares 'ms')"
    Add-Line "CLEAN second pass:              $(Format-Series $second 'ms')"
    Add-Line "CLEAN (generator + 2nd) / plain: $(Format-Series $ratio 'x')"
    Add-Line "CLEAN sbt total:                $(Format-Series $totals 'ms')"
  }

  if ($Parts -contains 'edit') {
    [IO.File]::WriteAllText($C0500Path, $C0500, $Utf8)
    Invoke-Sbt 'edit-base' 'ap0Synthetic/compile' | Out-Null
    $plain = @(); $gen = @(); $second = @(); $both = @(); $totals = @(); $walls = @(); $genOwn = @(); $checks = @()
    for ($r = 1; $r -le $Runs; $r++) {
      $name = 'p' + (Get-Random -Maximum 100000000)
      [IO.File]::WriteAllText($C0500Path, $C0500.Replace("  var score: Double = 0.0`n", "  var score: Double = 0.0`n  val ${name}: Int = 1`n"), $Utf8)
      $b = Invoke-Sbt "edit-$r" 'ap0Synthetic/compile'
      $p = Get-Phase $b 'Compile / compileIncremental'; $g = Get-Phase $b 'Reflect / reflectionGenerate'; $s = Get-Phase $b 'Reflect / compileIncremental'
      $written = ([regex]::Match($b.Text, 'reflectionGenerate\[\w+\]: classes=\d+ written=(\d+)')).Groups[1].Value
      $compiled = ([regex]::Matches($b.Text, '\[ap0Synthetic\] compiling (\d+) Scala sources? to [^ ]*[\\/](classes|reflect-classes)') | ForEach-Object { "$($_.Groups[2].Value): $($_.Groups[1].Value)" }) -join ', '
      Add-Line ('edit C0500 (add val {0,-10}) plain compile {1,5} ms, generator {2,5} ms (itself {7} ms, class-file check {8} ms), second pass {3,5} ms, generator + second pass {4,5} ms; sbt total {9} ms, client wall {10} ms; files written {5}; compiled {6}' -f $name, $p, $g, $s, ($g + $s), $written, $compiled, $b.Gen['generator-ms'], $b.Gen['check-ms'], $b.Total, $b.Wall)
      $plain += $p; $gen += $g; $second += $s; $both += ($g + $s); $totals += $b.Total; $walls += $b.Wall; $genOwn += $b.Gen['generator-ms']; $checks += $b.Gen['check-ms']
    }
    Add-Line "EDIT plain compile:             $(Format-Series $plain 'ms')"
    Add-Line "EDIT generator:                 $(Format-Series $gen 'ms')"
    Add-Line "EDIT generator itself:          $(Format-Series $genOwn 'ms')"
    Add-Line "EDIT of which class-file check: $(Format-Series $checks 'ms')"
    Add-Line "EDIT second pass:               $(Format-Series $second 'ms')"
    Add-Line "EDIT generator + second pass:   $(Format-Series $both 'ms')"
    Add-Line "EDIT sbt total:                 $(Format-Series $totals 'ms')"
    Add-Line "EDIT client wall:               $(Format-Series $walls 'ms')"
  }
}
finally {
  [IO.File]::WriteAllText($C0500Path, $C0500, $Utf8)
}

Invoke-Sbt 'restored' 'ap0Synthetic/compile; ap0SyntheticReach/compile' | Out-Null

if ($Parts -contains 'static') {
  $classes = [int]([regex]::Match((Get-Content -Raw (Join-Path $Evidence 'restored.txt')), 'reflectionGenerate\[\w+\]: classes=(\d+)').Groups[1].Value)
  if (-not $classes) { $classes = 1112 }
  $src = Get-ChildItem -Recurse -File (Join-Path $Out 'ap0-synthetic/src_managed/reflect') -Filter *.scala
  $lines = ($src | ForEach-Object { [IO.File]::ReadAllLines($_.FullName).Count } | Measure-Object -Sum).Sum
  $srcBytes = ($src | Measure-Object -Property Length -Sum).Sum
  $cls = Get-ChildItem -Recurse -File (Join-Path $Out 'ap0-synthetic/reflect-classes') -Filter *.class
  $tasty = Get-ChildItem -Recurse -File (Join-Path $Out 'ap0-synthetic/reflect-classes') -Filter *.tasty
  $appCls = Get-ChildItem -Recurse -File (Join-Path $Out 'ap0-synthetic/classes') -Filter *.class
  $appSrc = Get-ChildItem -Recurse -File (Join-Path $Root 'ap0/synthetic/src/main/scala') -Filter *.scala
  $appLines = ($appSrc | ForEach-Object { [IO.File]::ReadAllLines($_.FullName).Count } | Measure-Object -Sum).Sum
  $module = $src | Where-Object { $_.FullName -match 'generated' }
  $moduleLines = ($module | ForEach-Object { [IO.File]::ReadAllLines($_.FullName).Count } | Measure-Object -Sum).Sum
  $moduleCls = $cls | Where-Object { $_.FullName -match 'generated' }
  $c0501 = Get-ChildItem -Recurse -File (Join-Path $Out 'ap0-synthetic') -Filter 'C0501$$Reflection*'
  Add-Line "STATIC described classes: $classes"
  Add-Line "STATIC application: $($appSrc.Count) source files, $appLines lines; $($appCls.Count) class files, $(($appCls | Measure-Object Length -Sum).Sum) bytes"
  Add-Line "STATIC generated sources: $($src.Count) files, $lines lines, $srcBytes bytes; per class $([math]::Round($lines / $classes, 1)) lines, $([math]::Round($srcBytes / $classes)) bytes (module file: $moduleLines lines)"
  Add-Line "STATIC generated class files: $($cls.Count) files, $(($cls | Measure-Object Length -Sum).Sum) bytes; per class $([math]::Round((($cls | Measure-Object Length -Sum).Sum) / $classes)) bytes (module class files: $(($moduleCls | Measure-Object Length -Sum).Sum) bytes)"
  Add-Line "STATIC generated TASTy: $($tasty.Count) files, $(($tasty | Measure-Object Length -Sum).Sum) bytes; per class $([math]::Round((($tasty | Measure-Object Length -Sum).Sum) / $classes)) bytes"
  foreach ($f in $c0501) { Add-Line "STATIC C0501: $($f.Name) $(if ($f.Extension -eq '.scala') { "$([IO.File]::ReadAllLines($f.FullName).Count) lines, " })$($f.Length) bytes" }
}

if ($Parts -contains 'native') {
  Save-Load 'before-native'
  Invoke-Sbt 'native' 'ap0Synthetic/measureNative' | Out-Null
  Get-Content (Join-Path $Out 'ap0-synthetic/ap0/measure/synthetic-measurements.txt') | ForEach-Object { Add-Line "NATIVE $_" }
  foreach ($n in 'synthetic-with-metadata', 'synthetic-without-metadata', 'synthetic-reachable-without-metadata') {
    $log = Join-Path $Out "ap0-synthetic/ap0/measure/$n.native-image-build.log"
    if (Test-Path $log) { Copy-Item $log (Join-Path $Evidence "native-image-$n.txt") }
  }
}

if ($Parts -contains 'bench') {
  Invoke-Sbt 'bench' 'ap0Synthetic/Reflect/reflectionBench' | Out-Null
  Get-Content (Join-Path $Out 'ap0-synthetic/reflect-bench/reflect/bench.txt') | ForEach-Object { Add-Line "BENCH $_" }
}

# ---- AP0-R prototype parts -------------------------------------------------------------------------------------------

if ($Parts -contains 'static') {
  $res = @(Get-ChildItem -Recurse -File -ErrorAction SilentlyContinue (Join-Path $Out 'ap0-synthetic/resource_managed/reflect'))
  $resBytes = ($res | Measure-Object -Property Length -Sum).Sum
  Add-Line "STATIC generated resources: $($res.Count) files, $resBytes bytes"
}

if ($Parts -contains 'jars') {
  Invoke-Sbt 'jars' 'ap0Synthetic/packageBin; reflectionApi/packageBin; reflectionRuntime/packageBin; reflectionBackendDynamic/packageBin' | Out-Null
  foreach ($n in 'ap0-synthetic', 'reflection-api', 'reflection-runtime', 'reflection-backend-dynamic') {
    $j = Join-Path $Out "$n/${n}_3-0.1.0-SNAPSHOT.jar"
    if (Test-Path $j) {
      $entries = [IO.Compression.ZipFile]::OpenRead($j)
      try { $count = $entries.Entries.Count; $uncompressed = ($entries.Entries | Measure-Object -Property Length -Sum).Sum } finally { $entries.Dispose() }
      Add-Line "JAR $n`: $((Get-Item $j).Length) bytes, $count entries, $uncompressed bytes uncompressed"
    }
  }
}

if ($Parts -contains 'rss') {
  Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class ScalaEePsapi {
  [StructLayout(LayoutKind.Sequential)]
  public struct Counters { public uint cb; public uint PageFaultCount; public UIntPtr PeakWorkingSetSize; public UIntPtr WorkingSetSize;
    public UIntPtr QuotaPeakPagedPoolUsage; public UIntPtr QuotaPagedPoolUsage; public UIntPtr QuotaPeakNonPagedPoolUsage;
    public UIntPtr QuotaNonPagedPoolUsage; public UIntPtr PagefileUsage; public UIntPtr PeakPagefileUsage; }
  [DllImport("psapi.dll", SetLastError = true)]
  static extern bool GetProcessMemoryInfo(IntPtr process, out Counters counters, uint size);
  public static long PeakWorkingSet(IntPtr process) {
    Counters c; c.cb = (uint)Marshal.SizeOf(typeof(Counters));
    return GetProcessMemoryInfo(process, out c, c.cb) ? (long)c.PeakWorkingSetSize.ToUInt64() : -1;
  }
}
'@ -ErrorAction SilentlyContinue
  foreach ($n in 'synthetic-with-metadata', 'synthetic-without-metadata', 'synthetic-reachable-without-metadata') {
    $exe = Join-Path $Out "ap0-synthetic/ap0/measure/$n.exe"
    if (Test-Path $exe) {
      $peaks = @()
      for ($i = 1; $i -le $Runs; $i++) {
        $p = Start-Process -FilePath $exe -PassThru -NoNewWindow -RedirectStandardOutput (Join-Path $Evidence "rss-$n-$i-stdout.txt") -RedirectStandardError (Join-Path $Evidence "rss-$n-$i-stderr.txt")
        $h = $p.Handle  # keeps the process object, and its counters, alive after exit
        $p.WaitForExit()
        $peaks += [math]::Round([ScalaEePsapi]::PeakWorkingSet($h) / 1MB, 2)
      }
      Add-Line "RSS $n (peak working set): $(Format-Series $peaks 'MiB')"
    }
  }
}

if ($Parts -contains 'calls') {
  Save-Load 'before-calls'
  Invoke-Sbt 'calls' 'ap0DynamicExtApp/benchRun' | Out-Null
  Copy-Item (Join-Path $Out 'ap0-dynamic-ext-app/ap0/bench/bench.txt') (Join-Path $Evidence 'calls-bench.txt')
  Get-Content (Join-Path $Out 'ap0-dynamic-ext-app/ap0/bench/bench.txt') | Where-Object { $_ -notmatch '^#' -and $_.Trim() -ne '' } | ForEach-Object { Add-Line "CALLS $_" }
}

if ($Parts -contains 'jmh') {
  # JMH on HotSpot (sbt-jmh), Graal JIT (the default of Oracle GraalVM) and C2, with the GC profiler.
  foreach ($jit in @(@('graal', ''), @('c2', ' -jvmArgsAppend -XX:-UseJVMCICompiler'))) {
    $file = (Join-Path $Evidence "jmh-$($jit[0]).txt").Replace('\', '/')
    Save-Load "before-jmh-$($jit[0])"
    Invoke-Sbt "jmh-$($jit[0])-run" "ap0Jmh/Jmh/run -prof gc -rf text -rff $file$($jit[1])" | Out-Null
    Get-Content $file | Where-Object { $_ -match 'avgt' -and $_ -notmatch 'gc\.(count|time|alloc\.rate )' } | ForEach-Object { Add-Line "JMH $($jit[0]) $_" }
  }
}

if ($Parts -contains 'jmhjson') {
  # As 'jmh', with JMH's JSON result (docs/phase1/spi-finalisation.md, milestone 6): per benchmark the median and the
  # range of the five measurement iterations (the method of docs/phase1/abi2.md 6), and the median allocation per
  # operation (gc.alloc.rate.norm).
  foreach ($jit in @(@('graal', ''), @('c2', ' -jvmArgsAppend -XX:-UseJVMCICompiler'))) {
    $file = (Join-Path $Evidence "jmh-$($jit[0]).json.txt").Replace('\', '/')
    Save-Load "before-jmh-$($jit[0])"
    Invoke-Sbt "jmh-$($jit[0])-run" "ap0Jmh/Jmh/run -prof gc -rf json -rff $file$($jit[1])" | Out-Null
    foreach ($r in (Get-Content -Raw $file | ConvertFrom-Json)) {
      $scores = @($r.primaryMetric.rawData | ForEach-Object { $_ } | ForEach-Object { [double]$_ }) | Sort-Object
      $allocMetric = $r.secondaryMetrics.PSObject.Properties | Where-Object { $_.Name -like '*gc.alloc.rate.norm' } | Select-Object -First 1
      $allocs = if ($allocMetric) { @($allocMetric.Value.rawData | ForEach-Object { $_ } | ForEach-Object { [double]$_ }) | Sort-Object } else { @() }
      $alloc = if ($allocs.Count -gt 0) { '{0:N1}' -f $allocs[[int][math]::Floor($allocs.Count / 2)] } else { 'n/a' }
      $name = $r.benchmark.Substring($r.benchmark.LastIndexOf('.') + 1)
      Add-Line ('JMH {0} {1,-22} median {2,8:N2} ns/op (range {3:N2} to {4:N2}, {5} iterations); {6} B/op' -f $jit[0], $name, $scores[[int][math]::Floor($scores.Count / 2)], $scores[0], $scores[-1], $scores.Count, $alloc)
    }
  }
}

if ($Parts -contains 'memory') {
  Invoke-Sbt 'memory' 'ap0SyntheticDiff/memoryRun' | Out-Null
  Get-Content (Join-Path $Out 'ap0-synthetic-diff/ap0/memory/memory.txt') | ForEach-Object { Add-Line "MEMORY $_" }
}
Save-Load 'end'
Add-Line "# done $(Get-Date -Format s)"
