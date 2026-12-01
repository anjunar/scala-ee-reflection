$ErrorActionPreference = 'Continue'
Set-Location $PSScriptRoot
$cp = (& scala-cli compile src --server=false --print-class-path 2>$null | Select-Object -Last 1).Trim()
"classpath entries: " + ($cp -split ';').Count
foreach ($b in @(@{n='a'; cp=$cp}, @{n='b'; cp="$cp;$PSScriptRoot\meta-b"})) {
  $t0 = Get-Date
  $out = & native-image -J-Xmx6g --exact-reachability-metadata -H:+ReportExceptionStackTraces -cp $b.cp poc.Main -o "poc-$($b.n)" 2>&1 | ForEach-Object { "$_" }
  "=== build $($b.n): exit=$LASTEXITCODE  seconds=" + [int]((Get-Date) - $t0).TotalSeconds
  $out | Select-String -Pattern 'Warning|Error|error:|proxy|Proxy|registered for reflection|executable,' | ForEach-Object { "   | " + $_.Line.Trim() } | Select-Object -First 15
  if (Test-Path ".\poc-$($b.n).exe") {
    "   size MiB = " + [math]::Round((Get-Item ".\poc-$($b.n).exe").Length / 1MB, 2)
    foreach ($m in 'const','dyn','dyn-single','targetless','bench') {
      "--- native build $($b.n), mode $m"
      & ".\poc-$($b.n).exe" $m 2>&1 | ForEach-Object { "$_" } | Select-Object -First 30
      "    (exit=$LASTEXITCODE)"
    }
  }
}
