param([string[]]$Names, [int]$Rounds = 15, [string]$Out, [string]$Config = 'default', [string]$Root = '<bisect>')
# Scala EE Validation's bench.Cold (the registry, the factory, BBooking first, then Booking, ScheduleEvent, GroupTerms,
# RequirementDraft) in fresh JVMs with -Xms1g -Xmx1g, one per candidate per round, processor affinity 0xFFFF; the order
# of the candidates rotates from round to round (and reverses every other round). Config: default (the JDK's default
# JIT, Graal on Oracle GraalVM) or c2 (-XX:-EnableJVMCI). Writes raw lines and medians to $Out.
$Pkg = 'com.anjunar.scalaee.validation'
$classArgs = @('ours', "$Pkg.bench.BBooking", "$Pkg.tests.Booking", "$Pkg.tests.ScheduleEvent", "$Pkg.tests.GroupTerms", "$Pkg.tests.RequirementDraft")
$jvm = @('-Xms1g', '-Xmx1g')
# c2: -XX:-EnableJVMCI. aot: the default JIT with JDK 25's AOT cache, as Validation ran it (on GraalVM the JVMCI module
# then differs between training and run, and the JVM disables its optimised module handling); aot-c2: the AOT cache with
# -XX:-EnableJVMCI in training and run. The cache is trained once per candidate before the rounds.
if ($Config -eq 'c2' -or $Config -eq 'aot-c2') { $jvm += '-XX:-EnableJVMCI' }
$metrics = 'registry', 'factory', 'BBooking', 'Booking', 'ScheduleEvent', 'GroupTerms', 'RequirementDraft', 'wall'
$data = @{}
foreach ($n in $Names) { $data[$n] = @{}; foreach ($m in $metrics) { $data[$n][$m] = New-Object System.Collections.Generic.List[double] } }
$raw = New-Object System.Collections.Generic.List[string]
$cps = @{}
foreach ($n in $Names) { $cps[$n] = ((Get-Content "$Root\$n\bench-cp.txt") -join '').Trim() }
# A candidate directory may name another main class (main.txt), e.g. the Preload harness in front of bench.Cold.
$mains = @{}
foreach ($n in $Names) { $mains[$n] = if (Test-Path "$Root\$n\main.txt") { (Get-Content "$Root\$n\main.txt" -TotalCount 1).Trim() } else { "$Pkg.bench.Cold" } }
$aot = @{}
foreach ($n in $Names) {
  $aot[$n] = @()
  if ($Config -like 'aot*') {
    $cache = "$Root\$n\bench-$Config.aot"
    Remove-Item $cache -ErrorAction SilentlyContinue
    $trainFile = [System.IO.Path]::GetTempFileName()
    Set-Content -Path $trainFile -Value ((@($jvm) + @("-XX:AOTCacheOutput=$($cache.Replace('\', '/'))", '-cp', $cps[$n].Replace('\', '/'), $mains[$n]) + $classArgs) -join "`n")
    & java "@$trainFile" *> "$Root\$n\aot-train-$Config.txt"
    Remove-Item $trainFile
    "$n trained: $((Get-Item $cache).Length) bytes"
    $aot[$n] = @("-XX:AOTCache=$($cache.Replace('\', '/'))")
  }
}
for ($r = 0; $r -lt $Rounds; $r++) {
  $k = $r % $Names.Count
  $order = @($Names[$k..($Names.Count - 1)]) + @(if ($k -gt 0) { $Names[0..($k - 1)] })
  if ($r % 2 -eq 1) { [array]::Reverse($order) }
  foreach ($n in $order) {
    $argFile = [System.IO.Path]::GetTempFileName()
    $extra = if (Test-Path "$Root\$n\jvm.txt") { @(Get-Content "$Root\$n\jvm.txt" | Where-Object { $_.Trim() }) } else { @() }
    $quoted = @($jvm) + $extra + $aot[$n] + @('-cp', $cps[$n].Replace('\', '/'), $mains[$n]) + $classArgs
    Set-Content -Path $argFile -Value ($quoted -join "`n")
    $outFile = $argFile + '.out'
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $p = Start-Process -FilePath 'java' -ArgumentList "@$argFile" -NoNewWindow -PassThru -RedirectStandardOutput $outFile -RedirectStandardError ($outFile + '.err')
    $p.ProcessorAffinity = [IntPtr]0xFFFF
    $p.WaitForExit()
    $wall = $sw.Elapsed.TotalMilliseconds
    $text = Get-Content $outFile -Raw
    foreach ($line in ($text -split "`r?`n")) { if ($line) { $raw.Add("$n r$($r + 1) $line") } }
    $raw.Add("$n r$($r + 1) wall $([math]::Round($wall)) ms exit $($p.ExitCode)")
    $mm = [regex]::Match($text, 'start registry ([\d.]+) factory ([\d.]+) ms')
    if ($mm.Success) { $data[$n]['registry'].Add([double]$mm.Groups[1].Value); $data[$n]['factory'].Add([double]$mm.Groups[2].Value) }
    foreach ($c in 'BBooking', 'Booking', 'ScheduleEvent', 'GroupTerms', 'RequirementDraft') {
      $cm = [regex]::Match($text, "(first|next) $c ([\d.]+) ms")
      if ($cm.Success) { $data[$n][$c].Add([double]$cm.Groups[2].Value) }
    }
    $data[$n]['wall'].Add($wall)
    if ($p.ExitCode -ne 0) { Copy-Item ($outFile + '.err') "<bisect>\last-err.txt"; Copy-Item $argFile "<bisect>\last-args.txt" }; Remove-Item $argFile, $outFile, ($outFile + '.err') -ErrorAction SilentlyContinue
  }
}
function Get-Median($xs) { $s = @($xs | Sort-Object); $c = $s.Count; if ($c -eq 0) { return [double]::NaN }; if ($c % 2) { $s[($c - 1) / 2] } else { ($s[$c / 2 - 1] + $s[$c / 2]) / 2 } }
function Get-Q($xs, $q) { $s = @($xs | Sort-Object); $s[[int][math]::Floor(($s.Count - 1) * $q)] }
$header = "# Validation bench.Cold, $Rounds rounds, config $Config, -Xms1g -Xmx1g, affinity 0xFFFF, order rotating; $(Get-Date -Format s)"
$info = foreach ($n in $Names) { (Get-Content "$Root\$n\info.txt" -TotalCount 1) }
$table = @(('| Median ms (IQR) | ' + ($Names -join ' | ') + ' |'), ('|---|' + (($Names | ForEach-Object { '---:' }) -join '|') + '|'))
foreach ($m in $metrics) {
  $cells = foreach ($n in $Names) { $xs = $data[$n][$m]; '{0:N2} ({1:N2} to {2:N2})' -f (Get-Median $xs), (Get-Q $xs 0.25), (Get-Q $xs 0.75) }
  $table += "| $m | " + ($cells -join ' | ') + ' |'
}
Set-Content -Path $Out -Value (@($header) + $info + @('') + $table + @('') + $raw)
$table
