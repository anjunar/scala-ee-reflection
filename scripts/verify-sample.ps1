# Phase 3, milestone 1 (architecture document 19, phase 3): the external sample build samples/hello consumes the
# published plugin with one line in project/plugins.sbt and enablePlugins on its project, nothing else.
#
# 1. Publishes the plugin and the three framework artifacts of this build locally (publishLocal; Ivy local repository,
#    under their own names, which no other artifact uses).
# 2. Copies samples/hello to a fresh temporary directory, so that nothing of this build is near it, and runs `run`
#    there in one sbt process, with an empty, private action cache.
# 3. Checks the program's output: the module found through ServiceLoader, the described classes, a constructor, a
#    property read and written, a method invoked, all through the generated code.
#
# Usage (PowerShell, project root):  scripts/verify-sample.ps1 [-Evidence <dir>] [-SkipPublish]
# Every sbt call is one sbt process (`sbt --server -batch`), as in CI.
param([string]$Evidence = '', [switch]$SkipPublish)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Ev = if ($Evidence) { $Evidence } else { Join-Path $Root 'target/evidence/sample' }
New-Item -ItemType Directory -Force $Ev | Out-Null
# Absolute: the script changes into a temporary copy of the build, where a relative -Evidence path would point (CI
# passes one; the first CI run of phase 3, 46961188734, failed on it).
$Ev = (Resolve-Path -LiteralPath $Ev).Path

Set-Location $Root
if (-not $SkipPublish) {
  $null = Invoke-SbtCommands -Batch -TimeoutMinutes 20 -LogFile (Join-Path $Ev 'sample-publish.txt') -Commands `
    'scalaEeReflectionApi/publishLocal; scalaEeReflectionRuntime/publishLocal; scalaEeReflectionCompiler/publishLocal; sbtScalaEeReflection/publishLocal'
}

$work = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-sample-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
Copy-Item -Recurse (Join-Path $Root 'samples/hello') $work
$saved = $env:SBT_LOCAL_CACHE
$env:SBT_LOCAL_CACHE = Join-Path $work '.action-cache'
try {
  Set-Location $work
  $lines = Invoke-SbtCommands -Batch -TimeoutMinutes 20 -LogFile (Join-Path $Ev 'sample-run.txt') -Commands 'run'
} finally {
  $env:SBT_LOCAL_CACHE = $saved
  Set-Location $Root
}

$text = $lines -join "`n"
$expected = @(
  'modules: hello_hello (ABI 4)',         # organization defaults to the project's normalized name
  'classes: sample.Greeting, sample.Main',
  'text = Hello',
  'greet = Hi, world!'
)
$missing = @($expected | Where-Object { $text -notmatch [regex]::Escape($_) })
$summary = @(
  "# verify-sample.ps1, $(Get-Date -Format s): samples/hello, copied to $work",
  "plugins.sbt: $((Get-Content (Join-Path $Root 'samples/hello/project/plugins.sbt') | Where-Object { $_ -match 'addSbtPlugin' }) -join ' ')",
  "build.sbt:   $((Get-Content (Join-Path $Root 'samples/hello/build.sbt') | Where-Object { $_ -match 'enablePlugins' }) -join ' ')"
) + ($lines | Where-Object { $_ -match '^(\[info\] )?(modules|classes|text|greet) ' -or $_ -match 'reflectionGenerate' }) +
  $(if ($missing.Count -eq 0) { 'PASS: every expected line printed' } else { 'FAIL: missing ' + ($missing -join ' | ') })
$summary | Set-Content -Encoding utf8 (Join-Path $Ev 'sample-summary.txt')
$summary | Out-Host
Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $work
if ($missing.Count -gt 0) { exit 1 }
