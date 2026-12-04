# Effective annotations across modules after incremental builds (architecture document 8.7, R23, Q-20;
# docs/phase1/annotations-and-private-access.md, milestone 2).
#
# The fixture: ap0/annotations/base (described ancestors, plugin), ap0/annotations/lib (an ancestor without descriptor,
# no plugin), ap0/annotations/app (classes under test, plugin), ap0/annotations/checks (the main). Each scenario edits
# an annotation on an ancestor in base or lib, runs `ap0AnnChecks/annotationViews` against the running sbt server (an
# incremental build of every module it needs, then the JVM main with `--views`), records which generators ran and what
# was compiled, checks that the effective views show the edit, and compares the generated files and the views with a
# clean build of the four modules. The sources are restored at the end, also when a step fails.
#
# sbt 2 restores the outputs of input states it has built before from its action cache, so the scenarios run on a
# server started with a private, empty cache (SBT_LOCAL_CACHE), and every scenario reaches a state never built before.
#
# Usage (PowerShell, from the checkout to verify):  scripts/verify-annotations-incremental.ps1 -Evidence <dir> [-Batch]
# -Batch runs every sbt call as one sbt process (`sbt --server -batch`), as CI does; without it the thin client talks to
# one server (scripts/SbtClient.ps1).
param([Parameter(Mandatory)][string]$Evidence, [switch]$Batch)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Evidence = (Resolve-Path $Evidence).Path
$Summary = Join-Path $Evidence 'annotations-incremental-summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary
$ScalaV = $(if ($env:SCALA_EE_SCALA_VERSION) { $env:SCALA_EE_SCALA_VERSION } else { '3.9.0' })   # the build's Scala version (project/ReflectionBuild.scala reads SCALA_EE_SCALA_VERSION; docs/phase6/platforms.md, work item 3)
$Out = "target/out/jvm/scala-$ScalaV"
$BaseFile = Join-Path $Root 'ap0/annotations/base/src/main/scala/ann/base/Ancestors.scala'
$LibFile = Join-Path $Root 'ap0/annotations/lib/src/main/scala/ann/lib/Audited.scala'
$Original = @{ $BaseFile = [IO.File]::ReadAllText($BaseFile).Replace("`r`n", "`n"); $LibFile = [IO.File]::ReadAllText($LibFile).Replace("`r`n", "`n") }
$Utf8 = [Text.UTF8Encoding]::new($false)
$Views = Join-Path $Root "$Out/ap0-ann-checks/ap0/annotations/annotation-views.txt"

function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }
function Set-Source([string]$File, [string]$Text) { [IO.File]::WriteAllText($File, $Text, $Utf8) }
function Restore-Sources { foreach ($k in $Original.Keys) { Set-Source $k $Original[$k] } }

# sbt with the private cache, through the thin client or with -Batch; output in ann-<log>.txt (scripts/SbtClient.ps1).
function Invoke-Sbt([string]$Log, [string]$Commands) {
  return (Invoke-SbtCommands -Commands $Commands -Batch:$Batch -LogFile (Join-Path $Evidence "ann-$Log.txt")) -join "`n"
}

# SHA-256 (16 hex digits) of every compiled or generated file of the annotation modules.
function Save-Snapshot([string]$Name) {
  $rows = foreach ($p in 'ap0-ann-base', 'ap0-ann-lib', 'ap0-ann-app') {
    foreach ($d in 'classes', 'reflect-classes', 'src_managed/reflect', 'resource_managed/reflect') {
      $dir = Join-Path $Root "$Out/$p/$d"
      if (Test-Path $dir) {
        Get-ChildItem -Recurse -File $dir | Sort-Object FullName | ForEach-Object {
          '{0} {1}' -f (Get-FileHash -Algorithm SHA256 $_.FullName).Hash.Substring(0, 16), [IO.Path]::GetRelativePath($Root, $_.FullName).Replace('\', '/')
        }
      }
    }
  }
  $rows | Set-Content -Encoding utf8 (Join-Path $Evidence "ann-snap-$Name.txt")
}

function Compare-Snapshot([string]$Before, [string]$After) {
  $left = @{}; $right = @{}
  Get-Content (Join-Path $Evidence "ann-snap-$Before.txt") | ForEach-Object { $f = $_ -split ' ', 2; $left[$f[1]] = $f[0] }
  Get-Content (Join-Path $Evidence "ann-snap-$After.txt") | ForEach-Object { $f = $_ -split ' ', 2; $right[$f[1]] = $f[0] }
  $lines = foreach ($k in (@($left.Keys) + @($right.Keys) | Sort-Object -Unique)) {
    if (-not $left.ContainsKey($k)) { "ADDED    $k" } elseif (-not $right.ContainsKey($k)) { "REMOVED  $k" } elseif ($left[$k] -ne $right[$k]) { "CHANGED  $k" }
  }
  return @($lines)
}

function Read-Views { return @(Get-Content $Views) }

$Clean = 'ap0AnnBase/clean; ap0AnnLib/clean; ap0AnnApp/clean; ap0AnnChecks/clean; ap0AnnChecks/annotationViews'

# One scenario: edit, incremental build and views, snapshot; clean build and views, snapshot; compare.
function Invoke-Scenario([string]$Id, [string]$Title, [scriptblock]$Edit, [string[]]$Expect) {
  Write-Host "=== $Id $Title"
  & $Edit
  $inc = Invoke-Sbt "$Id-incremental" 'ap0AnnChecks/annotationViews'
  $incViews = Read-Views
  $incViews | Set-Content -Encoding utf8 (Join-Path $Evidence "ann-$Id-views-incremental.txt")
  Save-Snapshot "$Id-incremental"
  $gen = ([regex]::Matches($inc, 'reflectionGenerate\[(\w+)\]: classes=\d+ written=(\d+) unchanged=(\d+)') |
    ForEach-Object { "$($_.Groups[1].Value -replace 'com_anjunar_', '') written=$($_.Groups[2].Value)" }) -join ', '
  $compiled = ([regex]::Matches($inc, '\[(\w+)\] compiling (\d+) Scala sources? to [^ ]*[\\/](classes|reflect-classes)') |
    ForEach-Object { "$($_.Groups[1].Value)/$($_.Groups[3].Value): $($_.Groups[2].Value)" }) -join ', '
  $seen = @($Expect | Where-Object { ($incViews -join "`n").Contains($_) })
  Invoke-Sbt "$Id-clean" $Clean | Out-Null
  $cleanViews = Read-Views
  $cleanViews | Set-Content -Encoding utf8 (Join-Path $Evidence "ann-$Id-views-clean.txt")
  Save-Snapshot "$Id-clean"
  $delta = Compare-Snapshot "$Id-incremental" "$Id-clean"
  $delta | Set-Content -Encoding utf8 (Join-Path $Evidence "ann-$Id-incremental-vs-clean.txt")
  $sameViews = (($incViews -join "`n") -eq ($cleanViews -join "`n"))
  $pass = ($seen.Count -eq $Expect.Count) -and $sameViews -and ($delta.Count -eq 0)
  Add-Line ('{0,-4} {1} {2} | generators: {3} | compiled: {4} | edit visible after the incremental build: {5} of {6} expected texts | views incremental = clean: {7} | generated and compiled files incremental = clean: {8}' -f
    $Id, $(if ($pass) { 'PASS' } else { 'FAIL' }), $Title, $(if ($gen) { $gen } else { 'none' }), $(if ($compiled) { $compiled } else { 'none' }), $seen.Count, $Expect.Count, $sameViews, $(if ($delta.Count -eq 0) { 'identical' } else { "$($delta.Count) differ" }))
}

if (-not $Batch) { Stop-SbtServer (Join-Path $Evidence 'ann-shutdown-before.txt') }
$env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-ann-incremental-' + (Get-Date -Format 'yyyyMMddHHmmss'))
Add-Line "# verify-annotations-incremental.ps1, $(Get-Date -Format s), git $(git -C $Root rev-parse --short HEAD); sbt server with a private, empty action cache: $env:SBT_LOCAL_CACHE"
try {
  Restore-Sources
  Invoke-Sbt '00-baseline' 'ap0AnnChecks/annotationViews' | Out-Null
  Read-Views | Set-Content -Encoding utf8 (Join-Path $Evidence 'ann-00-views-baseline.txt')
  Save-Snapshot '00-baseline'

  # A described ancestor in another module: the app module holds only a reference; the runtime reads Root's descriptor.
  Invoke-Scenario 'a1' 'change an annotation argument on a described ancestor in another module (Root.m, base)' {
    Set-Source $BaseFile $Original[$BaseFile].Replace('@Marker("Root.m")', '@Marker("Root.m changed")').Replace('@Named("Root.m.x")', '@Named("Root.m.x changed")')
  } @('@Marker(Root.m changed)<ann/base/Root#m().')
  Invoke-Scenario 'a2' 'add an annotation to a described ancestor in another module (Root, base)' {
    Set-Source $BaseFile $Original[$BaseFile].Replace("@Marker(`"Root`")`ntrait Root:", "@Marker(`"Root`") @Marker(`"Root added`")`ntrait Root:")
  } @('@Marker(Root)<ann/base/Root#, @Marker(Root added)<ann/base/Root#')
  Restore-Sources

  # An ancestor without descriptor in another module: its annotations reach C only as copies in C's specification.
  Invoke-Scenario 'b1' 'change annotation arguments on an ancestor without descriptor in another module (Audited, lib)' {
    Set-Source $LibFile $Original[$LibFile].Replace('@Marker("Audited")', '@Marker("Audited changed")').Replace('@Named("Audited.audit.who")', '@Named("Audited.audit.who changed")')
  } @('@Marker(Audited changed)<ann/lib/Audited#', '@Named(Audited.audit.who changed)<ann/lib/Audited#audit().')
  Invoke-Scenario 'b2' 'add an annotation to a member of the ancestor without descriptor (Audited.audit, lib)' {
    Set-Source $LibFile $Original[$LibFile].Replace('@Marker("Audited.audit") def audit', '@Marker("Audited.audit") @Marker("Audited.audit added") def audit')
  } @('@Marker(Audited.audit)<ann/lib/Audited#audit()., @Marker(Audited.audit added)<ann/lib/Audited#audit().')
  Invoke-Scenario 'b3' 'remove the class annotation from the ancestor without descriptor (Audited, lib)' {
    Set-Source $LibFile $Original[$LibFile].Replace('@Marker("Audited") @Local("Audited")', '@Local("Audited")')
  } @('C [@Marker(C), @Marker(Repo)<ann/base/Repo#')
}
finally {
  try {
    Restore-Sources
    Invoke-Sbt '99-restored' 'ap0AnnChecks/annotationViews' | Out-Null
    Read-Views | Set-Content -Encoding utf8 (Join-Path $Evidence 'ann-99-views-restored.txt')
    Save-Snapshot '99-restored'
    $back = Compare-Snapshot '00-baseline' '99-restored'
    Add-Line "restored: generated and compiled files equal the baseline: $($back.Count -eq 0); views equal the baseline: $((Get-Content (Join-Path $Evidence 'ann-00-views-baseline.txt') -Raw) -eq (Get-Content (Join-Path $Evidence 'ann-99-views-restored.txt') -Raw))"
  }
  finally {
    if (-not $Batch) { Stop-SbtServer (Join-Path $Evidence 'ann-shutdown-after.txt') }
  }
}

# The exit code is the verdict, so that CI fails on a failed scenario and not on the exit code of the last native call.
$failed = @(Get-Content $Summary | Where-Object { $_ -match '^\S+\s+FAIL ' -or $_ -match 'baseline: False' })
if ($failed.Count -gt 0) { Write-Host "$($failed.Count) line(s) of the summary report a failure"; exit 1 }
exit 0
