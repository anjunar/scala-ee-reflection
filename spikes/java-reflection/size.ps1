# Part 3 of the AP0-R pre-study: executable size of the synthetic module (scripts/GenerateSynthetic.java, read-only)
# with and without the generated registrations and metadata resources. One native build at a time.
#   baseline       size program + runtime + synthetic classes; no metadata, no registrations
#   resources      + module index and per-class metadata resources (registered), no reflection registrations
#   registrations  + reflection registrations of every member, no resources
#   full           both: variant B as the conformance image uses it
param([int]$Count = 1000, [string[]]$Variants = @('baseline', 'resources', 'registrations', 'full'))
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$out = Join-Path $PSScriptRoot 'out'
$size = Join-Path $out 'size'
New-Item -ItemType Directory -Force $size | Out-Null

& java ../../scripts/GenerateSynthetic.java synthetic/src $Count
Remove-Item -Recurse -Force out/synthetic-classes -ErrorAction SilentlyContinue
$t0 = Get-Date
& scala-cli compile synthetic --server=false -d out/synthetic-classes
if ($LASTEXITCODE) { throw 'compile synthetic failed' }
"compile synthetic: " + [int]((Get-Date) - $t0).TotalSeconds + " s, " + (Get-ChildItem out/synthetic-classes -Recurse -Filter *.class).Count + " class files"

$gen = @{
  resources     = @('--no-registrations')
  registrations = @('--no-resources', '--no-class-resources')
  full          = @()
}
foreach ($v in 'resources', 'registrations', 'full') {
  if ($Variants -notcontains $v) { continue }
  $genArgs = @('synth', 'out/synthetic-classes', "out/size/$v/res", "out/size/$v/report", 'verifier/Verify.java') + $gen[$v]
  Remove-Item -Recurse -Force "out/size/$v" -ErrorAction SilentlyContinue
  & scala-cli run generator --server=false -- @genArgs 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -match '^(generator|verifier)' }
}
foreach ($v in $Variants) {
  $dir = Join-Path $size $v
  New-Item -ItemType Directory -Force $dir | Out-Null
  if ($v -eq 'baseline') { & jar --create --file "$dir/synthetic.jar" -C out/synthetic-classes . }
  else { & jar --create --file "$dir/synthetic.jar" -C out/synthetic-classes . -C "out/size/$v/res" . }
}

& scala-cli compile sizeapp runtime --server=false
$appCp = (& scala-cli compile sizeapp runtime --server=false --print-class-path | Select-Object -Last 1).Trim()

$rows = @()
foreach ($v in $Variants) {
  $dir = Join-Path $size $v
  $cp = "$appCp;$dir\synthetic.jar"
  Push-Location $dir
  try {
    $t0 = Get-Date
    & native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -cp $cp sizeapp.SizeMain -o image 2>&1 | ForEach-Object { "$_" } | Set-Content build.txt
    $secs = [int]((Get-Date) - $t0).TotalSeconds
    $log = Get-Content build.txt
    $run = & .\image.exe 2>&1 | ForEach-Object { "$_" }
    $run | Set-Content run.txt
    $rows += [pscustomobject]@{
      variant    = $v
      buildSec   = $secs
      exeBytes   = (Get-Item image.exe).Length
      reachable  = ($log | Select-String 'methods found reachable' | Select-Object -First 1).Line.Trim()
      registered = ($log | Select-String 'registered for reflection' | Select-Object -First 1).Line.Trim()
      resources  = ($log | Select-String 'resource accesses registered' | Select-Object -First 1).Line.Trim()
      code       = ($log | Select-String 'for code area' | Select-Object -First 1).Line.Trim()
      heap       = ($log | Select-String 'for image heap' | Select-Object -First 1).Line.Trim()
      rss        = ($log | Select-String 'Peak RSS' | Select-Object -First 1).Line.Trim()
      run        = ($run -join ' | ')
    }
  } finally { Pop-Location }
}
$rows | Format-List | Out-String -Width 300 | Tee-Object -FilePath (Join-Path $size 'summary.txt')

# start-up of the full variant: five fresh processes each on HotSpot and in the native image
if ($Variants -contains 'full') {
  $dir = Join-Path $size 'full'
  $runs = @()
  foreach ($i in 1..5) { $runs += 'jvm    ' + ((& java -cp "$appCp;$dir\synthetic.jar" sizeapp.SizeMain) -join ' | ') }
  foreach ($i in 1..5) { $runs += 'native ' + ((& "$dir\image.exe") -join ' | ') }
  $runs | Tee-Object -FilePath (Join-Path $size 'startup.txt')
}
