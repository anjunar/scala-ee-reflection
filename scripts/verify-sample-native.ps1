# Scala Native (docs/phase6/platforms.md, work item 1; N6: published and linked, no support promise before 1.0): the
# external sample build samples/hello-native consumes the published plugin with one addSbtPlugin line next to the Scala
# Native plugin, and enablePlugins(ScalaNativePlugin, ScalaEeReflectionPlugin) on its project, nothing else.
#
# 1. Publishes the plugin and the framework artifacts of this build locally, for the JVM, Scala.js and Scala Native (as
#    scripts/verify-sample-js.ps1 does).
# 2. Copies samples/hello-native to a fresh temporary directory and runs `nativeLink; run` there in one sbt process, with
#    an empty, private action cache; prints the framework artifacts on the classpath the linker reads.
# 3. Runs the executable and checks the lines: the module found through the generated module list, the described
#    classes, an annotation, a constructor, a property read and written, a method invoked. The same lines as
#    samples/hello-js on Node.js.
#
# Usage (PowerShell, project root):
#   scripts/verify-sample-native.ps1 [-Evidence <dir>] [-SkipPublish] [-IvyHome <dir>] [-ScalaVersion <version>]
# Needs clang (LLVM_BIN, or clang on the PATH). -IvyHome as in scripts/verify-sample.ps1. -ScalaVersion builds the sample
# with another Scala version (its build reads the system property scala.version; work item 3).
param([string]$Evidence = '', [switch]$SkipPublish, [string]$IvyHome = '', [string]$ScalaVersion = '')

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Ev = if ($Evidence) { $Evidence } else { Join-Path $Root 'target/evidence/sample-native' }
New-Item -ItemType Directory -Force $Ev | Out-Null
$Ev = (Resolve-Path -LiteralPath $Ev).Path
if (-not $env:LLVM_BIN -and (Test-Path 'C:/Program Files/LLVM/bin/clang.exe')) { $env:LLVM_BIN = 'C:/Program Files/LLVM/bin' }
$sbtArgs = @()
if ($IvyHome) {
  New-Item -ItemType Directory -Force $IvyHome | Out-Null
  $sbtArgs += '-Dsbt.ivy.home=' + (Resolve-Path -LiteralPath $IvyHome).Path.Replace('\', '/')
}
$publishArgs = $sbtArgs
if ($ScalaVersion) { $sbtArgs += "-Dscala.version=$ScalaVersion" }
# The sample resolves the plugin of this build, the version of version.sbt, through the system property plugin.version:
# its project/plugins.sbt falls back to the latest release, which a snapshot build has not published (CI run
# 47482750332 on 82e99fb, the first commit after the release).
$pluginVersion = [regex]::Match((Get-Content -Raw (Join-Path $Root 'version.sbt')), 'version\s*:=\s*"([^"]+)"').Groups[1].Value
if (-not $pluginVersion) { throw 'Could not read the version from version.sbt' }
$sbtArgs += "-Dplugin.version=$pluginVersion"

Set-Location $Root
if (-not $SkipPublish) {
  $null = Invoke-SbtCommands -Batch -TimeoutMinutes 25 -LogFile (Join-Path $Ev 'sample-native-publish.txt') -SbtArgs $publishArgs -Commands `
    ('scalaEeReflectionApi/publishLocal; scalaEeReflectionRuntime/publishLocal; scalaEeReflectionApiJS/publishLocal; ' +
     'scalaEeReflectionRuntimeJS/publishLocal; scalaEeReflectionApiNative/publishLocal; scalaEeReflectionRuntimeNative/publishLocal; ' +
     'scalaEeReflectionCompiler/publishLocal; sbtScalaEeReflection/publishLocal')
}

$work = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-sample-native-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
Copy-Item -Recurse (Join-Path $Root 'samples/hello-native') $work
$saved = $env:SBT_LOCAL_CACHE
$env:SBT_LOCAL_CACHE = Join-Path $work '.action-cache'
try {
  Set-Location $work
  $lines = Invoke-SbtCommands -Batch -TimeoutMinutes 25 -LogFile (Join-Path $Ev 'sample-native-sbt.txt') -SbtArgs $sbtArgs `
    -Commands 'export Compile / fullClasspath; nativeLink; run'
  # nativeLink writes the executable next to the classes of the project: target/out/native0.5/scala-<v>/hello/hello[.exe].
  $exe = Get-ChildItem -Recurse -File -Path (Join-Path $work 'target/out') |
    Where-Object { $_.Name -eq 'hello' -or $_.Name -eq 'hello.exe' } | Select-Object -First 1
  if (-not $exe) { throw "no executable hello under $work/target/out" }
  $printed = @(& $exe.FullName 2>&1 | ForEach-Object { "$_" })
  $exit = $LASTEXITCODE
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
  'framework on Compile / fullClasspath: api and runtime for Scala Native, nothing else' =
    (($framework -join ',') -eq 'scala-ee-reflection-api_native0.5_3.jar,scala-ee-reflection-runtime_native0.5_3.jar')
  'the nativeLink executable prints the expected lines' = ($exit -eq 0 -and (($printed -join "`n") -eq ($expected -join "`n")))
  'sbt run prints the expected lines' = (@($expected | Where-Object { ($lines -join "`n") -notmatch [regex]::Escape($_) }).Count -eq 0)
}
$summary = @(
  "# verify-sample-native.ps1, $(Get-Date -Format s): samples/hello-native, copied to $work$(if ($ScalaVersion) { ", Scala $ScalaVersion" })",
  "plugins.sbt: $((Get-Content (Join-Path $Root 'samples/hello-native/project/plugins.sbt') | Where-Object { $_ -match 'addSbtPlugin' }) -join ' ')",
  "build.sbt:   $((Get-Content (Join-Path $Root 'samples/hello-native/build.sbt') | Where-Object { $_ -match 'enablePlugins' }).Trim() -join ' ')",
  "framework artifacts on Compile / fullClasspath: $($framework -join ', ')"
) + ($lines | Where-Object { $_ -match 'reflectionGenerate\[|reflectionModuleList\[|Total \(\d+ ms\)|Linking \(' }) +
  @("$($exe.FullName) ($($exe.Length) bytes): exit $exit") + ($printed | ForEach-Object { "  $_" }) +
  ($checks.Keys | ForEach-Object { $(if ($checks[$_]) { 'PASS  ' } else { 'FAIL  ' }) + $_ })
$summary | Set-Content -Encoding utf8 (Join-Path $Ev 'sample-native-summary.txt')
$summary | Out-Host
Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $work
if (@($checks.Values | Where-Object { -not $_ }).Count -gt 0) { exit 1 }
exit 0
