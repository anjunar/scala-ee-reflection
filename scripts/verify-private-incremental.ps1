# Private access after incremental builds, and stale pairs (ADR-027; docs/phase1/annotations-and-private-access.md,
# milestone 3; the incremental scenario ADR-027 asks to add to 14.3).
#
# The fixture: ext.OrderRecord in ap0/ext (`derives PrivateAccess`), checked by ext.app.Checks (ap0ExtApp/extChecksJvm,
# scenario (b): hydration through the private constructor and private vars, a private val read and never written).
#
#   p1  rename a private var (customer -> client): the edit A of the Q-10 spike
#   p2  insert a private var between two others (archived after paid): the edit D of the spike, which read a wrong value
#       without the layout check
#   For each: an incremental build (the generator must rewrite OrderRecord$$Reflection, the second pass recompile it),
#   the checks on the JVM, and a clean build whose generated and compiled files must equal the incremental ones.
#   s1  a stale pair at run time: the classes of p2 with the OrderRecord$$Reflection.class of the baseline first on the
#       class path; every operation of OrderRecord must fail with the layout message, none may return a value.
#   s2  a stale pair at compile time: the generated source of the baseline compiled against the classes of p2
#       (scala-cli, the same Scala version); PrivateAccess.checked must fail the compilation with the layout message.
#
# sbt 2 restores outputs of input states it has built before from its action cache, so the scenarios run on a server
# started with a private, empty cache (SBT_LOCAL_CACHE). The source is restored at the end, also when a step fails.
#
# Usage (PowerShell, from the checkout to verify):  scripts/verify-private-incremental.ps1 -Evidence <dir> [-Batch]
# -Batch runs every sbt call as one sbt process (`sbt --server -batch`), as CI does; without it the thin client talks to
# one server (scripts/SbtClient.ps1).
param([Parameter(Mandatory)][string]$Evidence, [switch]$Batch)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Evidence = (Resolve-Path $Evidence).Path
$Summary = Join-Path $Evidence 'private-incremental-summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary
$ScalaV = $(if ($env:SCALA_EE_SCALA_VERSION) { $env:SCALA_EE_SCALA_VERSION } else { '3.9.0' })   # the build's Scala version (project/ReflectionBuild.scala reads SCALA_EE_SCALA_VERSION; docs/phase6/platforms.md, work item 3)
$Out = Join-Path $Root "target/out/jvm/scala-$ScalaV"
$Fixture = Join-Path $Root 'ap0/ext/src/main/scala/ext/Fixture.scala'
$Original = [IO.File]::ReadAllText($Fixture).Replace("`r`n", "`n")
$Utf8 = [Text.UTF8Encoding]::new($false)
$Checks = Join-Path $Out 'ap0-ext-app/ap0/ext/ext-checks-jvm-only.txt'
$GeneratedClass = Join-Path $Out 'ap0-ext/reflect-classes/ext/OrderRecord$$Reflection.class'
$GeneratedSource = Join-Path $Out 'ap0-ext/src_managed/reflect/ext/OrderRecord$$Reflection.scala'
$Stale = Join-Path $Evidence 'stale'

function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }
function Set-Fixture([string]$Text) { [IO.File]::WriteAllText($Fixture, $Text, $Utf8) }

# sbt with the private cache, through the thin client or with -Batch; output in pa-<log>.txt (scripts/SbtClient.ps1).
function Invoke-Sbt([string]$Log, [string]$Commands) {
  return (Invoke-SbtCommands -Commands $Commands -Batch:$Batch -LogFile (Join-Path $Evidence "pa-$Log.txt")) -join "`n"
}

function Save-Snapshot([string]$Name) {
  $rows = foreach ($d in 'classes', 'reflect-classes', 'src_managed/reflect', 'resource_managed/reflect') {
    $dir = Join-Path $Out "ap0-ext/$d"
    if (Test-Path $dir) {
      Get-ChildItem -Recurse -File $dir | Sort-Object FullName | ForEach-Object {
        '{0} {1}' -f (Get-FileHash -Algorithm SHA256 $_.FullName).Hash.Substring(0, 16), [IO.Path]::GetRelativePath($Root, $_.FullName).Replace('\', '/')
      }
    }
  }
  $rows | Set-Content -Encoding utf8 (Join-Path $Evidence "pa-snap-$Name.txt")
}

function Compare-Snapshot([string]$Before, [string]$After) {
  $left = @{}; $right = @{}
  Get-Content (Join-Path $Evidence "pa-snap-$Before.txt") | ForEach-Object { $f = $_ -split ' ', 2; $left[$f[1]] = $f[0] }
  Get-Content (Join-Path $Evidence "pa-snap-$After.txt") | ForEach-Object { $f = $_ -split ' ', 2; $right[$f[1]] = $f[0] }
  $lines = foreach ($k in (@($left.Keys) + @($right.Keys) | Sort-Object -Unique)) {
    if (-not $left.ContainsKey($k)) { "ADDED    $k" } elseif (-not $right.ContainsKey($k)) { "REMOVED  $k" } elseif ($left[$k] -ne $right[$k]) { "CHANGED  $k" }
  }
  return @($lines)
}

function Get-Line([string[]]$Lines, [string]$Fragment) { return @($Lines | Where-Object { $_.Contains($Fragment) }) -join ' ' }

$B = '(b) hydrate 1000 OrderRecord rows'
$Expected = 'sum of unpaid totals 166333.5'

function Invoke-Scenario([string]$Id, [string]$Title, [string]$Source, [string]$ExpectB = '', [string]$ExpectGenerated = '') {
  Write-Host "=== $Id $Title"
  Set-Fixture $Source
  $inc = Invoke-Sbt "$Id-incremental" 'ap0ExtApp/extChecksJvm'
  $lines = @(Get-Content $Checks)
  $lines | Set-Content -Encoding utf8 (Join-Path $Evidence "pa-$Id-checks-incremental.txt")
  Save-Snapshot "$Id-incremental"
  $gen = ([regex]::Match($inc, 'reflectionGenerate\[com_anjunar_ap0_ext\]: classes=\d+ written=(\d+)')).Groups[1].Value
  $compiled = ([regex]::Matches($inc, '\[(\w+)\] compiling (\d+) Scala sources? to [^ ]*[\\/](classes|reflect-classes)') |
    ForEach-Object { "$($_.Groups[1].Value)/$($_.Groups[3].Value): $($_.Groups[2].Value)" }) -join ', '
  $bLine = Get-Line $lines $B
  Invoke-Sbt "$Id-clean" 'ap0Ext/clean; ap0ExtApp/clean; ap0ExtApp/extChecksJvm' | Out-Null
  Save-Snapshot "$Id-clean"
  $delta = Compare-Snapshot "$Id-incremental" "$Id-clean"
  $delta | Set-Content -Encoding utf8 (Join-Path $Evidence "pa-$Id-incremental-vs-clean.txt")
  # By default scenario (b) must give the results of before the edit. A rename makes the checks program, which looks the
  # property up by its old name, report it as not described: what matters then is that the regenerated metadata
  # describes the new name ($ExpectGenerated) and that no value comes from a stale pair.
  $generated = [IO.File]::ReadAllText($GeneratedSource)
  $bOk = if ($ExpectB) { $bLine.Contains($ExpectB) } else { $bLine.Contains('[ran]') -and $bLine.Contains($Expected) -and $bLine.Contains('version writable false') }
  $genOk = (-not $ExpectGenerated) -or $generated.Contains($ExpectGenerated)
  $pass = $bOk -and $genOk -and ($delta.Count -eq 0) -and ($gen -ne '0') -and ($gen -ne '')
  Add-Line ('{0,-3} {1} {2} | generator wrote {3} file(s); compiled: {4} | scenario (b) after the incremental build: {5}{6} | incremental = clean: {7}' -f
    $Id, $(if ($pass) { 'PASS' } else { 'FAIL' }), $Title, $gen, $compiled, $(if ($bLine.Contains($Expected)) { 'same results as before the edit' } else { $bLine }),
    $(if ($ExpectGenerated) { " | regenerated metadata describes '$ExpectGenerated': $genOk" } else { '' }), $(if ($delta.Count -eq 0) { 'identical' } else { "$($delta.Count) files differ" }))
}

if (-not $Batch) { Stop-SbtServer (Join-Path $Evidence 'pa-shutdown-before.txt') }
$env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-private-incremental-' + (Get-Date -Format 'yyyyMMddHHmmss'))
Add-Line "# verify-private-incremental.ps1, $(Get-Date -Format s), git $(git -C $Root rev-parse --short HEAD); sbt server with a private, empty action cache: $env:SBT_LOCAL_CACHE"
try {
  Set-Fixture $Original
  Invoke-Sbt '00-baseline' 'ap0ExtApp/extChecksJvm' | Out-Null
  Copy-Item $Checks (Join-Path $Evidence 'pa-00-checks-baseline.txt')
  # The baseline's generated class and source, for the stale pairs.
  Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $Stale
  New-Item -ItemType Directory -Force (Join-Path $Stale 'classes/ext') | Out-Null
  Copy-Item -LiteralPath $GeneratedClass (Join-Path $Stale 'classes/ext/')
  Copy-Item -LiteralPath $GeneratedSource (Join-Path $Stale 'OrderRecord$$Reflection.scala.txt')
  Add-Line "baseline: $(Get-Line @(Get-Content $Checks) $B)"

  Invoke-Scenario 'p1' 'rename a private var of OrderRecord (customer -> client)' (
    $Original.Replace('private var customer: String = null', 'private var client: String   = null').Replace('OrderRecord($id, $customer,', 'OrderRecord($id, $client,')) `
    'not described: ext.OrderRecord has no property customer' 'p1%20private%20client:%20scala.Predef.String%20rw'
  Invoke-Scenario 'p2' 'insert a private var between two others (archived after paid)' (
    $Original.Replace("  private var paid: Boolean    = false`n", "  private var paid: Boolean    = false`n  private var archived: Boolean = false`n"))

  # s1: the classes of p2, the baseline's metadata class first on the class path.
  $argsFile = Join-Path $Out 'ap0-ext-app/ap0/ext/ext-checks-jvm-only.args'
  $argLines = @(Get-Content $argsFile)
  $staleDir = (Join-Path $Stale 'classes').Replace('\', '\\')
  $argLines[1] = '"' + $staleDir + [IO.Path]::PathSeparator + $argLines[1].Substring(1)
  $staleArgs = Join-Path $Evidence 'stale-run.args'
  $argLines | Set-Content -Encoding utf8 $staleArgs
  $java = (Get-Command java -ErrorAction SilentlyContinue).Source
  if (-not $java) { $java = Join-Path $env:JAVA_HOME 'bin/java' }
  $run = @(& $java "@$staleArgs" 2>&1 | ForEach-Object { "$_" })
  $run | Set-Content -Encoding utf8 (Join-Path $Evidence 'pa-s1-stale-run.txt')
  $orderLines = @($run | Where-Object { $_.Contains('OrderRecord') -and $_ -match '^\[(ran|refused|FAIL)\]' })
  $message = $orderLines | Where-Object { $_.Contains('stale private accessor for ext.OrderRecord') }
  $values = $orderLines | Where-Object { $_.StartsWith('[ran]') }
  $s1 = ($orderLines.Count -gt 0) -and (@($message).Count -eq $orderLines.Count) -and (@($values).Count -eq 0)
  Add-Line ('s1  {0} a stale pair at run time (the metadata class of the baseline, the companion of p2): {1} OrderRecord check(s), {2} failed with the layout message, {3} returned a value | {4}' -f
    $(if ($s1) { 'PASS' } else { 'FAIL' }), $orderLines.Count, @($message).Count, @($values).Count, ($(if (@($message).Count -gt 0) { @($message)[0] } else { $orderLines -join ' ' })).Substring(0, [Math]::Min(400, ($(if (@($message).Count -gt 0) { @($message)[0] } else { $orderLines -join ' ' })).Length)))

  # s2: the baseline's generated source compiled against the classes of p2.
  $src = Join-Path $Stale 'OrderRecord$$Reflection.scala'
  Copy-Item -LiteralPath (Join-Path $Stale 'OrderRecord$$Reflection.scala.txt') -Destination $src
  $cp = @((Join-Path $Out 'ap0-ext/classes'), (Join-Path $Out 'scala-ee-reflection-api/classes')) -join [IO.Path]::PathSeparator
  $compile = @(& scala-cli compile --server=false -S $ScalaV --classpath $cp $src 2>&1 | ForEach-Object { "$_" })
  $compile | Set-Content -Encoding utf8 (Join-Path $Evidence 'pa-s2-stale-compile.txt')
  $text = $compile -join "`n"
  $s2 = $text.Contains('stale generated metadata for ext.OrderRecord') -and $text.Contains('p4 private archived')
  Add-Line ('s2  {0} a stale pair at compile time (the generated source of the baseline, the classes of p2): compilation failed with the layout message: {1}' -f $(if ($s2) { 'PASS' } else { 'FAIL' }), $s2)
}
finally {
  try {
    Set-Fixture $Original
    Invoke-Sbt '99-restored' 'ap0ExtApp/extChecksJvm' | Out-Null
    Add-Line "restored: $(Get-Line @(Get-Content $Checks) $B)"
  }
  finally {
    if (-not $Batch) { Stop-SbtServer (Join-Path $Evidence 'pa-shutdown-after.txt') }
  }
}

# The exit code is the verdict, so that CI fails on a failed scenario and not on the exit code of the last native call
# (s2's scala-cli compilation fails on purpose).
$failed = @(Get-Content $Summary | Where-Object { $_ -match '^\S+\s+FAIL ' })
if ($failed.Count -gt 0) { Write-Host "$($failed.Count) scenario(s) failed"; exit 1 }
exit 0
