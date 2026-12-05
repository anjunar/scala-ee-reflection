# AP0 verification of exit criteria 3 and 4 (architecture document 17.6) and the incremental scenarios of 14.3.
#
# Every scenario edits fixture sources, runs `compile` against the running sbt server (incremental build), records a
# snapshot (SHA-256 and mtime of every compiled and generated file of ap0-domain and ap0-app), then cleans the two
# modules, runs `compile` again (clean build) and compares the two snapshots by content. The fixture is restored at
# the end, also when a step fails. Output: docs/phase1/evidence/incremental/inc-*.txt, snap-*.txt, inc-summary.txt
# (docs/ap0/evidence holds the AP0 run and is read-only).
#
# sbt 2 restores the outputs of every input state it has built before from its action cache. To make each first build
# of a scenario state a real incremental compilation, -FreshCache restarts the sbt server with an empty, private action
# cache (SBT_LOCAL_CACHE); states that return to an earlier one (s1c, s2r, ...) are then still served from that cache.
#
# Usage (PowerShell, project root):  scripts/verify-incremental.ps1 [-FreshCache] [-Only s1a,s2,...] [-Batch]
# -Batch runs every sbt call as one sbt process (`sbt --server -batch`), as CI does; the action cache and Zinc's analysis
# are on disk, so the incremental builds are the same. Without it the thin client talks to one server (scripts/SbtClient.ps1).
param([string[]]$Only = @(), [switch]$FreshCache, [string]$Evidence = '', [string[]]$Known = @(), [switch]$Batch)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root
$Ev = if ($Evidence) { $Evidence } else { Join-Path $Root 'docs/phase1/evidence/incremental' }
New-Item -ItemType Directory -Force $Ev | Out-Null
$Summary = Join-Path $Ev 'inc-summary.txt'
$ScalaV = $(if ($env:SCALA_EE_SCALA_VERSION) { $env:SCALA_EE_SCALA_VERSION } else { '3.9.0' })   # the build's Scala version (project/ReflectionBuild.scala reads SCALA_EE_SCALA_VERSION; docs/phase6/platforms.md, work item 3)
$Out = "target/out/jvm/scala-$ScalaV"
$Dom = 'ap0/domain/src/main/scala/com/acme/domain'
$App = 'ap0/app/src/main/scala/com/acme/app'

$Fixture = @{}
foreach ($f in 'User.scala', 'Repository.scala', 'Entity.scala', 'UserRepository.scala') {
  $Fixture[$f] = [IO.File]::ReadAllText((Join-Path $Root "$Dom/$f"))
}

function Write-Source([string]$Name, [string]$Text) {
  [IO.File]::WriteAllText((Join-Path $Root "$Dom/$Name"), $Text.Replace("`r`n", "`n"), [Text.UTF8Encoding]::new($false))
}
function Remove-Source([string]$Name) { Remove-Item -ErrorAction SilentlyContinue (Join-Path $Root "$Dom/$Name") }
function Restore-Fixture {
  foreach ($k in $Fixture.Keys) { Write-Source $k $Fixture[$k] }
  foreach ($extra in 'Aliases.scala', 'Score.scala', 'Address.scala', 'Phone.scala') { Remove-Source $extra }
  # Phase 3: scenario 4 across modules adds a subclass to ap0-app.
  Remove-Item -ErrorAction SilentlyContinue (Join-Path $Root "$App/AdminRepository.scala")
}

function Invoke-Sbt([string]$Log, [string]$Commands) {
  $out = & "$PSScriptRoot/sbtc.ps1" $Log $Commands -Evidence $Ev -Batch:$Batch
  $text = $out -join "`n"
  $out | Where-Object { $_ -match 'reflectionGenerate|compiling|\[error\]|exit code|did not return|wall time' } | ForEach-Object { "    $_" } | Out-Host
  if ($text -match '\[error\] .*(Compilation failed|failed)' -or $text -match 'did not return within') { throw "sbt failed: $Log" }
  return $text
}

# SHA-256 (16 hex digits) and last-write ticks of every compiled or generated file of the fixture modules.
function Save-Snapshot([string]$Name) {
  $rows = foreach ($p in 'ap0-domain', 'ap0-app') {
    foreach ($d in 'classes', 'reflect-classes', 'src_managed/reflect', 'resource_managed/reflect') {
      $dir = Join-Path $Root "$Out/$p/$d"
      if (Test-Path $dir) {
        Get-ChildItem -Recurse -File $dir | Sort-Object FullName | ForEach-Object {
          $rel = [IO.Path]::GetRelativePath($Root, $_.FullName).Replace('\', '/')
          '{0} {1} {2}' -f (Get-FileHash -Algorithm SHA256 $_.FullName).Hash.Substring(0, 16), $_.LastWriteTimeUtc.Ticks, $rel
        }
      }
    }
  }
  $rows | Set-Content -Encoding utf8 (Join-Path $Ev "snap-$Name.txt")
}

# ADDED, REMOVED, CHANGED (content), TOUCHED (same content, new mtime). -ContentOnly ignores TOUCHED.
function Compare-Snapshot([string]$Before, [string]$After, [switch]$ContentOnly) {
  $a = @{}; $b = @{}
  Get-Content (Join-Path $Ev "snap-$Before.txt") | ForEach-Object { $f = $_ -split ' ', 3; $a[$f[2]] = $f }
  Get-Content (Join-Path $Ev "snap-$After.txt") | ForEach-Object { $f = $_ -split ' ', 3; $b[$f[2]] = $f }
  $lines = @(); $same = 0
  foreach ($k in (@($a.Keys) + @($b.Keys) | Sort-Object -Unique)) {
    if (-not $a.ContainsKey($k)) { $lines += "ADDED    $k" }
    elseif (-not $b.ContainsKey($k)) { $lines += "REMOVED  $k" }
    elseif ($a[$k][0] -ne $b[$k][0]) { $lines += "CHANGED  $k" }
    elseif (-not $ContentOnly -and $a[$k][1] -ne $b[$k][1]) { $lines += "TOUCHED  $k" }
    else { $same++ }
  }
  return [pscustomobject]@{ Lines = $lines; Same = $same }
}

function Write-Result([string]$Id, [bool]$Pass, [string]$Text) {
  $line = '{0,-5} {1,-5} {2}' -f $Id, ($(if ($Pass) { 'PASS' } else { 'FAIL' })), $Text
  Add-Content -Encoding utf8 $Summary $line
  Write-Host "==> $line"
}

$CleanCompile = 'ap0Domain/clean; ap0App/clean; compile'
$OriginalCache = $env:SBT_LOCAL_CACHE

# One scenario: apply the edit, incremental compile, snapshot; clean compile, snapshot; compare by content.
function Invoke-Scenario([string]$Id, [string]$Title, [scriptblock]$Edit, [string]$Expect) {
  if ($Only.Count -gt 0 -and -not ($Only -contains $Id)) { return }
  Write-Host "=== $Id $Title"
  Save-Snapshot "$Id-before"
  & $Edit
  $incError = $null
  try { $inc = Invoke-Sbt "inc-$Id-incremental" 'compile' }
  catch {
    $inc = Get-Content -Raw (Join-Path $Ev "inc-$Id-incremental.txt")
    $incError = ([regex]::Match($inc, 'wrong number of arguments[^\r\n]*')).Value
    if (-not $incError) { $incError = ([regex]::Match($inc, '\[error\] \([^\r\n]*')).Value }
    if (-not $incError) { $incError = 'sbt reported an error' }
  }
  Save-Snapshot "$Id-incremental"
  if ($Id -eq 's1a') {
    Copy-Item -LiteralPath (Join-Path $Root "$Out/ap0-domain/src_managed/reflect/com/acme/domain/User`$`$Reflection.scala") (Join-Path $Ev 'inc-s1a-User-Reflection.scala.txt')
  }
  $delta = Compare-Snapshot "$Id-before" "$Id-incremental" -ContentOnly
  $delta.Lines | Set-Content -Encoding utf8 (Join-Path $Ev "inc-$Id-delta.txt")
  $gen = ([regex]::Matches($inc, 'reflectionGenerate\[(\w+)\]: classes=\d+ written=(\d+) unchanged=(\d+) deleted=(\d+)') |
    ForEach-Object { "$($_.Groups[1].Value) written=$($_.Groups[2].Value) deleted=$($_.Groups[4].Value)" }) -join ', '
  $compiled = ([regex]::Matches($inc, '\[(\w+)\] compiling (\d+) Scala sources? to [^ ]*[\\/](classes|reflect-classes)') |
    ForEach-Object { "$($_.Groups[1].Value)/$($_.Groups[3].Value): $($_.Groups[2].Value)" }) -join ', '
  Invoke-Sbt "inc-$Id-clean" $CleanCompile | Out-Null
  Save-Snapshot "$Id-clean"
  $eq = Compare-Snapshot "$Id-incremental" "$Id-clean" -ContentOnly
  $eq.Lines | Set-Content -Encoding utf8 (Join-Path $Ev "inc-$Id-vs-clean.txt")
  $changed = ($delta.Lines | Where-Object { $_ -match 'src_managed|resource_managed' } | ForEach-Object { ($_ -split '\s+', 2)[0] + ' ' + [IO.Path]::GetFileName(($_ -split '\s+', 2)[1]) }) -join ', '
  $pass = ($eq.Lines.Count -eq 0) -and (-not $incError)
  # Scenario 9 of 14.3 (s4b; R20), defined by the owner's decision on Q-17 (2026-12-02). Zinc does not recompile the
  # classes that use an annotation whose constructor changed, so their TASTy is stale and an incremental build cannot
  # equal a clean one. Defined: a plain `compile` fails; it names every stale TASTy file of the module as an R111 error
  # with the repair (a clean build of the module); the generator still describes the rest and nothing from a stale file
  # (R4); and the repair, the clean build compared below, gives the clean result.
  if ($Id -eq 's4b') {
    $failed   = [bool]$incError
    $reported = ($inc -match 'error R111 [^\r\n]*User\.tasty') -and ($inc -match 'a clean build of the module repairs it')
    # The state after the incremental build, from its snapshot (the clean build above has regenerated it since).
    $staleDescribed = @(Get-Content (Join-Path $Ev "snap-$Id-incremental.txt") | Where-Object { $_ -match 'ap0-domain/src_managed/reflect/com/acme/domain/User\$\$Reflection\.scala$' }).Count -gt 0
    $defined = $failed -and $reported -and (-not $staleDescribed)
    Write-Result $Id $defined "$Title | scenario 9 (R20, Q-17): plain compile failed: $failed; R111 error for the stale User.tasty with the repair: $reported; a stale User described: $staleDescribed | generator: $gen | incremental vs clean: $($eq.Lines.Count) differences, repaired by the clean build | expected: $Expect"
    return
  }
  $failure = if ($incError) { " | INCREMENTAL BUILD FAILED: $incError" } else { '' }
  Write-Result $Id $pass "$Title$failure | generator: $gen | compiled: $compiled | generated files changed: $(if ($changed) { $changed } else { 'none' }) | incremental vs clean: $(if ($pass) { "identical ($($eq.Same) files)" } else { "$($eq.Lines.Count) differences" }) | expected: $Expect"
}

if ($FreshCache) {
  if (-not $Batch) { . (Join-Path $PSScriptRoot 'SbtClient.ps1'); Stop-SbtServer (Join-Path $Ev 'inc-shutdown-before.txt') }
  $cache = Join-Path ([IO.Path]::GetTempPath()) ("scala-ee-ap0-action-cache-" + (Get-Date -Format "yyyyMMddHHmmss"))
  $env:SBT_LOCAL_CACHE = $cache
  Write-Host "sbt server restarted with an empty action cache: $cache"
}
if ($Only.Count -eq 0) { Remove-Item -ErrorAction SilentlyContinue $Summary }
Add-Content -Encoding utf8 $Summary "# verify-incremental.ps1, $(Get-Date -Format s), scenarios of 14.3 and exit criteria 3 and 4 of 17.6$(if ($Only.Count -gt 0) { ', only: ' + ($Only -join ',') })"
try {
  Restore-Fixture
  Invoke-Sbt 'inc-00-baseline' 'compile' | Out-Null

  # 14.3 scenario 8 and exit criterion 3: a no-op compile runs neither the generator nor the compiler.
  if ($Only.Count -eq 0 -or $Only -contains 's8') {
    Save-Snapshot 's8-before'
    $noop = Invoke-Sbt 'inc-s8-noop' 'compile'
    Save-Snapshot 's8-after'
    $d = Compare-Snapshot 's8-before' 's8-after'
    $quiet = ($noop -notmatch 'reflectionGenerate') -and ($noop -notmatch 'compiling')
    Write-Result 's8' ($quiet -and $d.Lines.Count -eq 0) "no-op compile: generator ran: $($noop -match 'reflectionGenerate'), compiler ran: $($noop -match 'compiling'), files changed or touched: $($d.Lines.Count) of $($d.Same + $d.Lines.Count)"

    # Exit criterion 3, first half: regeneration without input changes is byte-identical (clean, then compile).
    $re = Invoke-Sbt 'inc-s8-regenerate' $CleanCompile
    Save-Snapshot 's8-regenerated'
    $r = Compare-Snapshot 's8-after' 's8-regenerated' -ContentOnly
    $r.Lines | Set-Content -Encoding utf8 (Join-Path $Ev 'inc-s8-regenerate-vs-before.txt')
    Write-Result 's8r' ($r.Lines.Count -eq 0 -and $re -match 'reflectionGenerate') "clean + compile without input changes: generator ran: $($re -match 'reflectionGenerate'); generated sources, resources and all class files byte-identical: $($r.Lines.Count -eq 0) ($($r.Same) files)"
  }

  # Exit criterion 4 = 14.3 scenario 1 (add a property), then rename and remove.
  Invoke-Scenario 's1a' 'add a property to User (var email)' {
    Write-Source 'User.scala' ($Fixture['User.scala'] + "  var email: String = `"`"`n")
  } 'User$$Reflection.scala changes; Module unchanged'
  Invoke-Scenario 's1b' 'rename the property (email -> mail)' {
    Write-Source 'User.scala' ($Fixture['User.scala'] + "  var mail: String = `"`"`n")
  } 'User$$Reflection.scala changes'
  Invoke-Scenario 's1c' 'remove the property' { Restore-Fixture } 'User$$Reflection.scala back to the baseline'

  Invoke-Scenario 's2' 'add a method overload greet(String, Int)' {
    Write-Source 'User.scala' ($Fixture['User.scala'] + "  def greet(prefix: String, times: Int): String = prefix + name * times`n")
  } 'User$$Reflection.scala changes (third greet, greet(+2).)'
  Invoke-Scenario 's2r' 'remove the overload' { Restore-Fixture } 'back to the baseline'

  Invoke-Scenario 's3a' 'change an annotation argument (users -> people)' {
    Write-Source 'User.scala' $Fixture['User.scala'].Replace('table = "users"', 'table = "people"')
  } 'User$$Reflection.scala changes (structural value and instance)'
  Invoke-Scenario 's3b' 'add an annotation (@Entity on UserRepository)' {
    Restore-Fixture
    Write-Source 'UserRepository.scala' $Fixture['UserRepository.scala'].Replace('class UserRepository', "@Entity(table = `"repositories`")`nclass UserRepository")
  } 'UserRepository$$Reflection.scala and Module.scala (index annotations) change'
  Invoke-Scenario 's3r' 'restore annotations' { Restore-Fixture } 'back to the baseline'

  Invoke-Scenario 's4a' 'add a member to a supertype in the same module (Repository.count)' {
    Write-Source 'Repository.scala' ($Fixture['Repository.scala'] + "  def count: Int = 0`n")
  } 'Repository$$Reflection.scala changes; UserRepository unchanged (declared members only, ADR-012)'
  Invoke-Scenario 's4b' 'upstream change seen by downstream generated code: Entity gets a second parameter' {
    Restore-Fixture
    Write-Source 'Entity.scala' $Fixture['Entity.scala'].Replace('val table: String = ""', 'val table: String = "", val schema: String = ""')
  } 'clean build: Entity$$Reflection.scala changes, no warning. Incremental (R20, finding F1): Zinc recompiles only Entity.scala, User.tasty keeps an annotation tree for the old constructor, the inspector rejects it; compile fails with R111 and the repair (Q-17)'
  Invoke-Scenario 's4r' 'restore Entity' { Restore-Fixture } 'back to the baseline'

  # Phase 3: scenario 4 in an upstream module (14.3, never run before): a class of ap0-app extends a class of ap0-domain,
  # then a member is added to the domain class. Declared members only (ADR-012): app's generated text stays as it is,
  # its generator runs because the domain JAR changed (12.1), the inherited member resolves at run time.
  Invoke-Scenario 's4c' 'a class of the app module extends a class of the domain module (AdminRepository)' {
    [IO.File]::WriteAllText((Join-Path $Root "$App/AdminRepository.scala"), "package com.acme.app`n`nclass AdminRepository extends com.acme.domain.UserRepository:`n  def admins: Int = 1`n", [Text.UTF8Encoding]::new($false))
  } 'AdminRepository$$Reflection.scala added in ap0-app; Module.scala of ap0-app changes'
  Invoke-Scenario 's4d' 'add a member to the upstream superclass (UserRepository.size in ap0-domain)' {
    Write-Source 'UserRepository.scala' ($Fixture['UserRepository.scala'].TrimEnd() + ":`n  def size: Int = 0`n")
  } 'UserRepository$$Reflection.scala changes in ap0-domain; ap0-app generator runs, its generated text unchanged'
  Invoke-Scenario 's4e' 'restore the domain and remove the subclass' { Restore-Fixture } 'back to the baseline'

  Invoke-Scenario 's5a' 'introduce a type alias for the tags type' {
    Write-Source 'Aliases.scala' "package com.acme.domain`n`ntype Tags = Map[String, Option[List[String]]]`n"
    Write-Source 'User.scala' $Fixture['User.scala'].Replace('val tags: Map[String, Option[List[String]]]', 'val tags: Tags')
  } 'generated text unchanged (aliases are dealiased); Aliases$package not described'
  Invoke-Scenario 's5b' 'change the alias (List -> Vector)' {
    Write-Source 'Aliases.scala' "package com.acme.domain`n`ntype Tags = Map[String, Option[Vector[String]]]`n"
  } 'User$$Reflection.scala changes'
  Invoke-Scenario 's5r' 'remove the alias' { Restore-Fixture } 'back to the baseline'

  Invoke-Scenario 's6a' 'add a value class Score and a property User.score' {
    Write-Source 'Score.scala' "package com.acme.domain`n`nfinal class Score(val value: Int) extends AnyVal`n"
    Write-Source 'User.scala' ($Fixture['User.scala'] + "  def score: Score = new Score(name.length)`n")
  } 'Score$$Reflection.scala added; User$$Reflection.scala and Module.scala change'
  Invoke-Scenario 's6b' 'turn the value class into an ordinary class' {
    Write-Source 'Score.scala' "package com.acme.domain`n`nfinal class Score(val value: Int)`n"
  } 'generated text unchanged; User$$Reflection.class must be recompiled (score now returns Score, not int)'
  Invoke-Scenario 's6r' 'remove Score' { Restore-Fixture } 'back to the baseline'

  Invoke-Scenario 's7a' 'add a class (Address)' {
    Write-Source 'Address.scala' "package com.acme.domain`n`nclass Address(val street: String, var city: String)`n"
  } 'Address$$Reflection.scala added; Module.scala changes'
  Invoke-Scenario 's7b' 'delete the class' { Restore-Fixture } 'Address$$Reflection.scala deleted; Module.scala back to the baseline'
  # s7b returns to the baseline, which sbt restores from its action cache: the generator does not run. s7c/s7d delete a
  # class into a state that was never built, so the generator itself has to delete the file.
  Invoke-Scenario 's7c' 'add two classes (Address, Phone)' {
    Write-Source 'Address.scala' "package com.acme.domain`n`nclass Address(val street: String, var city: String)`n"
    Write-Source 'Phone.scala' "package com.acme.domain`n`nclass Phone(val number: String)`n"
  } 'Address$$Reflection.scala and Phone$$Reflection.scala added; Module.scala changes'
  Invoke-Scenario 's7d' 'delete Address, keep Phone (a state not built before)' {
    Remove-Source 'Address.scala'
  } 'the generator deletes Address$$Reflection.scala itself (deleted=1); Module.scala changes'
  Invoke-Scenario 's7r' 'delete Phone' { Restore-Fixture } 'back to the baseline'
}
finally {
  Restore-Fixture
  Invoke-Sbt 'inc-99-restored' 'compile' | Out-Null
  Save-Snapshot 'final'
}

# Exit code (docs/phase1/completion.md, milestone 10, for CI): 1 if a scenario fails that is not a known failure. Since
# phase 3 there is none: s4b, the stale-TASTy case of R20, passes when it shows its defined behaviour (Q-17: compile fails
# with R111 and the repair).
$failedIds = @(Get-Content $Summary | Where-Object { $_ -match '^(\S+)\s+FAIL' } | ForEach-Object { ($_ -split '\s+')[0] })
$unexpected = @($failedIds | Where-Object { $Known -notcontains $_ })
Write-Host "failed scenarios: $(if ($failedIds.Count -eq 0) { 'none' } else { $failedIds -join ', ' }); unexpected: $(if ($unexpected.Count -eq 0) { 'none' } else { $unexpected -join ', ' })"
if ($unexpected.Count -gt 0) { exit 1 }
