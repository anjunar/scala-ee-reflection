# 6c (docs/phase6/freeze.md, work item 4; docs/guide/compatibility.md): binary (MiMa) and TASTy (TASTy-MiMa)
# compatibility of this build with the release 1.0.0.
#
# Checked: the api and the test kit (JVM rows; MiMa and TASTy-MiMa) and the sbt plugin (MiMa). The api's package
# `internal` (macro implementations the compiler runs, the platform seam of discovery; used only by the api and by the
# runtime and generator of the same release, never by generated code) is excluded; `spi` is not: code that the generator
# of 1.0 wrote calls it, so it stays binary compatible like the rest of the api. The runtime is no API; its contract with
# generated code is the ABI, which scripts/verify-abi-compat.ps1 checks (section E: archived ABI 4 modules).
#
# 1. The baseline: the tag v1.0.0 when the checkout has it, else the commit HEAD (until the owner publishes 1.0.0 and
#    sets the tag, the check compares the working tree with its own last commit; that proves the wiring, not the
#    freeze). -Baseline names another commit or tag.
# 2. The baseline is checked out into a detached worktree; its version.sbt is set to 1.0.0 (the version the build
#    resolves the baseline in: compatibilityBaseline in build.sbt), and api, test kit and plugin are published from it
#    with publishLocal into the local repository of a scratch Ivy home, never into ~/.ivy2/local. Its sbt runs with a
#    private, empty action cache.
# 3. This checkout's sbt, with the same Ivy home, runs mimaReportBinaryIssues and tastyMiMaReportIssues, which resolve
#    the baseline from that local repository (the real one from Maven Central once 1.0.0 is published: then
#    -UsePublished skips steps 1 and 2).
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

$BaselineVersion = '1.0.0'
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
$work = $null
try {
  Add-Line "# verify-compatibility.ps1, $(Get-Date -Format s): this checkout $(git -C $Root rev-parse --short HEAD) ($Root), Scala 3.9.0"
  Add-Line "# scratch Ivy home: $IvyHome"

  if (-not $UsePublished) {
    if (-not $Baseline) {
      git -C $Root rev-parse -q --verify 'refs/tags/v1.0.0' 2>&1 | Out-Null
      $Baseline = if ($LASTEXITCODE -eq 0) { 'v1.0.0' } else { 'HEAD' }
    }
    $baselineCommit = (git -C $Root rev-parse --short "$Baseline^{commit}").Trim()
    Add-Line "# baseline $BaselineVersion built from $Baseline ($baselineCommit $(git -C $Root log -1 --format=%s $baselineCommit))"
    if ($Baseline -eq 'HEAD') { Add-Line '# no tag v1.0.0 yet: the baseline is the last commit of this checkout' }

    $work = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-compat-baseline-' + $Stamp)
    git -C $Root worktree add --detach $work $baselineCommit 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "git worktree add $work $baselineCommit failed" }
    # The version the build resolves the baseline in; a commit after 1.0.0 carries a later one.
    Set-Content -Encoding utf8 (Join-Path $work 'version.sbt') "ThisBuild / version := `"$BaselineVersion`""
    $env:SBT_LOCAL_CACHE = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-compat-cache-' + $Stamp)
    Push-Location $work
    try {
      $null = Invoke-SbtCommands -Batch -TimeoutMinutes 30 -SbtArgs $sbtArgs -LogFile (Join-Path $Ev 'compatibility-baseline-publish.txt') -Commands `
        'scalaEeReflectionApi/publishLocal; scalaEeReflectionTestkit/publishLocal; sbtScalaEeReflection/publishLocal'
    } finally { Pop-Location }
    $env:SBT_LOCAL_CACHE = $savedCache
    $published = @(Get-ChildItem -Recurse -File (Join-Path $IvyHome 'local/com.anjunar') -Filter '*.jar' -ErrorAction SilentlyContinue |
      Where-Object { $_.FullName -match [regex]::Escape($BaselineVersion) -and $_.Name -notmatch '-(sources|javadoc)\.jar$' })
    Add-Line "# published baseline JARs: $(($published | ForEach-Object Name | Sort-Object) -join ', ')"
    Result ($published.Count -ge 3) "the baseline $BaselineVersion is in the scratch repository ($($published.Count) JARs)"
  } else {
    Add-Line "# -UsePublished: the baseline $BaselineVersion is resolved from the configured repositories (Maven Central)"
  }

  # One sbt process per check, so that the log of each names its own result.
  $checks = @(
    @('mima-api', 'scalaEeReflectionApi/mimaReportBinaryIssues', 'MiMa: scala-ee-reflection-api is binary compatible with 1.0.0'),
    @('mima-testkit', 'scalaEeReflectionTestkit/mimaReportBinaryIssues', 'MiMa: scala-ee-reflection-testkit is binary compatible with 1.0.0'),
    @('mima-plugin', 'sbtScalaEeReflection/mimaReportBinaryIssues', 'MiMa: sbt-scala-ee-reflection is binary compatible with 1.0.0'),
    @('tasty-api', 'scalaEeReflectionApi/tastyMiMaReportIssues', 'TASTy-MiMa: scala-ee-reflection-api is TASTy compatible with 1.0.0'),
    @('tasty-testkit', 'scalaEeReflectionTestkit/tastyMiMaReportIssues', 'TASTy-MiMa: scala-ee-reflection-testkit is TASTy compatible with 1.0.0')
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
finally {
  $env:SCALA_EE_SCALA_VERSION = $savedScala
  $env:SBT_LOCAL_CACHE = $savedCache
  Set-Location $Root
  if ($work) { git -C $Root worktree remove --force $work 2>&1 | Out-Null }
}

Add-Line "# $(if ($script:Failures -eq 0) { 'all checks passed' } else { "$($script:Failures) check(s) failed" })"
if ($script:Failures -gt 0) { exit 1 }
exit 0
