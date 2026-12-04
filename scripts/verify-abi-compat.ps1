# Generated code and runtimes of different builds (architecture document 5.4, 19 phase 1; docs/phase1/completion.md,
# milestone 5; docs/rename-q1.md).
#
# One ABI version per generator release (Q-23, decided 2026-12-02): every module of this generator declares ABI 4
# (generated proxies, decision D5 of 2026-12-03), and this runtime accepts exactly 4. The rename of Q-1
# (docs/rename-q1.md) moved the SPI from `anjunar.reflection.spi` to `com.anjunar.scalaee.reflection.spi`, and with it
# the service name under which the runtime looks for modules (META-INF/services/<SPI class name>). Since then a runtime
# and a module from different sides of the rename never meet: the runtime does not find the module at all, so its ABI
# check never sees it. Runtimes and modules from the same side of the rename but of different ABI versions do meet, and
# reject each other (section D); RegistryAssemblySuite pins the message ("supports ABI 4 to 4").
#
# What this script checks, against -OldCommit (default 2a6ab68, the last commit before the rename, ABI 3; 591cabe,
# ABI 2, gives the same results) and -AbiCommit (default 607d1e6, the last ABI 3 commit after the rename, from which the
# generated proxies of ABI 4 were cut):
#
#   A1 this runtime accepts this build's synthetic module (ABI 4).
#   A2 this runtime does not find the old build's synthetic module: with it on the class path in place of this build's,
#      the registry assembles without error and holds no module and no class.
#   B0 the old runtime accepts its own synthetic module (control: the old probe and class path work).
#   B  the old runtime does not find this build's ext, phase-1 and domain modules: it assembles an empty registry.
#   C  why: the old synthetic JAR registers its module only under META-INF/services/anjunar.reflection.spi.MetadataModule,
#      this build's JARs only under META-INF/services/com.anjunar.scalaee.reflection.spi.MetadataModule.
#   D0 the ABI 3 runtime accepts its own synthetic module (control).
#   D1 this runtime rejects the ABI 3 build's synthetic module, with its id and "this runtime supports ABI 4 to 4".
#   D2 the ABI 3 runtime rejects this build's ext, phase-1 and domain modules ("this runtime supports ABI 3 to 3").
#   E0 the runtime of -Abi4Commit accepts its own synthetic, ext, phase-1 and domain modules and the three modules of
#      the phase-5 proxy fixture (library, fixture, assembling application: the modules with proxies) (control). Default: the
#      tag v1.0.0 once the checkout has it (the first release; review finding F8 of docs/phase6/freeze.md), until then
#      0d22ece (the merge of the generated proxies, the first ABI 4 build on master). The summary names which. A later
#      release that wants to check against more than one archived build runs the script once per -Abi4Commit.
#   E1 this runtime accepts those archived ABI 4 modules and decodes every class of them (6c, criterion of 19: generated
#      JARs of earlier phases still load, or are rejected with the ABI message).
#   E2 it describes every one of those classes with the same member counts as the runtime they were built with.
#   E3 it runs their generated code (review finding F8): AbiExercise.java, compiled against this build's api, calls
#      every invocable constructor, method and readable property of every archived class, and creates and calls
#      target-less, delegating, class and intercepted proxies of every shape and class the modules register; no call
#      may end in a LinkageError (generated code of the earlier build that no longer links against this runtime), and
#      target-less, delegating, class and intercepted proxies must all have been created (the phase-5 modules register
#      them; the other four register none). Its summary line is found by its prefix: the archived synthetic program's
#      main method, which the exercise calls like any other method, prints first.
#
# AbiProbe.java assembles the registry on a given class path and prints whether it was accepted or rejected. For the old
# runtime the script writes a copy of it with the old package names into the evidence directory (abi-probe-old/).
#
# Each build runs with a private, empty action cache. -Old and -AbiOld are checkouts of -OldCommit and -AbiCommit;
# without them a detached worktree is created next to the temporary directory and removed at the end. -Batch runs every
# sbt call as one sbt process, as CI does; without it the thin client talks to one server per build
# (scripts/SbtClient.ps1).
#
# Usage (PowerShell): scripts/verify-abi-compat.ps1 -Evidence <dir> [-Root <checkout>] [-OldCommit 2a6ab68] [-Old <checkout>]
#                       [-AbiCommit 607d1e6] [-AbiOld <checkout>] [-Abi4Commit v1.0.0|0d22ece] [-Abi4Old <checkout>] [-Batch]
param(
  [Parameter(Mandatory)][string]$Evidence,
  [string]$Root = (Split-Path -Parent $PSScriptRoot),
  [string]$OldCommit = '2a6ab68',
  [string]$Old = '',
  [string]$AbiCommit = '607d1e6',
  [string]$AbiOld = '',
  [string]$Abi4Commit = '',
  [string]$Abi4Old = '',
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
# The output directory of a checkout's JVM build (docs/phase6/platforms.md, work item 3): every build here runs with the
# Scala version SCALA_EE_SCALA_VERSION names (3.9.0 without it), which the builds of all three commits read.
$ScalaV = if ($env:SCALA_EE_SCALA_VERSION) { $env:SCALA_EE_SCALA_VERSION } else { '3.9.0' }
function Get-Out([string]$Checkout) {
  $dir = Join-Path $Checkout "target/out/jvm/scala-$ScalaV"
  if (-not (Test-Path $dir)) { throw "no build output for Scala $ScalaV in $Checkout (does its build read SCALA_EE_SCALA_VERSION?)" }
  $dir
}
function Result([bool]$Ok, [string]$Text) { if (-not $Ok) { $script:Failures++ }; Add-Line ("{0} {1}" -f $(if ($Ok) { 'PASS' } else { 'FAIL' }), $Text) }
# The JAR of a fixture module in a build's output, whatever the build's version (0.1.0-SNAPSHOT before 6c, 1.0.0 since).
function Get-ModuleJar([string]$Out, [string]$Name) {
  $jars = @(Get-ChildItem -Path (Join-Path $Out "ap0-$Name") -Filter "ap0-$($Name)_3-*.jar" | Where-Object { $_.Name -notmatch '-(sources|javadoc)\.jar$' })
  if ($jars.Count -ne 1) { throw "expected one JAR of ap0-$Name in $Out, found $($jars.Count)" }
  $jars[0].FullName
}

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

# A rejected registry: the first line is "rejected: <MetadataAbiException>: <message>" and contains every fragment.
function Test-Rejected([string]$Label, [string]$Probe, [string[]]$Classpath, [string[]]$Fragments, [string]$Text) {
  $out = @(Invoke-Java $Label $Classpath @($Probe))
  $first = if ($out.Count -gt 0) { [string]$out[0] } else { '<no output>' }
  $ok = $first.StartsWith('rejected: ') -and $first.Contains('MetadataAbiException') -and
    @($Fragments | Where-Object { -not $first.Contains($_) }).Count -eq 0
  Result $ok "$Text`: $first"
}

# The service files a JAR carries for MetadataModule, old or new name.
function Get-Services([string]$Jar) {
  $zip = [IO.Compression.ZipFile]::OpenRead($Jar)
  try { return @($zip.Entries | ForEach-Object { $_.FullName } | Where-Object { $_ -eq $OldService -or $_ -eq $NewService }) }
  finally { $zip.Dispose() }
}

Add-Line "# verify-abi-compat.ps1, $(Get-Date -Format s); new: $(git -C $Root rev-parse --short HEAD) ($Root); old: $OldCommit; ABI 3: $AbiCommit; sbt $(if ($Batch) { 'with -Batch' } else { 'through the thin client' }); Scala $ScalaV"
$created = $false
if (-not $Old) {
  $Old = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-old-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  git -C $Root worktree add --detach $Old $OldCommit 2>&1 | Out-Null
  $created = $true
}
$Old = (Resolve-Path $Old).Path
Add-Line "# old checkout $Old at $(git -C $Old rev-parse --short HEAD) $(git -C $Old log -1 --format=%s)"
$createdAbi = $false
if (-not $AbiOld) {
  $AbiOld = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-3-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  git -C $Root worktree add --detach $AbiOld $AbiCommit 2>&1 | Out-Null
  $createdAbi = $true
}
$AbiOld = (Resolve-Path $AbiOld).Path
Add-Line "# ABI 3 checkout $AbiOld at $(git -C $AbiOld rev-parse --short HEAD) $(git -C $AbiOld log -1 --format=%s)"
# Review finding F8: the archived ABI 4 build is the first release once its tag exists.
if (-not $Abi4Commit) {
  git -C $Root rev-parse -q --verify 'refs/tags/v1.0.0' 2>&1 | Out-Null
  $Abi4Commit = if ($LASTEXITCODE -eq 0) { 'v1.0.0' } else { '0d22ece' }
  Add-Line "# -Abi4Commit not given: $Abi4Commit ($(if ($Abi4Commit -eq 'v1.0.0') { 'the tag of the first release' } else { 'no tag v1.0.0 yet: the first ABI 4 build on master' }))"
}
$createdAbi4 = $false
if (-not $Abi4Old) {
  $Abi4Old = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-4-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  git -C $Root worktree add --detach $Abi4Old $Abi4Commit 2>&1 | Out-Null
  $createdAbi4 = $true
}
$Abi4Old = (Resolve-Path $Abi4Old).Path
Add-Line "# archived ABI 4 checkout $Abi4Old at $(git -C $Abi4Old rev-parse --short HEAD) $(git -C $Abi4Old log -1 --format=%s)"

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
  $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-3-cache-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  Invoke-Sbt $AbiOld 'abi3-build' 'ap0SyntheticDiff/memoryRun'
  Stop-Server $AbiOld 'abi3-shutdown'
  $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-4-cache-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  Invoke-Sbt $Abi4Old 'abi4-build' 'ap0SyntheticDiff/memoryRun; ap0Ext/package; ap0Phase1/package; ap0Domain/package; ap0Phase5Lib/package; ap0Phase5/package; ap0Phase5App/package'
  Stop-Server $Abi4Old 'abi4-shutdown'
  $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-abi-new-cache-' + (Get-Date -Format 'yyyyMMddHHmmss'))
  Invoke-Sbt $Root 'new-build' 'ap0SyntheticDiff/memoryRun; ap0Ext/package; ap0Phase1/package; ap0Domain/package'

  $oldOut = Get-Out $Old
  $newOut = Get-Out $Root
  $oldCp  = Get-Classpath (Join-Path $oldOut 'ap0-synthetic-diff/ap0/memory/memory.args')
  $newCp  = Get-Classpath (Join-Path $newOut 'ap0-synthetic-diff/ap0/memory/memory.args')
  $oldSynthetic = @($oldCp | Where-Object { $_ -match 'ap0-synthetic_3-[^\\/]*\.jar$' })[0]
  $newSynthetic = @($newCp | Where-Object { $_ -match 'ap0-synthetic_3-[^\\/]*\.jar$' })[0]
  Add-Line "# old synthetic module: $oldSynthetic"
  Add-Line "# new synthetic module: $newSynthetic"

  # ---- A: this runtime ------------------------------------------------------------------------------------------------
  Test-Probe 'a-new' $newProbe $newCp 'ModuleInfo\(com_anjunar_ap0_synthetic,4,' 'A1 this runtime accepts this build''s synthetic module (ABI 4)'
  $mixedCp = @($newCp | ForEach-Object { if ($_ -eq $newSynthetic) { $oldSynthetic } else { $_ } })
  Test-Probe 'a-old' $newProbe $mixedCp '' 'A2 this runtime does not find the old build''s synthetic module' -Empty

  # ---- B: the old runtime -------------------------------------------------------------------------------------------
  # The old api and runtime and the libraries (Scala) of the old run; without the old modules and programs.
  $oldBase = @($oldCp | Where-Object { $_ -notmatch 'ap0-' })
  Add-Line "# old runtime class path: $(($oldBase | ForEach-Object { Split-Path -Leaf $_ }) -join ', ')"
  Test-Probe 'b-control' $oldProbe $oldCp 'ModuleInfo\(com_anjunar_ap0_synthetic,' 'B0 the old runtime accepts its own synthetic module'
  foreach ($name in 'ext', 'phase1', 'domain') {
    $jar = Get-ModuleJar $newOut $name
    Test-Probe "b-$name" $oldProbe (@($jar) + $oldBase) '' "B the old runtime does not find this build's $name module" -Empty
  }

  # ---- C: the service files -------------------------------------------------------------------------------------------
  # @(...): PowerShell unrolls a one-element array that a function returns into the element itself.
  $oldServices = @(Get-Services $oldSynthetic)
  Result ($oldServices.Count -eq 1 -and $oldServices[0] -eq $OldService) "C old synthetic JAR registers its module under: $($oldServices -join ', ')"
  foreach ($jar in @($newSynthetic) + @('ext', 'phase1', 'domain' | ForEach-Object { Get-ModuleJar $newOut $_ })) {
    $services = @(Get-Services $jar)
    Result ($services.Count -eq 1 -and $services[0] -eq $NewService) "C $(Split-Path -Leaf $jar) registers its module under: $($services -join ', ')"
  }

  # ---- D: the ABI 3 build after the rename -------------------------------------------------------------------------
  # Same package and service names, so runtime and module meet and their ABI checks decide. The probe is this build's:
  # the API members it uses are unchanged since the rename.
  $abiOut = Get-Out $AbiOld
  $abiCp  = Get-Classpath (Join-Path $abiOut 'ap0-synthetic-diff/ap0/memory/memory.args')
  $abiSynthetic = @($abiCp | Where-Object { $_ -match 'ap0-synthetic_3-[^\\/]*\.jar$' })[0]
  Add-Line "# ABI 3 synthetic module: $abiSynthetic"
  Test-Probe 'd-control' $newProbe $abiCp 'ModuleInfo\(com_anjunar_ap0_synthetic,3,' 'D0 the ABI 3 runtime accepts its own synthetic module'
  $abiMixedCp = @($newCp | ForEach-Object { if ($_ -eq $newSynthetic) { $abiSynthetic } else { $_ } })
  Test-Rejected 'd-new' $newProbe $abiMixedCp @("'com_anjunar_ap0_synthetic'", 'was generated for ABI 3', 'this runtime supports ABI 4 to 4') 'D1 this runtime rejects the ABI 3 build''s synthetic module'
  $abiBase = @($abiCp | Where-Object { $_ -notmatch 'ap0-' })
  Add-Line "# ABI 3 runtime class path: $(($abiBase | ForEach-Object { Split-Path -Leaf $_ }) -join ', ')"
  foreach ($name in 'ext', 'phase1', 'domain') {
    $jar = Get-ModuleJar $newOut $name
    Test-Rejected "d-$name" $newProbe (@($jar) + $abiBase) @("'com_anjunar_ap0_$name'", 'was generated for ABI 4', 'this runtime supports ABI 3 to 3') "D2 the ABI 3 runtime rejects this build's $name module"
  }

  # ---- E: archived ABI 4 modules on this runtime (6c) -----------------------------------------------------------------
  # The modules of an earlier ABI 4 build, as a JAR of that build holds them, on this build's api, runtime and Scala
  # libraries. Each of the four modules depends on the api only. The probe is this build's; its API members are older.
  $abi4Out  = Get-Out $Abi4Old
  $abi4Cp   = Get-Classpath (Join-Path $abi4Out 'ap0-synthetic-diff/ap0/memory/memory.args')
  $abi4Synthetic = @($abi4Cp | Where-Object { $_ -match 'ap0-synthetic_3-[^\\/]*\.jar$' })[0]
  $abi4Jars = @($abi4Synthetic) + @('ext', 'phase1', 'domain', 'phase5-lib', 'phase5', 'phase5-app' | ForEach-Object { Get-ModuleJar $abi4Out $_ })
  Add-Line "# archived ABI 4 modules: $(($abi4Jars | ForEach-Object { Split-Path -Leaf $_ }) -join ', ')"
  $abi4Base = @($abi4Cp | Where-Object { $_ -notmatch 'ap0-' })
  $newBase  = @($newCp | Where-Object { $_ -notmatch 'ap0-' })
  Add-Line "# this runtime's class path for E: $(($newBase | ForEach-Object { Split-Path -Leaf $_ }) -join ', ')"
  $expected = @(Invoke-Java 'e-control' (@($abi4Jars) + $abi4Base) @($newProbe))
  $actual   = @(Invoke-Java 'e-new' (@($abi4Jars) + $newBase) @($newProbe))
  $expectedFirst = if ($expected.Count -gt 0) { [string]$expected[0] } else { '<no output>' }
  $actualFirst   = if ($actual.Count -gt 0) { [string]$actual[0] } else { '<no output>' }
  $ids = { param($lines) @($lines | Select-Object -Skip 1 | ForEach-Object { ($_.Trim() -split ' ')[0] }) }
  # The class lists of the ModuleInfo lines are long: the report keeps id and ABI version.
  $e0Text = $expectedFirst -replace 'ModuleInfo\(([a-z0-9_]+),(\d+),.*?\)\)', 'ModuleInfo($1,$2,...)'
  Result ($expectedFirst.StartsWith('accepted') -and $expectedFirst -match 'ModuleInfo\(com_anjunar_ap0_synthetic,4,' -and $expected.Count -gt 1) "E0 the runtime of $Abi4Commit accepts its own modules: $e0Text  ($($expected.Count - 1) described classes)"
  $sameIds = (Compare-Object (& $ids $expected) (& $ids $actual) -SyncWindow 0 | Measure-Object).Count -eq 0
  Result ($actualFirst -eq $expectedFirst -and $sameIds) "E1 this runtime accepts the archived ABI 4 modules of $Abi4Commit and decodes every class ($($actual.Count - 1) of $($expected.Count - 1))"
  $diff = @(Compare-Object $expected $actual -SyncWindow 0)
  $diff | ForEach-Object { "$($_.SideIndicator) $($_.InputObject)" } | Set-Content -Encoding utf8 (Join-Path $Evidence 'abi-e-diff.txt')
  Result ($diff.Count -eq 0) "E2 the member counts of every archived class are those of the runtime they were built with ($($diff.Count) differing lines, abi-e-diff.txt)"
  # E3 (review finding F8): the archived generated code runs on this runtime: constructors, methods, properties, proxies.
  $exercise = @(Invoke-Java 'e-exercise' (@($abi4Jars) + $newBase) @((Join-Path $Root 'scripts/AbiExercise.java')))
  # The summary line by its prefix (the archived synthetic main prints first); the linkage errors follow it.
  $after = $false
  $exerciseLine = '<no summary line>'
  $exerciseRest = @(foreach ($l in $exercise) {
    if ($after) { "$l" } elseif ("$l".StartsWith('exercised: ')) { $exerciseLine = "$l"; $after = $true }
  })
  $exerciseOk = $exerciseLine.EndsWith('; linkage errors 0') -and $exerciseLine -notmatch 'classes 0;' -and
    $exerciseLine -notmatch '; constructors 0 ' -and $exerciseLine -match 'target-less [1-9]' -and
    $exerciseLine -match 'delegating [1-9]' -and $exerciseLine -match 'class [1-9]' -and $exerciseLine -match 'intercepted [1-9]'
  Result $exerciseOk "E3 the generated code of the archived modules of $Abi4Commit runs on this runtime: $exerciseLine"
  $exerciseRest | Select-Object -First 20 | ForEach-Object { Add-Line "    $_" }
}
finally {
  Stop-Server $Root 'new-shutdown'
  $env:SBT_LOCAL_CACHE = $savedCache
  if ($created) { git -C $Root worktree remove --force $Old 2>&1 | Out-Null }
  if ($createdAbi) { git -C $Root worktree remove --force $AbiOld 2>&1 | Out-Null }
  if ($createdAbi4) { git -C $Root worktree remove --force $Abi4Old 2>&1 | Out-Null }
}

Add-Line "# done $(Get-Date -Format s); failures: $script:Failures"
if ($script:Failures -gt 0) { exit 1 }
exit 0
