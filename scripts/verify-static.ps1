# Every static check of the build in one sbt server, with the result files collected for comparison
# (docs/phase1/annotations-and-private-access.md; replaces scripts/differential-ap0r.ps1 of the AP0-R prototype, whose
# dynamic backend ADR-026 removed).
#
#   1. unit tests (codec, registry assembly, descriptor layer), the golden test, the forbidden-API scans (framework,
#      fixture and synthetic generated classes), the size-limit check of a class with 1,000 members;
#   2. the conformance main on the JVM and in a native image (result lines compared), the agent trace;
#   3. the registry dumps of the fixture (JVM and native image) and of the synthetic module (JVM and native image), the
#      calls over every member of the synthetic module (JVM and native image), the no-module check;
#   4. the extension corpus (JVM and native image);
#   5. with -Extra, further `sbt` tasks whose JVM and native result files are collected (the conformance suites of
#      milestones 2 and 3).
#
# Every result file is copied into -Evidence under a fixed name, and summary.txt lists each with its line count and
# SHA-256, plus the sizes of the native executables. `-Compare <dir>` compares the result files with those of an
# earlier run (for example of a snapshot of master), file by file.
#
# -Root is the checkout to verify (default: the one holding this script), so that a detached snapshot can be checked
# while work continues in the main checkout. Project names that differ between checkouts can be passed in.
#
# Usage (PowerShell; the thin client does not work from Git Bash on this machine):
#   scripts/verify-static.ps1 -Evidence <dir> [-Root <checkout>] [-FreshCache] [-Skip native] [-Compare <dir>] [-Batch]
#
# -Batch (phase 6, docs/phase6/platforms.md, work item 7): every step is one sbt process (`sbt --server -batch`, through
# scripts/SbtClient.ps1, as the scenario scripts and CI do) instead of a call of the thin client to one server. Slower,
# because every step loads the build, but it works where the thin client does not start its server.
param(
  [Parameter(Mandatory)][string]$Evidence,
  [string]$Root = (Split-Path -Parent $PSScriptRoot),
  [switch]$FreshCache,
  [string[]]$Skip = @(),
  [string]$Compare = '',
  [string]$ExtProject = 'ap0ExtApp',
  [string]$ExtTarget = 'ap0-ext-app',
  [string[]]$Extra = @(),
  [switch]$KeepServer,
  [switch]$Batch,
  # The Scala version of the build (phase 1b, milestone 4): passed to the sbt server it starts as SCALA_EE_SCALA_VERSION,
  # which the build reads (project/ReflectionBuild.scala); it names the output directory. A server that is already
  # running keeps its version: use -FreshCache, or a checkout of its own, to change it.
  [string]$ScalaVersion = $(if ($env:SCALA_EE_SCALA_VERSION) { $env:SCALA_EE_SCALA_VERSION } else { '3.9.0' })
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Root = (Resolve-Path $Root).Path
Set-Location $Root
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Evidence = (Resolve-Path $Evidence).Path
# Phase 6a (docs/phase6/proxies-index.md, 11.3 issue 9) and 6b: the variables this script sets for the sbt server it
# starts are restored when it ends, also on a terminating error, so that a later build from the calling process does not
# run with them (before, a corpus run after `-ScalaVersion 3.10.1` built with 3.10.1, and a later build used the private
# action cache of this run).
$SavedEnv = @{}
foreach ($name in 'SCALA_EE_SCALA_VERSION', 'SBT_OPTS', 'LLVM_BIN', 'SBT_LOCAL_CACHE') {
  $SavedEnv[$name] = [Environment]::GetEnvironmentVariable($name)
}
function Restore-CallerEnvironment {
  foreach ($name in $SavedEnv.Keys) { [Environment]::SetEnvironmentVariable($name, $SavedEnv[$name]) }
}
trap { Restore-CallerEnvironment; break }
$env:SCALA_EE_SCALA_VERSION = $ScalaVersion
# The heap of the CI jobs that run these steps (docs/phase6/platforms.md): with sbt's default heap the Scala Native
# links of the step scala-native ran out of memory. Applies to an sbt server this script starts; SBT_OPTS wins if set.
if (-not $env:SBT_OPTS) { $env:SBT_OPTS = '-Xmx6g -Xss4M' }
$Out =Join-Path $Root "target/out/jvm/scala-$ScalaVersion"
$Summary = Join-Path $Evidence 'summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary

function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }

function Invoke-Sbt([string]$Log, [string]$Commands) {
  $sw = [Diagnostics.Stopwatch]::StartNew()
  if ($Batch) {
    # Invoke-SbtCommands writes the log, with the exit code; Set-Location $Root above makes it run in the checkout.
    $logFile = Join-Path $Evidence "log-$Log.txt"
    $out = @(Invoke-SbtCommands -Batch -NoThrow -TimeoutMinutes 120 -Commands $Commands -LogFile $logFile)
    $sw.Stop()
    $exitOk = @(Get-Content $logFile | Where-Object { $_ -match 'exit code: 0$' }).Count -gt 0
  } else {
    $out = @(& sbt --client $Commands 2>&1 | ForEach-Object { "$_" } |
      Where-Object { $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' -and $_.Trim() -ne '' -and $_ -notmatch '\[0J$' })
    $sw.Stop()
    ($out + "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s") | Set-Content -Encoding utf8 (Join-Path $Evidence "log-$Log.txt")
    $exitOk = $true
  }
  $text = $out -join "`n"
  $ok = $exitOk -and -not ($text -match '\[error\] \(' -or $text -match 'failed to connect to server' -or $text -match '\[error\] Total time')
  Add-Line ("STEP {0,-14} {1} in {2} s: {3}" -f $Log, $(if ($ok) { 'ok    ' } else { 'FAILED' }), [math]::Round($sw.Elapsed.TotalSeconds), $Commands)
  if (-not $ok) { $script:Failures += $Log }
  return $text
}

function Copy-Result([string]$From, [string]$To) {
  $src = Join-Path $Out $From
  if (Test-Path $src) { Copy-Item $src (Join-Path $Evidence $To) } else { Add-Line "missing: $From" }
}

$script:Failures = @()
Add-Line "# verify-static.ps1, $(Get-Date -Format s), root $Root"
Add-Line "# git $(git -C $Root rev-parse --short HEAD) $(git -C $Root log -1 --format=%s)"
Add-Line "# Scala $ScalaVersion (SCALA_EE_SCALA_VERSION for an sbt server this script starts)"
Add-Line "# SBT_OPTS $env:SBT_OPTS"

# Scala Native needs clang: LLVM_BIN for a shell started before LLVM was installed (docs/platforms/spike.md, 2). Set
# before an sbt server is started below, which keeps the environment it was started with (phase 5, 6).
if (-not $env:LLVM_BIN -and (Test-Path 'C:/Program Files/LLVM/bin/clang.exe')) { $env:LLVM_BIN = 'C:/Program Files/LLVM/bin' }

if ($FreshCache) {
  if (-not $Batch) { & sbt --client shutdown 2>&1 | Out-Null }
  $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-verify-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  Add-Line "# sbt server started with a private, empty action cache: $env:SBT_LOCAL_CACHE"
}

try {
  # ---- 1. Build-level checks -------------------------------------------------------------------------------------------
  # Phase 3: the generator's own unit tests (manifest, globs, archive, module list), where the checkout has them.
  $compilerTests = if (Test-Path (Join-Path $Root 'scala-ee-reflection-compiler/src/test')) { '; scalaEeReflectionCompiler/test' } else { '' }
  # 6c (docs/phase6/freeze.md, work item 5): the test kit's own suite, where the checkout has the module.
  $testkitTests = if (Test-Path (Join-Path $Root 'scala-ee-reflection-testkit/src/test')) { '; scalaEeReflectionTestkit/test' } else { '' }
  $t = Invoke-Sbt 'unit' "scalaEeReflectionApi/test; scalaEeReflectionRuntime/test$compilerTests$testkitTests"
  Add-Line ("UNIT test summaries: {0}" -f (([regex]::Matches($t, 'passed: total (\d+), failed (\d+)') | ForEach-Object { $_.Groups[1].Value + '/' + $_.Groups[2].Value + ' failed' }) -join ', '))
  Invoke-Sbt 'golden' 'ap0GoldenTest' | Out-Null
  Copy-Result 'scala-ee-reflection/ap0/golden/golden-test.txt' 'golden-test.txt'
  Invoke-Sbt 'scan' 'forbiddenApiCheck; ap0Synthetic/forbiddenApiCheck' | Out-Null
  Copy-Result 'scala-ee-reflection/ap0/forbidden-api-scan.txt' 'forbidden-api-scan.txt'
  Copy-Result 'ap0-synthetic/ap0/forbidden-api-scan.txt' 'forbidden-api-scan-synthetic.txt'
  # Phase 6 (docs/phase6/platforms.md, work item 5): collection types on the runtime path against the pinned list (R7, 14.4).
  if (Test-Path (Join-Path $Root 'project/collection-usage.txt')) {
    Invoke-Sbt 'collections' 'collectionUsageCheck' | Out-Null
    Copy-Result 'scala-ee-reflection/ap0/collection-usage.txt' 'collection-usage.txt'
  }
  Invoke-Sbt 'large' 'ap0LargeClass/largeCheck' | Out-Null
  Copy-Result 'ap0-large-class/ap0/large/large-class.txt' 'large-class.txt'

  # ---- 2. Conformance ------------------------------------------------------------------------------------------------
  Invoke-Sbt 'agent' 'ap0Native/agentTrace' | Out-Null
  Copy-Result 'ap0-native/ap0/agent/recorded/reachability-metadata.json' 'agent-reachability-metadata.json.txt'
  if ($Skip -notcontains 'native') {
    # One task graph, so that the conformance executable is built once for both tasks.
    Invoke-Sbt 'conformance' 'all ap0Native/nativeCompare ap0Native/registryDump' | Out-Null
    Copy-Result 'ap0-native/ap0/jvm-stdout.txt' 'conformance-jvm.txt'
    Copy-Result 'ap0-native/ap0/native-stdout.txt' 'conformance-native.txt'
    Copy-Result 'ap0-native/ap0/compare.txt' 'conformance-compare.txt'
    Copy-Result 'ap0-native/ap0/dump/fixture-registry-dump-jvm.txt' 'fixture-registry-dump-jvm.txt'
    Copy-Result 'ap0-native/ap0/dump/fixture-registry-dump-native.txt' 'fixture-registry-dump-native.txt'

    # ---- 3. Synthetic module ---------------------------------------------------------------------------------------
    Invoke-Sbt 'synthetic' 'ap0Synthetic/registryDumpNative' | Out-Null
    Copy-Result 'ap0-synthetic/ap0/dump-native/synthetic-registry-dump-jvm.txt' 'synthetic-registry-dump-jvm.txt'
    Copy-Result 'ap0-synthetic/ap0/dump-native/synthetic-registry-dump-native.txt' 'synthetic-registry-dump-native.txt'
    Invoke-Sbt 'calls' 'ap0SyntheticDiff/differentialCalls' | Out-Null
    Copy-Result 'ap0-synthetic-diff/ap0/calls/calls-jvm-output.txt' 'synthetic-calls-jvm.txt'
    Copy-Result 'ap0-synthetic-diff/ap0/calls/calls-native-output.txt' 'synthetic-calls-native.txt'
    Invoke-Sbt 'no-module' 'ap0Synthetic/noModuleCheck' | Out-Null
    Copy-Result 'ap0-synthetic/ap0/no-module/no-module.txt' 'no-module.txt'

    # ---- 4. Extension corpus ---------------------------------------------------------------------------------------
    Invoke-Sbt 'ext' "$ExtProject/extChecks" | Out-Null
    Copy-Result "$ExtTarget/ap0/ext/ext-checks-jvm.txt" 'ext-checks-jvm.txt'
    Copy-Result "$ExtTarget/ap0/ext/ext-checks-native.txt" 'ext-checks-native.txt'

    # ---- 5. Effective annotations (8.7), where the checkout has the suite ---------------------------------------
    if (Test-Path (Join-Path $Root 'ap0/annotations/checks')) {
      Invoke-Sbt 'annotations' 'ap0AnnChecks/annotationChecks' | Out-Null
      Copy-Result 'ap0-ann-checks/ap0/annotations/annotation-checks-jvm.txt' 'annotation-checks-jvm.txt'
      Copy-Result 'ap0-ann-checks/ap0/annotations/annotation-checks-native.txt' 'annotation-checks-native.txt'
    }

    # ---- 5b. Phase 1 (docs/phase1/completion.md), where the checkout has the suite --------------------------------
    if (Test-Path (Join-Path $Root 'ap0/phase1-checks')) {
      Invoke-Sbt 'phase1' 'ap0Phase1Checks/phase1Checks' | Out-Null
      Copy-Result 'ap0-phase1-checks/ap0/phase1/phase1-checks-jvm.txt' 'phase1-checks-jvm.txt'
      Copy-Result 'ap0-phase1-checks/ap0/phase1/phase1-checks-native.txt' 'phase1-checks-native.txt'
      # Milestones 5, 7 and 9: concurrent first access (JVM and native image), error isolation, allocation per call.
      if (Test-Path (Join-Path $Root 'ap0/registry-dump/src/main/scala/ap0/dump/Concurrency.scala')) {
        Invoke-Sbt 'concurrency' 'ap0Phase1Checks/concurrencyCheck; ap0SyntheticDiff/concurrencyCheck' | Out-Null
        Copy-Result 'ap0-phase1-checks/ap0/phase1/concurrency-jvm.txt' 'concurrency-phase1-jvm.txt'
        Copy-Result 'ap0-phase1-checks/ap0/phase1/concurrency-native.txt' 'concurrency-phase1-native.txt'
        Copy-Result 'ap0-synthetic-diff/ap0/concurrency/concurrency-jvm.txt' 'concurrency-synthetic-jvm.txt'
        Copy-Result 'ap0-synthetic-diff/ap0/concurrency/concurrency-native.txt' 'concurrency-synthetic-native.txt'
        Invoke-Sbt 'allocation' 'ap0Phase1Checks/allocationCheck' | Out-Null
        Copy-Result 'ap0-phase1-checks/ap0/phase1/allocation.txt' 'allocation.txt'
        Invoke-Sbt 'isolation' 'ap0IsolationCheck' | Out-Null
        Copy-Result 'scala-ee-reflection/ap0/isolation/isolation.txt' 'isolation.txt'
      }
    }

    # ---- 5c. Phase 3 (docs/phase3/report.md), where the checkout has the checks ------------------------------------
    if (Test-Path (Join-Path $Root 'ap0/registry-dump/src/main/scala/ap0/dump/NoModule.scala')) {
      Invoke-Sbt 'no-module-lookup' 'noModuleLookup' | Out-Null
      Copy-Result 'scala-ee-reflection/ap0/no-module-lookup/no-module.txt' 'no-module-lookup.txt'
    }
    # Phase 3 follow-up (9.6): duplicate descriptors at run time, JVM and native image.
    if (Test-Path (Join-Path $Root 'ap0/duplicates')) {
      Invoke-Sbt 'duplicates' 'ap0DupConflict/duplicateChecks' | Out-Null
      Copy-Result 'ap0-dup-conflict/ap0/duplicates/duplicates.txt' 'duplicates.txt'
    }
    # Phase 5 (docs/phase5/report.md): proxies and interception, where the checkout has the fixtures. Since milestone 2
    # of docs/proxies/generated-proxies.md: generated proxy classes; the negative module's generated code is compiled.
    if (Test-Path (Join-Path $Root 'ap0/phase5')) {
      Invoke-Sbt 'phase5-static' 'ap0Phase5Negative/phase5NegativeCheck; ap0Phase5NegativeGenerated/compile' | Out-Null
      Copy-Result 'ap0-phase5-negative/ap0/phase5-negative/phase5-negative.txt' 'phase5-negative.txt'
      Invoke-Sbt 'phase5' 'ap0Phase5Checks/phase5Checks; ap0Phase5Checks/phase5Native; ap0Phase5Checks/phase5Agent' | Out-Null
      Copy-Result 'ap0-phase5-checks/ap0/phase5/phase5-checks-jvm.txt' 'phase5-checks-jvm.txt'
      Copy-Result 'ap0-phase5-checks/ap0/phase5/phase5-checks-native.txt' 'phase5-checks-native.txt'
      Copy-Result 'ap0-phase5-checks/ap0/phase5-check9/check9.txt' 'phase5-check9.txt'
      Copy-Result 'ap0-phase5-checks/ap0/phase5/agent/agent-check.txt' 'phase5-agent.txt'
    }
    if ((Test-Path (Join-Path $Root 'ap0/link-check')) -and $Skip -notcontains 'link') {
      Invoke-Sbt 'link-check' 'linkCheck' | Out-Null
      Copy-Result 'scala-ee-reflection/ap0/link-check/summary.txt' 'link-check.txt'
    }
    # Phase 4 (docs/phase4/report.md), milestones 1 and 2: the conformance oracle on the JVM and on Node.js.
    if ((Test-Path (Join-Path $Root 'ap0/oracle')) -and $Skip -notcontains 'link') {
      Invoke-Sbt 'oracle' 'oracleCheck' | Out-Null
      Copy-Result 'scala-ee-reflection/ap0/oracle/summary.txt' 'oracle.txt'
      Copy-Result 'scala-ee-reflection/ap0/oracle/jvm.txt' 'oracle-jvm.txt'
    }
    # Phase 4, milestones 3 and 4: TypeToken against the generator, type information and conformance through the
    # registry (JVM here; the native image in CI's phase4Native and with -Extra).
    if (Test-Path (Join-Path $Root 'ap0/phase4/checks')) {
      Invoke-Sbt 'phase4' 'ap0Phase4Checks/phase4Checks' | Out-Null
      Copy-Result 'ap0-phase4-checks/ap0/phase4/phase4-checks-jvm.txt' 'phase4-checks-jvm.txt'
    }
    # Generated proxies, milestone 5: the phase-5 suite on Scala.js and Scala Native, compared with the JVM's lines.
    if ((Test-Path (Join-Path $Root 'ap0/phase5/checks/src/main/scalajs')) -and $Skip -notcontains 'link') {
      Invoke-Sbt 'phase5-platforms' 'phase5Platforms' | Out-Null
      Copy-Result 'scala-ee-reflection/ap0/phase5-platforms/summary.txt' 'phase5-platforms.txt'
      Copy-Result 'scala-ee-reflection/ap0/phase5-platforms/js.txt' 'phase5-checks-js.txt'
      Copy-Result 'scala-ee-reflection/ap0/phase5-platforms/native.txt' 'phase5-checks-scala-native.txt'
    }
    # Phase 6 (docs/phase6/platforms.md, work item 1): the check suites of the core as Scala Native executables.
    if ((Test-Path (Join-Path $Root 'project/NativeCore.scala')) -and $Skip -notcontains 'link') {
      Invoke-Sbt 'scala-native' 'ap0ScalaNative/scalaNativeConformance' | Out-Null
      Copy-Result 'ap0-scala-native/ap0/native-core/summary.txt' 'scala-native-core.txt'
    }

    # ---- 6. Further suites: "<project>/<task>=<target dir>/<relative result dir>/<label>" -------------------------
    foreach ($e in $Extra) {
      $task, $where = $e -split '=', 2
      $label = Split-Path -Leaf $where
      Invoke-Sbt "extra-$label" $task | Out-Null
      Copy-Result "$(Split-Path -Parent $where)/$label-jvm.txt" "$label-jvm.txt"
      Copy-Result "$(Split-Path -Parent $where)/$label-native.txt" "$label-native.txt"
    }

    # Native executables: name, size.
    $exes = Get-ChildItem -Recurse -File -Filter '*.exe' $Out -ErrorAction SilentlyContinue | Sort-Object FullName
    foreach ($x in $exes) { Add-Line ("EXECUTABLE {0,-70} {1,12} bytes" -f [IO.Path]::GetRelativePath($Out, $x.FullName).Replace('\', '/'), $x.Length) }
  }
}
finally {
  if (-not $KeepServer -and -not $Batch) { & sbt --client shutdown 2>&1 | Out-Null }
  Restore-CallerEnvironment
}

# ---- Result files ------------------------------------------------------------------------------------------------------
$results = Get-ChildItem -File $Evidence | Where-Object { $_.Name -ne 'summary.txt' -and $_.Name -notlike 'log-*' -and $_.Name -notlike 'compare-*' } | Sort-Object Name
foreach ($f in $results) {
  $lines = @(Get-Content $f.FullName).Count
  Add-Line ("RESULT {0,-44} {1,7} lines  sha256 {2}" -f $f.Name, $lines, (Get-FileHash -Algorithm SHA256 $f.FullName).Hash.Substring(0, 16))
}

if ($Compare) {
  $Compare = (Resolve-Path $Compare).Path
  foreach ($f in $results) {
    $other = Join-Path $Compare $f.Name
    if (-not (Test-Path $other)) { Add-Line ("COMPARE {0,-44} only in this run" -f $f.Name); continue }
    # Timings differ between runs: diagnostic lines on standard error ("# ...") and wall times are not compared.
    $timing = '^#|wall time| us;| us$|^client wall'
    $a = @(Get-Content $other | Where-Object { $_ -notmatch $timing }); $b = @(Get-Content $f.FullName | Where-Object { $_ -notmatch $timing })
    $d = @(Compare-Object $a $b -SyncWindow 0)
    Add-Line ("COMPARE {0,-44} {1}" -f $f.Name, $(if ($d.Count -eq 0) { 'identical' } else { "$($d.Count) lines differ (<= $Compare, => this run)" }))
    $d | Select-Object -First 12 | ForEach-Object { Add-Line "  $($_.SideIndicator) $($_.InputObject)" }
  }
  Get-ChildItem -File $Compare | Where-Object { $_.Name -ne 'summary.txt' -and $_.Name -notlike 'log-*' -and $_.Name -notlike 'compare-*' -and -not (Test-Path (Join-Path $Evidence $_.Name)) } |
    ForEach-Object { Add-Line ("COMPARE {0,-44} only in {1}" -f $_.Name, $Compare) }
}

Add-Line "# done $(Get-Date -Format s); failed steps: $(if ($script:Failures.Count -eq 0) { 'none' } else { $script:Failures -join ', ' })"
Restore-CallerEnvironment
if ($script:Failures.Count -gt 0) { exit 1 }
