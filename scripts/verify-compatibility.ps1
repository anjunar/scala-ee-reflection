# 6c (docs/phase6/freeze.md, work item 4; docs/guide/compatibility.md): binary (MiMa) and TASTy (TASTy-MiMa)
# compatibility of this build with the published releases (the baselines).
#
# Checked: the api and the test kit (JVM rows: MiMa and TASTy-MiMa; Scala.js rows: TASTy-MiMa) and the sbt plugin (MiMa
# and TASTy-MiMa). The api's package `internal` (macro implementations the compiler runs, the specification codec, the
# platform seam of discovery; used only by the api and by the runtime and generator of the same release, never by
# generated code) and the plugin's package `sbt.internal` are excluded; `spi` is not: code that the generator of 1.0
# wrote calls it, so it stays binary compatible like the rest of the api. The runtime is no API; its contract with
# generated code is the ABI, which scripts/verify-abi-compat.ps1 checks (section E: archived ABI 4 modules).
#
# 1. The baselines: the versions in project/compatibility-baselines.txt, which the build reads as well
#    (project/Compatibility.scala; review finding F7 of docs/phase6/freeze.md: a set of published versions). For each,
#    the tag v<version> is built, and its commit is printed. Without the tag:
#    - while this checkout's version (version.sbt) is not above the baseline (1.0.0-SNAPSHOT, or 1.0.0 on the release
#      commit before the tag is set), the baseline is the commit HEAD, and the summary says "no released baseline yet":
#      that proves the wiring, not the freeze;
#    - once the version is above the baseline, the missing tag fails the check: it never compares with itself then.
#    -Baseline names another commit or tag for the newest baseline (a deliberate negative run, for example).
# 2. Each baseline is checked out into a detached worktree; its version.sbt is set to the baseline's version, and api,
#    test kit (JVM and Scala.js rows) and plugin are published from it with publishLocal into the local repository of a
#    scratch Ivy home, never into ~/.ivy2/local. Its sbt runs with a private, empty action cache.
# 3. This checkout's sbt, with the same Ivy home, runs mimaReportBinaryIssues and tastyMiMaReportIssues, which resolve
#    the baselines from that local repository (the real ones from Maven Central once they are published: then
#    -UsePublished skips step 2; the baseline commits are still printed, from the tags).
#
# The check runs with Scala 3.9.0, the version 1.0.0 is published with (SCALA_EE_SCALA_VERSION is cleared for it).
#
# Usage (PowerShell, project root):
#   scripts/verify-compatibility.ps1 [-Evidence <dir>] [-Baseline <commit or tag>] [-IvyHome <dir>] [-UsePublished]
# Every sbt call is one sbt process (`sbt --server -batch`), as in CI. Exit code 0 when every check passes.
param(
  [string]$Evidence = '',
  [string]$Baseline = '',
  [string]$IvyHome = '',
  [switch]$UsePublished
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Ev = if ($Evidence) { $Evidence } else { Join-Path $Root 'target/evidence/compatibility' }
New-Item -ItemType Directory -Force $Ev | Out-Null
$Ev = (Resolve-Path -LiteralPath $Ev).Path
$Summary = Join-Path $Ev 'compatibility-summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary
function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }
$script:Failures = 0
function Result([bool]$Ok, [string]$Text) { if (-not $Ok) { $script:Failures++ }; Add-Line ("{0} {1}" -f $(if ($Ok) { 'PASS' } else { 'FAIL' }), $Text) }

# major.minor.patch of a version, its qualifier (-SNAPSHOT, -RC1) left out.
function Get-VersionCore([string]$Version) {
  if ($Version -notmatch '^(\d+)\.(\d+)\.(\d+)') { throw "not a version: '$Version'" }
  return @([int]$Matches[1], [int]$Matches[2], [int]$Matches[3])
}
# True if $Version is above $Release (by major.minor.patch: 1.0.0-SNAPSHOT and 1.0.0 are not above 1.0.0).
function Test-Above([string]$Version, [string]$Release) {
  $a = Get-VersionCore $Version; $b = Get-VersionCore $Release
  for ($i = 0; $i -lt 3; $i++) { if ($a[$i] -ne $b[$i]) { return $a[$i] -gt $b[$i] } }
  return $false
}

$Baselines = @(Get-Content (Join-Path $Root 'project/compatibility-baselines.txt') | ForEach-Object { $_.Trim() } |
  Where-Object { $_ -and -not $_.StartsWith('#') })
if ($Baselines.Count -eq 0) { throw 'project/compatibility-baselines.txt names no baseline' }
$Newest = $Baselines | Sort-Object { $c = Get-VersionCore $_; '{0:D6}{1:D6}{2:D6}' -f $c[0], $c[1], $c[2] } | Select-Object -Last 1
$versionText = Get-Content -Raw (Join-Path $Root 'version.sbt')
if ($versionText -notmatch 'version\s*:=\s*"([^"]+)"') { throw 'no version in version.sbt' }
$Current = $Matches[1]

$Stamp = Get-Date -Format 'yyyyMMddHHmmss'
if (-not $IvyHome) { $IvyHome = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-compat-ivy-' + $Stamp) }
New-Item -ItemType Directory -Force $IvyHome | Out-Null
$IvyHome = (Resolve-Path -LiteralPath $IvyHome).Path
$userIvy = Join-Path $HOME '.ivy2'
if ($IvyHome.TrimEnd('\', '/') -eq $userIvy.TrimEnd('\', '/')) { throw "-IvyHome must not be the user's Ivy home ($userIvy)" }
$sbtArgs = @('-Dsbt.ivy.home=' + $IvyHome.Replace('\', '/'))

$savedScala = $env:SCALA_EE_SCALA_VERSION
$savedCache = $env:SBT_LOCAL_CACHE
$env:SCALA_EE_SCALA_VERSION = ''
$worktrees = @()
try {
  Add-Line "# verify-compatibility.ps1, $(Get-Date -Format s): this checkout $(git -C $Root rev-parse --short HEAD) ($Root), version $Current, Scala 3.9.0"
  Add-Line "# baselines (project/compatibility-baselines.txt): $($Baselines -join ', ')"
  Add-Line "# scratch Ivy home: $IvyHome"

  $missing = 0
  foreach ($b in $Baselines) {
    $tag = "v$b"
    git -C $Root rev-parse -q --verify "refs/tags/$tag" 2>&1 | Out-Null
    $hasTag = $LASTEXITCODE -eq 0
    $source = $null
    $note = ''
    if ($Baseline -and $b -eq $Newest) { $source = $Baseline; $note = ' (-Baseline)' }
    elseif ($hasTag) { $source = $tag }
    elseif ($UsePublished) { $source = $null }
    elseif (-not (Test-Above $Current $b)) { $source = 'HEAD'; $note = " - no released baseline yet: no tag $tag, and version $Current is not above $b, so the baseline is this checkout's last commit; that proves the wiring, not the freeze" }
    else {
      Result $false "baseline $b`: no tag $tag in this checkout, and version $Current is above it; fetch the tags (git fetch --tags) or run with -UsePublished"
      $missing++
      continue
    }

    if ($UsePublished) {
      $commit = if ($hasTag) { "$tag = $((git -C $Root rev-parse --short "$tag^{commit}").Trim())" } else { "commit unknown: no tag $tag in this checkout" }
      Add-Line "# baseline $b`: the published artifacts (Maven Central); $commit"
      continue
    }

    $baselineCommit = (git -C $Root rev-parse --short "$source^{commit}").Trim()
    Add-Line "# baseline $b built from $source = $baselineCommit ($(git -C $Root log -1 --format=%s $baselineCommit))$note"

    $work = Join-Path ([IO.Path]::GetTempPath()) ("scala-ee-compat-baseline-$b-" + $Stamp)
    git -C $Root worktree add --detach $work $baselineCommit 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "git worktree add $work $baselineCommit failed" }
    $worktrees += $work
    # The version the build resolves the baseline in; a commit before the release carries a -SNAPSHOT one.
    Set-Content -Encoding utf8 (Join-Path $work 'version.sbt') "ThisBuild / version := `"$b`""
    $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ("scala-ee-compat-cache-$b-" + $Stamp)
    Push-Location $work
    try {
      $null = Invoke-SbtCommands -Batch -TimeoutMinutes 40 -SbtArgs $sbtArgs -LogFile (Join-Path $Ev "compatibility-baseline-$b-publish.txt") -Commands `
        'scalaEeReflectionApi/publishLocal; scalaEeReflectionTestkit/publishLocal; scalaEeReflectionApiJS/publishLocal; scalaEeReflectionTestkitJS/publishLocal; sbtScalaEeReflection/publishLocal'
    } finally { Pop-Location }
    $env:SBT_LOCAL_CACHE = $savedCache
    $published = @(Get-ChildItem -Recurse -File (Join-Path $IvyHome 'local/com.anjunar') -Filter '*.jar' -ErrorAction SilentlyContinue |
      Where-Object { $_.FullName -match [regex]::Escape([IO.Path]::DirectorySeparatorChar + $b + [IO.Path]::DirectorySeparatorChar) -and $_.Name -notmatch '-(sources|javadoc)\.jar$' })
    Add-Line "# published baseline $b JARs: $(($published | ForEach-Object Name | Sort-Object) -join ', ')"
    Result ($published.Count -ge 5) "the baseline $b is in the scratch repository ($($published.Count) JARs)"
  }

  if ($missing -gt 0) {
    Add-Line "# the checks were not run: $missing baseline(s) missing"
  } else {
    # One sbt process per check, so that the log of each names its own result.
    $against = $Baselines -join ', '
    $checks = @(
      @('mima-api', 'scalaEeReflectionApi/mimaReportBinaryIssues', "MiMa: scala-ee-reflection-api is binary compatible with $against"),
      @('mima-testkit', 'scalaEeReflectionTestkit/mimaReportBinaryIssues', "MiMa: scala-ee-reflection-testkit is binary compatible with $against"),
      @('mima-plugin', 'sbtScalaEeReflection/mimaReportBinaryIssues', "MiMa: sbt-scala-ee-reflection is binary compatible with $against"),
      @('tasty-api', 'scalaEeReflectionApi/tastyMiMaReportIssues', "TASTy-MiMa: scala-ee-reflection-api is TASTy compatible with $against"),
      @('tasty-testkit', 'scalaEeReflectionTestkit/tastyMiMaReportIssues', "TASTy-MiMa: scala-ee-reflection-testkit is TASTy compatible with $against"),
      @('tasty-api-js', 'scalaEeReflectionApiJS/tastyMiMaReportIssues', "TASTy-MiMa: scala-ee-reflection-api (Scala.js) is TASTy compatible with $against"),
      @('tasty-testkit-js', 'scalaEeReflectionTestkitJS/tastyMiMaReportIssues', "TASTy-MiMa: scala-ee-reflection-testkit (Scala.js) is TASTy compatible with $against"),
      @('tasty-plugin', 'sbtScalaEeReflection/tastyMiMaReportIssues', "TASTy-MiMa: sbt-scala-ee-reflection is TASTy compatible with $against")
    )
    Set-Location $Root
    foreach ($c in $checks) {
      $log = Join-Path $Ev "compatibility-$($c[0]).txt"
      $lines = @(Invoke-SbtCommands -Batch -NoThrow -TimeoutMinutes 20 -SbtArgs $sbtArgs -LogFile $log -Commands $c[1])
      $status = @(Get-Content $log | Where-Object { $_ -match '^sbt .* exit code: ' })
      $ok = $status.Count -gt 0 -and $status[-1] -match 'exit code: 0$'
      # The tools' own verdict lines, so that the summary shows what was compared.
      $detail = @(Get-Content $log | Where-Object { $_ -match 'mima|TASTy|tastyMiMa|binary compatib|Found \d+ issue|incompatib' } | Select-Object -First 6)
      Result $ok "$($c[2]) ($($c[0]); $(if ($status.Count) { $status[-1] } else { 'no exit code' }))"
      $detail | ForEach-Object { Add-Line "    $_" }
    }
  }
}
finally {
  $env:SCALA_EE_SCALA_VERSION = $savedScala
  $env:SBT_LOCAL_CACHE = $savedCache
  Set-Location $Root
  foreach ($w in $worktrees) { git -C $Root worktree remove --force $w 2>&1 | Out-Null }
}

Add-Line "# $(if ($script:Failures -eq 0) { 'all checks passed' } else { "$($script:Failures) check(s) failed" })"
if ($script:Failures -gt 0) { exit 1 }
exit 0
