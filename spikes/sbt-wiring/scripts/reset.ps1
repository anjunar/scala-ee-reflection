# Shuts the spike's sbt server down and deletes every piece of build state of the spike:
# target directories, the metabuild's target, BSP files and the spike-local action cache.
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$env:SBT_LOCAL_CACHE = Join-Path $root '.sbt-cache'
& sbt --client shutdown 2>&1 | Out-Null
$dirs = 'target', 'project/target', 'project/project', '.bsp', '.sbt-cache'
for ($i = 0; $i -lt 30; $i++) {
  foreach ($d in $dirs) {
    if (Test-Path $d) { try { Remove-Item -Recurse -Force $d -ErrorAction Stop } catch {} }
  }
  if (-not ($dirs | Where-Object { Test-Path $_ })) { "reset done"; exit 0 }
  Start-Sleep -Seconds 1
}
"reset FAILED: $($dirs | Where-Object { Test-Path $_ })"
exit 1
