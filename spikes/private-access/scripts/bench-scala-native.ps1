# Links the app as a Scala Native executable and runs its benchmark -Runs times, each after waiting for a quiet
# machine, into docs/ap0r/q10-evidence/q4-bench-scala-native-<n>.txt.
#
# The optimisation mode comes from Scala Native's own discovery (SCALANATIVE_MODE): start the sbt server from a shell
# with $env:SCALANATIVE_MODE = 'release-fast' and $env:LLVM_BIN = 'C:\Program Files\LLVM\bin'.
param([int]$Runs = 3)
$spike    = Split-Path -Parent $PSScriptRoot
$evidence = (Resolve-Path (Join-Path $spike '..\..\docs\ap0r\q10-evidence')).Path
Push-Location $spike
try { $link = & sbt --client 'appNative/nativeLink' 2>&1 | ForEach-Object { "$_" } } finally { Pop-Location }
$link | Select-String 'Optimizing|Linking native|Total|error'
$exe = Get-Item (Join-Path $spike 'target\out\native0.5\scala-3.9.0\app\app.exe')
$mode = ($link | Select-String 'Optimizing \((.*)\)' | Select-Object -First 1).Matches.Groups[1].Value
foreach ($i in 1..$Runs) {
    $quiet = & (Join-Path $PSScriptRoot 'wait-quiet.ps1') -MaxCores 6 -Minutes 3
    $started = Get-Date
    $out = & $exe.FullName --bench 2>&1 | ForEach-Object { "$_" }
    @("# $($exe.Name) --bench (Scala Native, optimiser: $mode, $($exe.Length) bytes)", "# machine before the run: $quiet", "# started $($started.ToString('yyyy-MM-dd HH:mm:ss')), exit code $LASTEXITCODE", '') + $out |
        Set-Content -Encoding utf8 (Join-Path $evidence "q4-bench-scala-native-$i.txt")
    $out | Select-String '\(b\) hydrate|\(a\) hydrate'
}
