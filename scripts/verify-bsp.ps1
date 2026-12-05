# Phase 3, milestone 5 (A-11): what an IDE that imports the build through BSP (Build Server Protocol) sees of the plugin.
# Copies samples/hello to a fresh directory, runs `sbt bspConfig` there (the connection file an IDE reads), starts the
# BSP server from that file as an IDE does and asks it for the build targets, their sources and resources, and a compile
# of every target (scripts/BspProbe.java). The exchange and the summary go to the evidence directory.
#
# Usage (PowerShell, project root):  scripts/verify-bsp.ps1 [-Evidence <dir>] [-SkipPublish]
# Needs the plugin published locally (scripts/verify-sample.ps1 or the scripted tests do that; without -SkipPublish this
# script does it). The BSP server started for the probe is shut down at the end.
param([string]$Evidence = '', [switch]$SkipPublish)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'SbtClient.ps1')
$Ev = if ($Evidence) { $Evidence } else { Join-Path $Root 'target/evidence/bsp' }
New-Item -ItemType Directory -Force $Ev | Out-Null
# Absolute: the script changes into a temporary copy of the build, where a relative -Evidence path would point (the same
# fault in verify-sample.ps1 failed the first CI run of phase 3, 46961188734).
$Ev = (Resolve-Path -LiteralPath $Ev).Path

Set-Location $Root
if (-not $SkipPublish) {
  $null = Invoke-SbtCommands -Batch -TimeoutMinutes 20 -LogFile (Join-Path $Ev 'bsp-publish.txt') -Commands `
    'scalaEeReflectionApi/publishLocal; scalaEeReflectionRuntime/publishLocal; scalaEeReflectionCompiler/publishLocal; sbtScalaEeReflection/publishLocal'
}

$work = Join-Path ([IO.Path]::GetTempPath()) ('scala-ee-bsp-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
Copy-Item -Recurse (Join-Path $Root 'samples/hello') $work
# The copy resolves the plugin of this build, the version of version.sbt. The sample's project/plugins.sbt falls back to
# the latest release, which a snapshot build has not published, and the BSP server that the probe starts from the
# connection file gets no system property plugin.version: so the copy's fallback is set to this build's version.
$pluginVersion = [regex]::Match((Get-Content -Raw (Join-Path $Root 'version.sbt')), 'version\s*:=\s*"([^"]+)"').Groups[1].Value
if (-not $pluginVersion) { throw 'Could not read the version from version.sbt' }
$pluginsSbt = Join-Path $work 'project/plugins.sbt'
$pluginsText = (Get-Content -Raw $pluginsSbt) -replace 'getOrElse\("plugin\.version", "[^"]*"\)', "getOrElse(`"plugin.version`", `"$pluginVersion`")"
[IO.File]::WriteAllText($pluginsSbt, $pluginsText)
$saved = $env:SBT_LOCAL_CACHE
$env:SBT_LOCAL_CACHE = Join-Path $work '.action-cache'
try {
  Set-Location $work
  $null = Invoke-SbtCommands -Batch -TimeoutMinutes 10 -LogFile (Join-Path $Ev 'bsp-config.txt') -Commands 'bspConfig'
  $probe = & java (Join-Path $Root 'scripts/BspProbe.java') $work (Join-Path $Ev 'bsp-exchange.txt') 2>&1
  $code = $LASTEXITCODE
} finally {
  Stop-SbtServer (Join-Path $Ev 'bsp-shutdown.txt')
  $env:SBT_LOCAL_CACHE = $saved
  Set-Location $Root
}
$summary = @("# verify-bsp.ps1, $(Get-Date -Format s): samples/hello copied to $work; probe exit code $code") + ($probe | ForEach-Object { "$_" })
$summary | Set-Content -Encoding utf8 (Join-Path $Ev 'bsp-summary.txt')
$summary | Out-Host
Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $work
if ($code -ne 0) { exit 1 }
