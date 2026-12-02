# ABI compatibility between generated code and runtimes of different builds (architecture document 5.4, 19 phase 1;
# docs/phase1/completion.md, milestone 5).
#
#   A  old code on the new runtime: the synthetic module as the generator of -OldCommit (default 591cabe, ABI 2, before
#      any phase-1 addition) emitted it, run with this checkout's api, runtime and programs. Two oracles of this build
#      run over it (synth.diff.Calls: every member called through the public API; synth.Main --dump: the full registry
#      dump), and their results are compared line by line with the same programs over this build's own synthetic
#      module. Expected differences: only what this build's generator adds (members it made invocable, the module's
#      ABI version).
#   B  new code on an old runtime: this build's modules run with the api and runtime of -OldCommit, which supports ABI 2
#      only. The ext module (private accessors, ABI 3) and the phase-1 module (by-name cases, ABI 4) must be rejected at
#      start-up with the ABI message naming the module and the supported range; the domain module (ABI 2, with the
#      `x f`, `x u` and `x y` records of milestone 1) must be accepted, and the old codec must read every specification.
#
# Each build runs in its own sbt server with a private, empty action cache. -Old is a checkout of -OldCommit; without it
# a detached worktree is created next to the temporary directory and removed at the end.
#
# Usage (PowerShell; the thin client does not work from Git Bash on this machine):
#   scripts/verify-abi-compat.ps1 -Evidence <dir> [-Root <checkout>] [-OldCommit 591cabe] [-Old <checkout>]
param(
  [Parameter(Mandatory)][string]$Evidence,
  [string]$Root = (Split-Path -Parent $PSScriptRoot),
  [string]$OldCommit = '591cabe',
  [string]$Old = ''
)

$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path $Root).Path
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Evidence = (Resolve-Path $Evidence).Path
$Summary = Join-Path $Evidence 'abi-compat-summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary
$script:Failures = 0
$Java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java' } else { (Get-Command java).Source }
$Sep = [IO.Path]::PathSeparator

function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }
function Result([bool]$Ok, [string]$Text) { if (-not $Ok) { $script:Failures++ }; Add-Line ("{0} {1}" -f $(if ($Ok) { 'PASS' } else { 'FAIL' }), $Text) }

function Invoke-Sbt([string]$Dir, [string]$Log, [string]$Commands) {
  Push-Location $Dir
  try {
    $out = @(& "$PSScriptRoot/sbt-call.ps1" $Commands 2>&1 | ForEach-Object { "$_" } |
      Where-Object { $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' -and $_.Trim() -ne '' -and $_ -notmatch '\[0J$' })
    $out | Set-Content -Encoding utf8 (Join-Path $Evidence "abi-$Log.txt")
    $text = $out -join "`n"
    if ($text -match '\[error\] \(' -or $text -match 'failed to connect to server') { throw "sbt failed: $Log (see abi-$Log.txt)" }
  } finally { Pop-Location }
}

# The class path of a JVM run of the build: Ap0.runJvm writes it into an argument file ("-cp", "<entries>", main).
function Get-Classpath([string]$ArgsFile) {
  $lines = @(Get-Content $ArgsFile | ForEach-Object { $_.Trim('"').Replace('\\', '\') })
  $i = [Array]::IndexOf($lines, '-cp')
  return @($lines[$i + 1] -split [regex]::Escape($Sep))
}

function Invoke-Java([string]$Label, [string[]]$Classpath, [string[]]$Arguments) {
  $argFile = Join-Path $Evidence "abi-$Label.args"
  (@('-cp', ($Classpath -join $Sep)) + $Arguments | ForEach-Object { '"' + $_.Replace('\', '\\') + '"' }) | Set-Content -Encoding utf8 $argFile
  $out = @(& $Java "@$argFile" 2>&1 | ForEach-Object { "$_" })
  $out | Set-Content -Encoding utf8 (Join-Path $Evidence "abi-$Label-output.txt")
  return $out
}

Add-Line "# verify-abi-compat.ps1, $(Get-Date -Format s); new: $(git -C $Root rev-parse --short HEAD) ($Root); old: $OldCommit"
$created = $false
if (-not $Old) {
  $Old = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-old-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  git -C $Root worktree add --detach $Old $OldCommit 2>&1 | Out-Null
  $created = $true
}
$Old = (Resolve-Path $Old).Path
Add-Line "# old checkout $Old at $(git -C $Old rev-parse --short HEAD) $(git -C $Old log -1 --format=%s)"

$savedCache = $env:SBT_LOCAL_CACHE
try {
  # ---- Builds ------------------------------------------------------------------------------------------------------
  $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-old-cache-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  Invoke-Sbt $Old 'old-build' 'ap0SyntheticDiff/memoryRun'
  Push-Location $Old; & "$PSScriptRoot/sbt-call.ps1" shutdown 2>&1 | Out-Null; Pop-Location
  $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-new-cache-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  Invoke-Sbt $Root 'new-build' 'ap0SyntheticDiff/memoryRun; ap0Ext/package; ap0Phase1/package; ap0Domain/package'

  $oldOut = Join-Path $Old 'target/out/jvm/scala-3.9.0'
  $newOut = Join-Path $Root 'target/out/jvm/scala-3.9.0'
  $oldCp  = Get-Classpath (Join-Path $oldOut 'ap0-synthetic-diff/ap0/memory/memory.args')
  $newCp  = Get-Classpath (Join-Path $newOut 'ap0-synthetic-diff/ap0/memory/memory.args')
  $oldSynthetic = @($oldCp | Where-Object { $_ -match 'ap0-synthetic_3-[^\\/]*\.jar$' })[0]
  $newSynthetic = @($newCp | Where-Object { $_ -match 'ap0-synthetic_3-[^\\/]*\.jar$' })[0]
  Add-Line "# old synthetic module: $oldSynthetic"
  Add-Line "# new synthetic module: $newSynthetic"

  # ---- A: old generated code on the new runtime ----------------------------------------------------------------------
  $mixedCp = @($newCp | ForEach-Object { if ($_ -eq $newSynthetic) { $oldSynthetic } else { $_ } })
  foreach ($run in @(@('new', $newCp), @('old', $mixedCp))) {
    $label, $cp = $run
    Invoke-Java "a-calls-$label" $cp @('synth.diff.Calls', '--out', (Join-Path $Evidence "abi-a-calls-$label.txt")) | Out-Null
    Invoke-Java "a-dump-$label" $cp @('synth.Main', '--dump', (Join-Path $Evidence "abi-a-dump-$label.txt")) | Out-Null
  }
  $abiLine = @(Invoke-Java 'a-abi' $mixedCp @((Join-Path $Root 'scripts/AbiProbe.java')))
  Result ($abiLine[0] -match '^accepted: modules ModuleInfo\(com_anjunar_ap0_synthetic,2,') "A0 the new runtime accepts the old synthetic module as ABI 2: $($abiLine[0].Substring(0, [Math]::Min(120, $abiLine[0].Length)))"
  foreach ($kind in 'calls', 'dump') {
    $a = @(Get-Content (Join-Path $Evidence "abi-a-$kind-new.txt")); $b = @(Get-Content (Join-Path $Evidence "abi-a-$kind-old.txt"))
    $d = @(Compare-Object $a $b -SyncWindow 0)
    $d | ForEach-Object { "$($_.SideIndicator) $($_.InputObject)" } | Set-Content -Encoding utf8 (Join-Path $Evidence "abi-a-$kind-diff.txt")
    # What the new generator changed on purpose: Edge.lazily is invocable since milestone 2 (by-name), and the module
    # declares ABI 4 for it; its by-name parameter (a dump line that names the parameter, not the method) has the class
    # token scala.Function0, where the old generator recorded the erasure of the value type. Everything else must be equal.
    $unexpected = @($d | Where-Object { $_.InputObject -notmatch 'lazily' -and $_.InputObject -notmatch 'com_anjunar_ap0_synthetic' -and $_.InputObject -notmatch 'tpe=ByName\(' })
    Result ($a.Count -gt 0 -and $unexpected.Count -eq 0) ("A {0}: {1} lines over the new module, {2} over the old one; {3} lines differ, {4} of them outside the expected (lazily, module ABI)" -f $kind, $a.Count, $b.Count, $d.Count, $unexpected.Count)
    $unexpected | Select-Object -First 10 | ForEach-Object { Add-Line "  $($_.SideIndicator) $($_.InputObject)" }
  }

  # ---- B: new generated code on the old runtime ---------------------------------------------------------------------
  # The old api and runtime, and the libraries (Scala) of the old run; without the old modules and programs.
  $oldBase = @($oldCp | Where-Object { $_ -notmatch 'ap0-' })
  Add-Line "# old runtime class path: $(($oldBase | ForEach-Object { Split-Path -Leaf $_ }) -join ', ')"
  $cases = @(
    @('ext', (Join-Path $newOut 'ap0-ext/ap0-ext_3-0.1.0-SNAPSHOT.jar'), 'rejected', "com_anjunar_ap0_ext.*ABI 3; this runtime supports ABI 2 to 2"),
    @('phase1', (Join-Path $newOut 'ap0-phase1/ap0-phase1_3-0.1.0-SNAPSHOT.jar'), 'rejected', "com_anjunar_ap0_phase1.*ABI 4; this runtime supports ABI 2 to 2"),
    @('domain', (Join-Path $newOut 'ap0-domain/ap0-domain_3-0.1.0-SNAPSHOT.jar'), 'accepted', 'com_anjunar_ap0_domain,2,')
  )
  foreach ($c in $cases) {
    $name, $jar, $expect, $pattern = $c
    $out = @(Invoke-Java "b-$name" (@($jar) + $oldBase) @((Join-Path $Root 'scripts/AbiProbe.java')))
    $first = if ($out.Count -gt 0) { $out[0] } else { '<no output>' }
    Result ($first.StartsWith($expect) -and $first -match $pattern) "B $name on the old runtime: $first"
    if ($expect -eq 'accepted') { $out | Select-Object -Skip 1 | ForEach-Object { Add-Line "    $_" } }
  }
}
finally {
  Push-Location $Root; & "$PSScriptRoot/sbt-call.ps1" shutdown 2>&1 | Out-Null; Pop-Location
  $env:SBT_LOCAL_CACHE = $savedCache
  if ($created) { git -C $Root worktree remove --force $Old 2>&1 | Out-Null }
}

Add-Line "# done $(Get-Date -Format s); failures: $script:Failures"
if ($script:Failures -gt 0) { exit 1 }
