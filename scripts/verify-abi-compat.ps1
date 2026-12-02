# ABI compatibility between generated code and runtimes of different builds (architecture document 5.4, 19 phase 1;
# docs/phase1/completion.md, milestone 5).
#
# One ABI version per generator release (Q-23, decided 2026-12-02): every module of this generator declares ABI 3, and
# this runtime accepts exactly 3. AbiProbe.java assembles the registry on a given class path and prints whether it was
# accepted or rejected, with the exception's message.
#
#   A  this runtime: this build's synthetic module (ABI 3) is accepted; the synthetic module as the generator of
#      -OldCommit (default 591cabe, ABI 2, before any phase-1 addition) emitted it is rejected at start-up with the
#      message that names the module and the supported range (3 to 3).
#   B  new code on an old runtime: this build's ext, phase-1 and domain modules, all ABI 3, are rejected by the api and
#      runtime of -OldCommit, which support ABI 2 only, with the same message.
#
# Each build runs with a private, empty action cache. -Old is a checkout of -OldCommit; without it a detached worktree is
# created next to the temporary directory and removed at the end. -Batch runs every sbt call as one sbt process, as CI
# does; without it the thin client talks to one server per build (scripts/SbtClient.ps1).
#
# Usage (PowerShell): scripts/verify-abi-compat.ps1 -Evidence <dir> [-Root <checkout>] [-OldCommit 591cabe] [-Old <checkout>] [-Batch]
param(
  [Parameter(Mandatory)][string]$Evidence,
  [string]$Root = (Split-Path -Parent $PSScriptRoot),
  [string]$OldCommit = '591cabe',
  [string]$Old = '',
  [switch]$Batch
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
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

# sbt in $Dir with the private cache, through the thin client or with -Batch (scripts/SbtClient.ps1); throws on failure.
function Invoke-Sbt([string]$Dir, [string]$Log, [string]$Commands) {
  Push-Location $Dir
  try { $null = Invoke-SbtCommands -Commands $Commands -Batch:$Batch -LogFile (Join-Path $Evidence "abi-$Log.txt") -TimeoutMinutes 30 }
  finally { Pop-Location }
}

function Stop-Server([string]$Dir, [string]$Log) {
  if (-not $Batch) { Push-Location $Dir; try { Stop-SbtServer (Join-Path $Evidence "abi-$Log.txt") } finally { Pop-Location } }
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

# AbiProbe's first line: "accepted: modules ..." or "rejected: <exception>: <message>".
function Test-Probe([string]$Label, [string[]]$Classpath, [string]$Expect, [string]$Pattern, [string]$Text) {
  $out = @(Invoke-Java $Label $Classpath @((Join-Path $Root 'scripts/AbiProbe.java')))
  $first = if ($out.Count -gt 0) { [string]$out[0] } else { '<no output>' }
  Result ($first.StartsWith($Expect) -and $first -match $Pattern) "$Text`: $first"
}

Add-Line "# verify-abi-compat.ps1, $(Get-Date -Format s); new: $(git -C $Root rev-parse --short HEAD) ($Root); old: $OldCommit; sbt $(if ($Batch) { 'with -Batch' } else { 'through the thin client' })"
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
  Stop-Server $Old 'old-shutdown'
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

  # ---- A: this runtime ------------------------------------------------------------------------------------------------
  # Q-23: one ABI per generator release. This build's synthetic module declares ABI 3 and is accepted; the old
  # generator's module declares ABI 2 and is rejected at start-up with the message that names it and the range.
  Test-Probe 'a-new' $newCp 'accepted' 'ModuleInfo\(com_anjunar_ap0_synthetic,3,' 'A1 this runtime accepts this build''s synthetic module (ABI 3)'
  $mixedCp = @($newCp | ForEach-Object { if ($_ -eq $newSynthetic) { $oldSynthetic } else { $_ } })
  Test-Probe 'a-old' $mixedCp 'rejected' "MetadataAbiException: Metadata module 'com_anjunar_ap0_synthetic' .*was generated for ABI 2; this runtime supports ABI 3 to 3" 'A2 this runtime rejects the old generator''s synthetic module (ABI 2)'

  # ---- B: new generated code on the old runtime ---------------------------------------------------------------------
  # The old api and runtime (ABI 2 only), and the libraries (Scala) of the old run; without the old modules and programs.
  $oldBase = @($oldCp | Where-Object { $_ -notmatch 'ap0-' })
  Add-Line "# old runtime class path: $(($oldBase | ForEach-Object { Split-Path -Leaf $_ }) -join ', ')"
  foreach ($name in 'ext', 'phase1', 'domain') {
    $jar = Join-Path $newOut "ap0-$name/ap0-$($name)_3-0.1.0-SNAPSHOT.jar"
    Test-Probe "b-$name" (@($jar) + $oldBase) 'rejected' "MetadataAbiException: Metadata module 'com_anjunar_ap0_$name' .*was generated for ABI 3; this runtime supports ABI 2 to 2" "B $name on the old runtime"
  }
}
finally {
  Stop-Server $Root 'new-shutdown'
  $env:SBT_LOCAL_CACHE = $savedCache
  if ($created) { git -C $Root worktree remove --force $Old 2>&1 | Out-Null }
}

Add-Line "# done $(Get-Date -Format s); failures: $script:Failures"
if ($script:Failures -gt 0) { exit 1 }
exit 0
