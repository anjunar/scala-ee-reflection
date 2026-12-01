# Samples the machine's CPU load every 2 seconds while benchmarks run, as the AP0-R prototype did (its 5.1, "Load"):
# total load and the processes that used the most CPU time in the interval. Stops after -Minutes.
#
#   pwsh scripts/load-timeline.ps1 -Minutes 20 -Out ../../docs/ap0r/q10-evidence/q4-load-timeline.txt
param([int]$Minutes = 20, [Parameter(Mandatory = $true)][string]$Out)
$end  = (Get-Date).AddMinutes($Minutes)
$prev = @{}
Get-Process | ForEach-Object { if ($_.CPU -ne $null) { $prev[$_.Id] = $_.CPU } }
"# time, total CPU load %, then the three processes with most CPU seconds in the last 2 s (28 logical CPUs)" | Set-Content -Encoding utf8 $Out
while ((Get-Date) -lt $end) {
    Start-Sleep -Seconds 2
    $load = (Get-CimInstance Win32_Processor | Measure-Object -Property LoadPercentage -Average).Average
    $now  = @{}
    $top  = Get-Process | ForEach-Object {
        if ($_.CPU -ne $null) {
            $now[$_.Id] = $_.CPU
            $d = if ($prev.ContainsKey($_.Id)) { $_.CPU - $prev[$_.Id] } else { $_.CPU }
            [pscustomobject]@{ Name = $_.ProcessName; Id = $_.Id; D = $d }
        }
    } | Sort-Object D -Descending | Select-Object -First 3
    $prev = $now
    $line = (Get-Date).ToString('HH:mm:ss') + "  " + ('{0,3}' -f $load) + "%  " + (($top | ForEach-Object { '{0}({1}) {2:N1}s' -f $_.Name, $_.Id, $_.D }) -join ', ')
    Add-Content -Encoding utf8 $Out $line
}
