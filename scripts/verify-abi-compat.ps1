# Generated code and runtimes of different builds (architecture document 5.4, 19 phase 1; docs/phase1/completion.md,
# milestone 5; docs/rename-q1.md).
#
# One ABI version per generator release (Q-23, decided 2026-12-02): every module of this generator declares ABI 3, and
# this runtime accepts exactly 3. The rename of Q-1 (docs/rename-q1.md) moved the SPI from `anjunar.reflection.spi` to
# `com.anjunar.scalaee.reflection.spi`, and with it the service name under which the runtime looks for modules
# (META-INF/services/<SPI class name>). Since then a runtime and a module from different sides of the rename never meet:
# the runtime does not find the module at all, so its ABI check never sees it. The rejection message of a module of
# another ABI version ("supports ABI 3 to 3") is pinned by RegistryAssemblySuite until a later release changes the ABI.
#
# What this script checks, against -OldCommit (default 2a6ab68, the last commit before the rename, also ABI 3, so that
# only the names differ; 591cabe, ABI 2, gives the same results):
#
#   A1 this runtime accepts this build's synthetic module (ABI 3).
#   A2 this runtime does not find the old build's synthetic module: with it on the class path in place of this build's,
#      the registry assembles without error and holds no module and no class.
#   B0 the old runtime accepts its own synthetic module (control: the old probe and class path work).
#   B  the old runtime does not find this build's ext, phase-1 and domain modules: it assembles an empty registry.
#   C  why: the old synthetic JAR registers its module only under META-INF/services/anjunar.reflection.spi.MetadataModule,
#      this build's JARs only under META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule.
#
# AbiProbe.java assembles the registry on a given class path and prints whether it was accepted or rejected. For the old
# runtime the script writes a copy of it with the old package names into the evidence directory (abi-probe-old/).
#
# Each build runs with a private, empty action cache. -Old is a checkout of -OldCommit; without it a detached worktree is
# created next to the temporary directory and removed at the end. -Batch runs every sbt call as one sbt process, as CI
# does; without it the thin client talks to one server per build (scripts/SbtClient.ps1).
#
# Usage (PowerShell): scripts/verify-abi-compat.ps1 -Evidence <dir> [-Root <checkout>] [-OldCommit 2a6ab68] [-Old <checkout>] [-Batch]
param(
  [Parameter(Mandatory)][string]$Evidence,
  [string]$Root = (Split-Path -Parent $PSScriptRoot),
  [string]$OldCommit = '2a6ab68',
  [string]$Old = '',
  [switch]$Batch
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
Add-Type -AssemblyName System.IO.Compression.FileSystem
$Root = (Resolve-Path $Root).Path
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Evidence = (Resolve-Path $Evidence).Path
$Summary = Join-Path $Evidence 'abi-compat-summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary
$script:Failures = 0
$Java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java' } else { (Get-Command java).Source }
$Sep = [IO.Path]::PathSeparator
$OldService = 'META-INF/services/anjunar.reflection.spi.MetadataModule'
$NewService = 'META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule'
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

# AbiProbe's first line: "accepted: modules ..." or "rejected: <exception>: <message>"; then one line per described class.
# -Empty expects an accepted registry without any module or class.
function Test-Probe([string]$Label, [string]$Probe, [string[]]$Classpath, [string]$Pattern, [string]$Text, [switch]$Empty) {
  $out = @(Invoke-Java $Label $Classpath @($Probe))
  $first = if ($out.Count -gt 0) { [string]$out[0] } else { '<no output>' }
  $ok = $first.StartsWith('accepted') -and $first -match $Pattern
  if ($Empty) { $ok = $ok -and $out.Count -eq 1 -and $first.TrimEnd() -eq 'accepted: modules' }
  Result $ok "$Text`: $first$(if ($Empty) { " ($($out.Count - 1) described classes)" })"
}

# The service files a JAR carries for MetadataModule, old or new name.
function Get-Services([string]$Jar) {
  $zip = [IO.Compression.ZipFile]::OpenRead($Jar)
  try { return @($zip.Entries | ForEach-Object { $_.FullName } | Where-Object { $_ -eq $OldService -or $_ -eq $NewService }) }
  finally { $zip.Dispose() }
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

# The probe for the old runtime: AbiProbe.java with the package names before the rename.
$newProbe = Join-Path $Root 'scripts/AbiProbe.java'
$oldProbeDir = Join-Path $Evidence 'abi-probe-old'
New-Item -ItemType Directory -Force $oldProbeDir | Out-Null
$oldProbe = Join-Path $oldProbeDir 'AbiProbe.java'
(Get-Content -Raw $newProbe).Replace('com.anjunar.scalaee.reflection', 'anjunar.reflection') | Set-Content -Encoding utf8 -NoNewline $oldProbe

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
  Test-Probe 'a-new' $newProbe $newCp 'ModuleInfo\(com_anjunar_ap0_synthetic,3,' 'A1 this runtime accepts this build''s synthetic module (ABI 3)'
  $mixedCp = @($newCp | ForEach-Object { if ($_ -eq $newSynthetic) { $oldSynthetic } else { $_ } })
  Test-Probe 'a-old' $newProbe $mixedCp '' 'A2 this runtime does not find the old build''s synthetic module' -Empty

  # ---- B: the old runtime -------------------------------------------------------------------------------------------
  # The old api and runtime and the libraries (Scala) of the old run; without the old modules and programs.
  $oldBase = @($oldCp | Where-Object { $_ -notmatch 'ap0-' })
  Add-Line "# old runtime class path: $(($oldBase | ForEach-Object { Split-Path -Leaf $_ }) -join ', ')"
  Test-Probe 'b-control' $oldProbe $oldCp 'ModuleInfo\(com_anjunar_ap0_synthetic,' 'B0 the old runtime accepts its own synthetic module'
  foreach ($name in 'ext', 'phase1', 'domain') {
    $jar = Join-Path $newOut "ap0-$name/ap0-$($name)_3-0.1.0-SNAPSHOT.jar"
    Test-Probe "b-$name" $oldProbe (@($jar) + $oldBase) '' "B the old runtime does not find this build's $name module" -Empty
  }

  # ---- C: the service files -------------------------------------------------------------------------------------------
  # @(...): PowerShell unrolls a one-element array that a function returns into the element itself.
  $oldServices = @(Get-Services $oldSynthetic)
  Result ($oldServices.Count -eq 1 -and $oldServices[0] -eq $OldService) "C old synthetic JAR registers its module under: $($oldServices -join ', ')"
  foreach ($jar in @($newSynthetic) + @('ext', 'phase1', 'domain' | ForEach-Object { Join-Path $newOut "ap0-$_/ap0-$($_)_3-0.1.0-SNAPSHOT.jar" })) {
    $services = @(Get-Services $jar)
    Result ($services.Count -eq 1 -and $services[0] -eq $NewService) "C $(Split-Path -Leaf $jar) registers its module under: $($services -join ', ')"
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
