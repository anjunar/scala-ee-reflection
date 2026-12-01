# Runs the checks and the benchmark of the fully optimised Scala.js build on Node.js, -Runs times, each into
# docs/ap0r/q10-evidence/q4-bench-js-<n>.txt. Link first: sbt --client appJS/fullLinkJS
param([int]$Runs = 3)
$spike    = Split-Path -Parent $PSScriptRoot
$evidence = (Resolve-Path (Join-Path $spike '..\..\docs\ap0r\q10-evidence')).Path
$main     = Join-Path $spike 'target\out\sjs1\scala-3.9.0\app\app-opt\main.js'
foreach ($i in 1..$Runs) {
    $started = Get-Date
    $out = & node $main --bench 2>&1 | ForEach-Object { "$_" }
    @("# node target/out/sjs1/scala-3.9.0/app/app-opt/main.js --bench (fullLinkJS, $((Get-Item $main).Length) bytes)", "# started $($started.ToString('yyyy-MM-dd HH:mm:ss')), exit code $LASTEXITCODE", '') + $out |
        Set-Content -Encoding utf8 (Join-Path $evidence "q4-bench-js-$i.txt")
    $out | Select-String 'ns/op|RESULT'
}
