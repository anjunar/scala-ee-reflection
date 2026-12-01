# Builds the JVM app (checks and benchmark) as a native image with exact reachability metadata and without any
# reflection registration (the spike has no META-INF/native-image file), then runs it.
#
#   pwsh scripts/native-image.ps1            # build, then run the checks
#   pwsh scripts/native-image.ps1 -Bench     # also run the benchmark
#
# Writes target/native/q10-app.exe, the builder's output to docs/ap0r/q10-evidence/q5-native-image-build.txt and the
# run to q5-checks-native-image.txt (and q4-bench-native-image.txt). One native build at a time on this machine.
param([switch]$Bench, [switch]$NoBuild)
$ErrorActionPreference = 'Stop'
$spike    = Split-Path -Parent $PSScriptRoot
$evidence = (Resolve-Path (Join-Path $spike '..\..\docs\ap0r\q10-evidence')).Path
$out      = Join-Path $spike 'target\native'
New-Item -ItemType Directory -Force $out | Out-Null
$pattern  = [Regex]::Escape($spike)

function Write-Evidence([string]$Name, [string[]]$Header, [string[]]$Lines) {
    ($Header + '' + ($Lines | ForEach-Object { $_ -replace $pattern, '<spike>' })) | Set-Content -Encoding utf8 (Join-Path $evidence "$Name.txt")
}

if (-not $NoBuild) {
    Push-Location $spike
    try { & sbt --client 'app/writeClasspath' | Out-Null } finally { Pop-Location }
    $cp = (Get-Content (Get-ChildItem -Recurse -Filter classpath.txt (Join-Path $spike 'target\out\jvm') | Select-Object -First 1).FullName -Raw).Trim()
    $options = @('-cp', $cp, '-J-Xmx8g', '--exact-reachability-metadata', '-H:+ReportExceptionStackTraces', '-o', (Join-Path $out 'q10-app'), 'spike.app.Main')
    $argFile = Join-Path $out 'native-image.args'
    ($options | ForEach-Object { '"' + ($_ -replace '\\', '\\' -replace '"', '\"') + '"' }) -join "`n" | Set-Content -Encoding utf8 $argFile
    $started = Get-Date
    $log = & "$env:JAVA_HOME\bin\native-image.cmd" "@$argFile" 2>&1 | ForEach-Object { "$_" }
    $exit = $LASTEXITCODE
    $seconds = ((Get-Date) - $started).TotalSeconds
    Write-Evidence 'q5-native-image-build' @("# native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -o target/native/q10-app spike.app.Main", "# classpath: the JARs of app/writeClasspath; no reachability-metadata.json anywhere on it", "# started $($started.ToString('yyyy-MM-dd HH:mm:ss')), exit code $exit, wall time $([Math]::Round($seconds, 1)) s") $log
    if ($exit -ne 0) { $log | Select-Object -Last 30; throw "native-image failed ($exit)" }
}

$exe  = Join-Path $out 'q10-app.exe'
$size = (Get-Item $exe).Length
$args = @('--probe-reflection', 'ext.OrderRecord'); if ($Bench) { $args = @('--bench') }
$started = Get-Date
$run = & $exe @args 2>&1 | ForEach-Object { "$_" }
$exit = $LASTEXITCODE
$name = if ($Bench) { 'q4-bench-native-image' } else { 'q5-checks-native-image' }
Write-Evidence $name @("# target/native/q10-app.exe $($args -join ' ') ($size bytes)", "# started $($started.ToString('yyyy-MM-dd HH:mm:ss')), exit code $exit") $run
$run
