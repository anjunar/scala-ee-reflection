# Runs one sbt command through the thin client in this build and writes its output, without the launcher's JVM
# warnings and with this spike's absolute path replaced by <spike>, to docs/ap0r/q10-evidence/<Name>.txt.
#
#   pwsh scripts/record.ps1 -Name app-checks-jvm -Command "app/run"
#
# Scala Native needs clang: start the sbt server from a shell with LLVM_BIN set (README.md).
param(
    [Parameter(Mandatory = $true)][string]$Name,
    [Parameter(Mandatory = $true)][string]$Command
)
$spike    = Split-Path -Parent $PSScriptRoot
$evidence = Join-Path $spike '..\..\docs\ap0r\q10-evidence' | Resolve-Path
Push-Location $spike
try {
    $started = Get-Date
    $lines = & sbt --client $Command 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -notmatch '^WARNING' }
    $exit = $LASTEXITCODE
} finally {
    Pop-Location
}
$pattern = [Regex]::Escape($spike)
$text = @("# sbt --client `"$Command`"", "# started $($started.ToString('yyyy-MM-dd HH:mm:ss')), exit code $exit", '') +
        ($lines | ForEach-Object { $_ -replace $pattern, '<spike>' })
$file = Join-Path $evidence "$Name.txt"
$text | Set-Content -Encoding utf8 $file
$text
