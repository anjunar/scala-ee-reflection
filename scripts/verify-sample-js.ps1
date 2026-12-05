# Scala.js core, milestone 2 (docs/platforms/scalajs-core.md): the external sample build samples/hello-js consumes the
# published plugin with one addSbtPlugin line next to the Scala.js plugin, and enablePlugins(ScalaJSPlugin,
# ScalaEeReflectionPlugin) on its project, nothing else.
#
# 1. Publishes the plugin and the framework artifacts of this build locally, for the JVM, Scala.js and Scala Native (as
#    scripts/verify-sample.ps1 does).
# 2. Copies samples/hello-js to a fresh temporary directory and runs `fastLinkJS; fullLinkJS; run` there in one sbt
#    process, with an empty, private action cache; prints the framework artifacts on the classpath the linker reads.
# 3. Runs both linker outputs on Node.js and checks the lines: the module found through the generated module list, the
#    described classes, an annotation, a constructor, a property read and written, a method invoked.
#
# Usage (PowerShell, project root):  scripts/verify-sample-js.ps1 [-Evidence <dir>] [-SkipPublish] [-IvyHome <dir>]
# Needs Node.js on the PATH. -IvyHome as in scripts/verify-sample.ps1.
param([string]$Evidence = '', [switch]$SkipPublish, [string]$IvyHome = '', [string]$ScalaVersion = '')

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Ev = if ($Evidence) { $Evidence } else { Join-Path $Root 'target/evidence/sample-js' }
New-Item -ItemType Directory -Force $Ev | Out-Null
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
  $null = Invoke-SbtCommands -Batch -TimeoutMinutes 25 -LogFile (Join-Path $Ev 'sample-js-publish.txt') -SbtArgs $sbtArgs -Commands `
    ('scalaEeReflectionApi/publishLocal; scalaEeReflectionRuntime/publishLocal; scalaEeReflectionApiJS/publishLocal; ' +
     'scalaEeReflectionRuntimeJS/publishLocal; scalaEeReflectionApiNative/publishLocal; scalaEeReflectionRuntimeNative/publishLocal; ' +
     'scalaEeReflectionCompiler/publishLocal; sbtScalaEeReflection/publishLocal')
}

$work = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-sample-js-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
Copy-Item -Recurse (Join-Path $Root 'samples/hello-js') $work
$saved = $env:SBT_LOCAL_CACHE
$env:SBT_LOCAL_CACHE = Join-Path $work '.action-cache'
try {
  Set-Location $work
  $lines = Invoke-SbtCommands -Batch -TimeoutMinutes 20 -LogFile (Join-Path $Ev 'sample-js-sbt.txt') -SbtArgs $runArgs `
    -Commands 'export Compile / fullClasspath; fastLinkJS; fullLinkJS; run'
  $outputs = [ordered]@{}
  foreach ($kind in 'fastopt', 'opt') {
    $main = Get-ChildItem -Recurse -Path (Join-Path $work 'target') -Filter 'main.js' |
      Where-Object { $_.Directory.Name -eq "hello-$kind" } | Select-Object -First 1
    if (-not $main) { throw "no hello-$kind/main.js under $work/target" }
    $printed = @(& node $main.FullName 2>&1 | ForEach-Object { "$_" })
    $outputs[$kind] = [pscustomobject]@{ File = $main.FullName; Size = $main.Length; Exit = $LASTEXITCODE; Lines = $printed }
  }
} finally {
  $env:SBT_LOCAL_CACHE = $saved
  Set-Location $Root
}

$expected = @(
  'modules: hello_hello (ABI 4)',
  'classes: sample.Greeting, sample.Label, sample.Main',
  'annotatedWith[Label]: sample.Greeting greeting',
  'text = Hello',
  'greet = Hi, world!'
)
$classpath = ($lines | Where-Object { $_ -match 'scala-ee-reflection-' } | Select-Object -First 1)
$framework = if ($classpath) { @([regex]::Matches($classpath, 'scala-ee-reflection-[a-z]+_[a-z0-9._]+\.jar') | ForEach-Object { $_.Value } | Sort-Object -Unique) } else { @() }
$checks = [ordered]@{
  'framework on Compile / fullClasspath: api and runtime for Scala.js, nothing else' =
    (($framework -join ',') -eq 'scala-ee-reflection-api_sjs1_3.jar,scala-ee-reflection-runtime_sjs1_3.jar')
  'fastLinkJS output on Node.js prints the expected lines' =
    ($outputs['fastopt'].Exit -eq 0 -and (($outputs['fastopt'].Lines -join "`n") -eq ($expected -join "`n")))
  'fullLinkJS output on Node.js prints the expected lines' =
    ($outputs['opt'].Exit -eq 0 -and (($outputs['opt'].Lines -join "`n") -eq ($expected -join "`n")))
  'sbt run (Node.js) prints the expected lines' =
    (@($expected | Where-Object { ($lines -join "`n") -notmatch [regex]::Escape($_) }).Count -eq 0)
}
$summary = @(
  "# verify-sample-js.ps1, $(Get-Date -Format s): samples/hello-js, copied to $work",
  "plugins.sbt: $((Get-Content (Join-Path $Root 'samples/hello-js/project/plugins.sbt') | Where-Object { $_ -match 'addSbtPlugin' }) -join ' ')",
  "build.sbt:   $((Get-Content (Join-Path $Root 'samples/hello-js/build.sbt') | Where-Object { $_ -match 'enablePlugins' }).Trim() -join ' ')",
  "framework artifacts on Compile / fullClasspath: $($framework -join ', ')"
) + ($lines | Where-Object { $_ -match 'reflectionGenerate\[|reflectionModuleList\[|optimizing' }) +
  ($outputs.Keys | ForEach-Object { "node $($outputs[$_].File) ($($outputs[$_].Size) bytes): exit $($outputs[$_].Exit)"; $outputs[$_].Lines | ForEach-Object { "  $_" } }) +
  ($checks.Keys | ForEach-Object { $(if ($checks[$_]) { 'PASS  ' } else { 'FAIL  ' }) + $_ })
$summary | Set-Content -Encoding utf8 (Join-Path $Ev 'sample-js-summary.txt')
$summary | Out-Host
Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $work
if (@($checks.Values | Where-Object { -not $_ }).Count -gt 0) { exit 1 }
exit 0
