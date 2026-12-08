# The Anjunar stack plan's A-R5 (Reflection's generator at the stack's shape) and CDI's A-C5 (the bootstrap at about
# 60 modules), on the synthetic build of generate.mjs. Three trees: $Plugins (generate.mjs <dir>), $Plain
# (generate.mjs <dir> --plain) and $Fork (generate.mjs <dir> --fork). Each round, in turn for each tree, each in its own
# sbt server, shut down before and after, with a fresh SBT_LOCAL_CACHE (sbt 2 replays cached results):
#
#   1. clean; compile                       a clean compilation of the 58 modules
#   2. a body change in platform-jvm        PlatformHelper1.normalize, no change of the API; compile
#   3. a public member in user-domain       UserEntity1.extra; compile
#   4. both changes undone; compile
#   5. (not plain) stack-server/run         cdiValidate, then Main: five bootstraps in one forked JVM
#
# -Only names the trees to run (default all three, in that order); -CleanOnly runs step 1 only.
#
# On the P-cores (affinity 0xFFFF, inherited by sbt and its forks). Holds IdeaProjects\LOADRUN.lock for the whole run.
param([Parameter(Mandatory)] [string]$Plugins, [Parameter(Mandatory)] [string]$Plain, [Parameter(Mandatory)] [string]$Fork,
      [Parameter(Mandatory)] [string]$Out,
      [int]$Rounds = 3, [string]$Label = 'A-R5 and A-C5', [string[]]$Only = @('plugins', 'plain', 'fork'),
      [switch]$CleanOnly)
$ErrorActionPreference = 'Stop'
$lock = 'C:\Users\Patrick\IdeaProjects\LOADRUN.lock'
if (Test-Path $lock) { throw "LOADRUN.lock exists: $(Get-Content $lock -Raw)" }
"Anjunar-Stack-Plan thread (Reflection A-R5 and CDI A-C5: sbt compiles and CDI bootstraps of a synthetic 58-module build, $Label), $Rounds round(s), started $(Get-Date -Format o)" | Set-Content $lock
$utf8 = New-Object System.Text.UTF8Encoding($false)

function Set-Source([string]$file, [string]$from, [string]$to) {
  $t = [IO.File]::ReadAllText($file)
  $n = ([regex]::Matches($t, [regex]::Escape($from))).Count
  if ($n -ne 1) { throw "expected one '$from' in $file, found $n" }
  [IO.File]::WriteAllText($file, $t.Replace($from, $to), $utf8)
}

function Invoke-Sbt([string]$dir, [string]$cmd, [string]$log, [string]$what) {
  Push-Location $dir
  try {
    $w = [Diagnostics.Stopwatch]::StartNew()
    sbt --server -batch $cmd *> $log
    $w.Stop()
    $line = "{0} {1}: exit {2}, wall {3:N1} s, {4}" -f $what, $cmd, $LASTEXITCODE, $w.Elapsed.TotalSeconds, (Get-Date -Format o)
    $line | Tee-Object -Append "$Out\run.txt"
  } finally { Pop-Location }
}

function Stop-Sbt([string]$dir) { Push-Location $dir; try { sbt --server -batch shutdown *> $null } finally { Pop-Location } }

try {
  [Diagnostics.Process]::GetCurrentProcess().ProcessorAffinity = [IntPtr]0xFFFF
  New-Item -ItemType Directory -Force $Out | Out-Null
  "processors: $([Environment]::ProcessorCount), affinity 0x{0:X}, java: {1}" -f [Diagnostics.Process]::GetCurrentProcess().ProcessorAffinity.ToInt64(), ((cmd /c "java -version 2>&1") -join ' | ') | Tee-Object -Append "$Out\run.txt"
  $all = @{ plugins = $Plugins; plain = $Plain; fork = $Fork }
  $trees = [ordered]@{}
  foreach ($k in ($Only -split ',')) { $trees[$k] = $all[$k] }
  foreach ($dir in $trees.Values) { Stop-Sbt $dir }
  for ($r = 1; $r -le $Rounds; $r++) {
    foreach ($k in $trees.Keys) {
      $dir = $trees[$k]
      $helper = Join-Path $dir 'platform\jvm\src\main\scala\stack\platform\jvm\PlatformHelper1.scala'
      $entity = Join-Path $dir 'features\user\domain\src\main\scala\stack\user\domain\UserEntity1.scala'
      $env:SBT_LOCAL_CACHE = Join-Path $Out "cache-$k-$r"
      Invoke-Sbt $dir 'clean; compile' "$Out\$k-$r-1-clean.log" "round $r $k 1 clean"
      if ($CleanOnly) { Stop-Sbt $dir; Remove-Item -Recurse -Force $env:SBT_LOCAL_CACHE -ErrorAction SilentlyContinue; continue }
      Set-Source $helper 'def normalize(s: String): String = s.trim.toLowerCase' 'def normalize(s: String): String = s.strip.toLowerCase'
      Invoke-Sbt $dir 'compile' "$Out\$k-$r-2-body.log" "round $r $k 2 body change in platform-jvm"
      Set-Source $entity '  def label: String' "  def extra: Int = 1`n`n  def label: String"
      Invoke-Sbt $dir 'compile' "$Out\$k-$r-3-member.log" "round $r $k 3 public member in user-domain"
      Set-Source $helper 'def normalize(s: String): String = s.strip.toLowerCase' 'def normalize(s: String): String = s.trim.toLowerCase'
      Set-Source $entity "  def extra: Int = 1`n`n  def label: String" '  def label: String'
      Invoke-Sbt $dir 'compile' "$Out\$k-$r-4-undo.log" "round $r $k 4 both undone"
      if ($k -ne 'plain') { Invoke-Sbt $dir 'stack-server/run' "$Out\$k-$r-5-run.log" "round $r $k 5 run" }
      Stop-Sbt $dir
      Remove-Item -Recurse -Force $env:SBT_LOCAL_CACHE -ErrorAction SilentlyContinue
    }
  }
} finally {
  Remove-Item $lock -ErrorAction SilentlyContinue
  "lock released $(Get-Date -Format o)" | Tee-Object -Append "$Out\run.txt"
}
