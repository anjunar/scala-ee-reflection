# Phase 3, milestone 1 (architecture document 19, phase 3): the external sample build samples/hello consumes the
# published plugin with one line in project/plugins.sbt and enablePlugins on its project, nothing else.
#
# 1. Publishes the plugin and the framework artifacts of this build locally (publishLocal; Ivy local repository, under
#    their own names, which no other artifact uses): api and runtime for the JVM, Scala.js and Scala Native
#    (docs/platforms/scalajs-core.md, milestone 1), and the generator.
# 2. Copies samples/hello to a fresh temporary directory, so that nothing of this build is near it, and runs `run`
#    there in one sbt process, with an empty, private action cache.
# 3. Checks the program's output: the module found through ServiceLoader, the described classes, a constructor, a
#    property read and written, a method invoked, all through the generated code.
#
# Usage (PowerShell, project root):  scripts/verify-sample.ps1 [-Evidence <dir>] [-SkipPublish] [-IvyHome <dir>]
# Every sbt call is one sbt process (`sbt --server -batch`), as in CI. -IvyHome publishes into, and resolves from, the
# local repository of that Ivy home instead of the default one (~/.ivy2/local), for both builds.
param([string]$Evidence = '', [switch]$SkipPublish, [string]$IvyHome = '', [string]$ScalaVersion = '')

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Ev = if ($Evidence) { $Evidence } else { Join-Path $Root 'target/evidence/sample' }
New-Item -ItemType Directory -Force $Ev | Out-Null
# Absolute: the script changes into a temporary copy of the build, where a relative -Evidence path would point (CI
# passes one; the first CI run of phase 3, 46961188734, failed on it).
$Ev = (Resolve-Path -LiteralPath $Ev).Path
$sbtArgs = @()
if ($IvyHome) {
  New-Item -ItemType Directory -Force $IvyHome | Out-Null
  $sbtArgs = @('-Dsbt.ivy.home=' + (Resolve-Path -LiteralPath $IvyHome).Path.Replace('\', '/'))
}

# -ScalaVersion: the sample compiles with another Scala version (its build reads the system property scala.version;
# docs/phase6/platforms.md, work item 3). The publish step keeps the arguments without it.
$runArgs = @($sbtArgs)
if ($ScalaVersion) { $runArgs += "-Dscala.version=$ScalaVersion" }
# The sample resolves the plugin of this build, the version of version.sbt, through the system property plugin.version:
# its project/plugins.sbt falls back to the latest release, which a snapshot build has not published (CI run
# 47482750332 on 82e99fb, the first commit after the release).
$pluginVersion = [regex]::Match((Get-Content -Raw (Join-Path $Root 'version.sbt')), 'version\s*:=\s*"([^"]+)"').Groups[1].Value
if (-not $pluginVersion) { throw 'Could not read the version from version.sbt' }
$runArgs += "-Dplugin.version=$pluginVersion"
Set-Location $Root
if (-not $SkipPublish) {
  $null = Invoke-SbtCommands -Batch -TimeoutMinutes 25 -LogFile (Join-Path $Ev 'sample-publish.txt') -SbtArgs $sbtArgs -Commands `
    ('scalaEeReflectionApi/publishLocal; scalaEeReflectionRuntime/publishLocal; scalaEeReflectionApiJS/publishLocal; ' +
     'scalaEeReflectionRuntimeJS/publishLocal; scalaEeReflectionApiNative/publishLocal; scalaEeReflectionRuntimeNative/publishLocal; ' +
     'scalaEeReflectionCompiler/publishLocal; sbtScalaEeReflection/publishLocal')
}

$work = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-sample-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
Copy-Item -Recurse (Join-Path $Root 'samples/hello') $work
$saved = $env:SBT_LOCAL_CACHE
$env:SBT_LOCAL_CACHE = Join-Path $work '.action-cache'
try {
  Set-Location $work
  $lines = Invoke-SbtCommands -Batch -TimeoutMinutes 20 -LogFile (Join-Path $Ev 'sample-run.txt') -SbtArgs $runArgs -Commands 'run'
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
exit 0
