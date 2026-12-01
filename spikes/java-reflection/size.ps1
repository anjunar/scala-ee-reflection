# Part 3 of the AP0-R pre-study, and addendum 3: executable size of the synthetic module (scripts/GenerateSynthetic.java,
# read-only) with and without the generated registrations and metadata resources. One native build at a time.
#   baseline          SizeMain + runtime + synthetic classes; no module metadata, no registrations
#   resources         + module index and class metadata resources (registered), no reflection registrations
#   registrations     + reflection registrations of every member, no resources
#   full              both: variant B as the conformance image uses it
#   condReached       full, every entry conditional on rt.ReflectionBackend$; SizeMain reaches the marker      (addendum 3a)
#   condNotReached    the same JAR; SizeMainNoBackend never reaches the marker                                (addendum 3a)
#   noBackendBaseline SizeMainNoBackend without any module metadata, the reference for condNotReached
#   condAbsent        full, every entry conditional on rt.AbsentMarker, a type that is on no class path       (addendum 3a)
#   aggregated        JAR with metadata resources and no registrations; one aggregated JSON from the app build (addendum 3b)
param([int]$Count = 1000, [string[]]$Variants = @('baseline', 'resources', 'registrations', 'full', 'condReached',
    'condNotReached', 'noBackendBaseline', 'condAbsent', 'aggregated'), [switch]$SkipGenerate)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$out = Join-Path $PSScriptRoot 'out'
$size = Join-Path $out 'size'
New-Item -ItemType Directory -Force $size | Out-Null

if (-not $SkipGenerate) {
  & java ../../scripts/GenerateSynthetic.java synthetic/src $Count
  # 1,000 source files exceed the Windows command-line limit of scala-cli's compiler launch: one file per package
  foreach ($d in Get-ChildItem synthetic/src/synth -Directory) {
    $files = @(Get-ChildItem $d.FullName -Filter *.scala | Where-Object { $_.Name -ne '_package.scala' } | Sort-Object Name)
    $head = @(Get-Content $files[0].FullName | Where-Object { $_ -match '^(package|import) ' })
    $body = foreach ($f in $files) { Get-Content $f.FullName | Where-Object { $_ -notmatch '^(package|import) ' } }
    Set-Content (Join-Path $d.FullName '_package.scala') ($head + @('') + $body)
    $files | Remove-Item
  }
  Remove-Item -Recurse -Force out/synthetic-classes -ErrorAction SilentlyContinue
  $t0 = Get-Date
  & scala-cli compile synthetic --server=false -d out/synthetic-classes
  if ($LASTEXITCODE) { throw 'compile synthetic failed' }
  "compile synthetic: " + [int]((Get-Date) - $t0).TotalSeconds + " s, " + (Get-ChildItem out/synthetic-classes -Recurse -Filter *.class).Count + " class files"

  $gen = [ordered]@{
    full          = @()
    resources     = @('--no-registrations')
    registrations = @('--no-resources', '--no-class-resources')
    cond          = @('--condition', 'rt.ReflectionBackend$')
    condAbsent    = @('--condition', 'rt.AbsentMarker')
    aggregated    = @('--no-json')
  }
  foreach ($g in $gen.Keys) {
    Remove-Item -Recurse -Force "out/size/gen-$g" -ErrorAction SilentlyContinue
    $t0 = Get-Date
    $genArgs = @('synth', 'out/synthetic-classes', "out/size/gen-$g/res", "out/size/gen-$g/report", 'verifier/Verify.java') + $gen[$g]
    & scala-cli run generator --server=false -- @genArgs 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -match '^(generator|verifier)' }
    "generator run $g (with scala-cli start): " + [int]((Get-Date) - $t0).TotalSeconds + " s"
    & jar --create --file "out/size/gen-$g/synthetic.jar" -C out/synthetic-classes . -C "out/size/gen-$g/res" .
  }
  New-Item -ItemType Directory -Force out/size/gen-baseline | Out-Null
  & jar --create --file out/size/gen-baseline/synthetic.jar -C out/synthetic-classes .
  # addendum 3b: the application build aggregates the registrations of all module JARs on its class path
  & scala-cli run aggregator --server=false -- out/size/gen-aggregated/app/META-INF/native-image/app/aggregated/reachability-metadata.json out/size/gen-aggregated/synthetic.jar
}

& scala-cli compile sizeapp runtime --server=false
$appCp = (& scala-cli compile sizeapp runtime --server=false --print-class-path | Select-Object -Last 1).Trim()

$jarOf = @{ baseline = 'baseline'; resources = 'resources'; registrations = 'registrations'; full = 'full'; condReached = 'cond';
  condNotReached = 'cond'; noBackendBaseline = 'baseline'; condAbsent = 'condAbsent'; aggregated = 'aggregated' }
$rows = @()
foreach ($v in $Variants) {
  $dir = Join-Path $size $v
  New-Item -ItemType Directory -Force $dir | Out-Null
  $cp = "$appCp;" + (Resolve-Path "out/size/gen-$($jarOf[$v])/synthetic.jar").Path
  if ($v -eq 'aggregated') { $cp += ';' + (Resolve-Path 'out/size/gen-aggregated/app').Path }
  $main = if ($v -in 'condNotReached', 'noBackendBaseline') { 'sizeapp.SizeMainNoBackend' } else { 'sizeapp.SizeMain' }
  Push-Location $dir
  try {
    $t0 = Get-Date
    & native-image -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -cp $cp $main -o image 2>&1 | ForEach-Object { "$_" } | Set-Content build.txt
    $exit = $LASTEXITCODE
    $secs = [int]((Get-Date) - $t0).TotalSeconds
    $log = Get-Content build.txt
    $run = if (Test-Path image.exe) { & .\image.exe 2>&1 | ForEach-Object { "$_" } } else { @('no image') }
    $run | Set-Content run.txt
    $rows += [pscustomobject]@{
      variant    = $v
      main       = $main
      buildExit  = $exit
      buildSec   = $secs
      exeBytes   = if (Test-Path image.exe) { (Get-Item image.exe).Length } else { 0 }
      reachable  = ($log | Select-String 'methods found reachable' | Select-Object -First 1).Line
      registered = ($log | Select-String 'registered for reflection' | Select-Object -First 1).Line
      resources  = ($log | Select-String 'resource accesses registered' | Select-Object -First 1).Line
      code       = ($log | Select-String 'for code area' | Select-Object -First 1).Line
      heap       = ($log | Select-String 'for image heap' | Select-Object -First 1).Line
      rss        = ($log | Select-String 'Peak RSS' | Select-Object -First 1).Line
      warnings   = (($log | Select-String -Pattern 'Warning|warning' | ForEach-Object { $_.Line.Trim() }) -join ' / ')
      run        = ($run -join ' | ')
    }
  } finally { Pop-Location }
}
$rows | Format-List | Out-String -Width 400 | Tee-Object -FilePath (Join-Path $size 'summary.txt')

# start-up of the full variant: five fresh processes each on HotSpot and in the native image
if ($Variants -contains 'full') {
  $jar = (Resolve-Path 'out/size/gen-full/synthetic.jar').Path
  $runs = @()
  foreach ($i in 1..5) { $runs += 'jvm    ' + ((& java -cp "$appCp;$jar" sizeapp.SizeMain) -join ' | ') }
  foreach ($i in 1..5) { $runs += 'native ' + ((& (Join-Path $size 'full/image.exe')) -join ' | ') }
  $runs | Tee-Object -FilePath (Join-Path $size 'startup.txt')
}
