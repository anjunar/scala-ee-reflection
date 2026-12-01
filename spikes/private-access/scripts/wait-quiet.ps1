# Waits until the machine is quiet: in a 3-second window, all processes together used less than -MaxCores cores
# (CPU seconds per second, summed over every process). WMI's LoadPercentage proved unreliable here (it read 0 to 2 %
# while another session's image builder used about nine cores). Gives up after -Minutes and says so.
#
#   pwsh scripts/wait-quiet.ps1 -MaxCores 1.5 -Minutes 15
param([double]$MaxCores = 1.5, [int]$Minutes = 15)
$end = (Get-Date).AddMinutes($Minutes)
while ($true) {
    $a = @{}; Get-Process | ForEach-Object { if ($_.CPU -ne $null) { $a[$_.Id] = $_.CPU } }
    Start-Sleep -Seconds 3
    $used = 0.0
    Get-Process | ForEach-Object { if ($_.CPU -ne $null -and $a.ContainsKey($_.Id)) { $used += $_.CPU - $a[$_.Id] } }
    $cores = $used / 3.0
    if ($cores -lt $MaxCores) { "quiet: {0:N2} cores busy at {1}" -f $cores, (Get-Date).ToString('HH:mm:ss'); return }
    if ((Get-Date) -gt $end) { "not quiet after $Minutes minutes ({0:N2} cores busy); measuring anyway" -f $cores; return }
}
