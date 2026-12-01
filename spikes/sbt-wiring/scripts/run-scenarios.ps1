# Runs scenarios 1-8 and 10 of the sbt-wiring spike from a clean state and records the evidence
# in evidence/ (logs, snapshots, diffs) and evidence/summary.txt (one line per scenario).
# Scenario 9 (Scala 3.10.1) is scripts/run-scenario9.ps1, because it needs another sbt server.
# Usage (PowerShell, from anywhere): spikes/sbt-wiring/scripts/run-scenarios.ps1
. "$PSScriptRoot/lib.ps1"
Set-Location $Root
Remove-Item Env:SPIKE_SCALA, Env:SPIKE_INSPECTOR, Env:SPIKE_FORK -ErrorAction SilentlyContinue
if (-not $env:SPIKE_TRACKING) { $env:SPIKE_TRACKING = 'analysis' }
New-Item -ItemType Directory -Force evidence | Out-Null
"# run-scenarios.ps1, tracking mode $env:SPIKE_TRACKING, $(Get-Date -Format s)" | Set-Content -Encoding utf8 $Summary

Restore-Baseline
Reset-Build

# 1. Clean build: app lists the providers of lib and app.
$o = Invoke-Sbt s1-clean-build 'app/run'
Save-Snapshot s1 | Out-Null
Write-Result 'S1' ($o -match 'providers: app, lib' -and $o -match 'spike.lib.Track via lib: length=12.5m, name=ring' -and $o -match 'spike.app.Car via app: brand=acme, color=red') `
  'app/run lists providers app, lib and reads fields through generated code (evidence/s1-clean-build.log)'

# 2. No-op: neither the generator nor the compiler runs, no file is touched.
$o1 = Invoke-Sbt s2-noop-compile 'compile'
$o2 = Invoke-Sbt s2-noop-run 'app/run'
Save-Snapshot s2 | Out-Null
$d = Compare-Snapshot s1 s2 s2-diff
Write-Result 'S2' (($o1 + $o2) -notmatch 'reflectionGenerate\[' -and ($o1 + $o2) -notmatch 'compiling' -and $d -match '^unchanged: \d+$') `
  'no generator line, no compiling line, every file unchanged in content and mtime (evidence/s2-*.log, s2-diff.txt)'

# 3. Add a class to lib.
Copy-Item scenarios/Added.scala lib/src/main/scala/spike/lib/Added.scala
$o = Invoke-Sbt s3-add-class 'app/run'
Save-Snapshot s3 | Out-Null
$d = Compare-Snapshot s2 s3 s3-diff
Write-Result 'S3' ($o -match 'lib: spike.lib.Added,' -and $d -match 'ADDED    .*lib/src_managed/reflect/spike/lib/Added\$\$Reflection.scala' -and $d -match 'ADDED    .*lib/reflect-classes/spike/lib/Added\$\$Reflection.class' -and $o -match 'reflectionGenerate\[lib\]: classes=6 written=2') `
  'one new generated source and class plus the updated Module; app lists spike.lib.Added (evidence/s3-*)'

# 4. Delete a class.
Remove-Item lib/src/main/scala/spike/lib/Obsolete.scala
$o = Invoke-Sbt s4-delete-class 'app/run'
Save-Snapshot s4 | Out-Null
$d = Compare-Snapshot s3 s4 s4-diff
Write-Result 'S4' ($o -notmatch 'Obsolete' -and $d -match 'REMOVED  .*src_managed/reflect/spike/lib/Obsolete\$\$Reflection.scala' -and $d -match 'REMOVED  .*reflect-classes/spike/lib/Obsolete\$\$Reflection.class' -and $d -match 'CHANGED  .*src_managed/reflect/spike/generated/lib/Module.scala') `
  'generated source, class file and Module entry of Obsolete are gone (evidence/s4-*)'

# 5. Value class becomes an ordinary class: generated text unchanged, bytecode must change (A-4).
Copy-Item scenarios/Meters.scala.class lib/src/main/scala/spike/lib/Meters.scala
$o = Invoke-Sbt s5-valueclass-to-class 'app/run'
Save-Snapshot s5 | Out-Null
$d = Compare-Snapshot s4 s5 s5-diff
$bc = (& javap -c -p -cp target/out/jvm/scala-3.9.0/lib/reflect-classes 'spike.lib.Track$$Reflection' | Select-String 'Track.length') -join ' '
$bc | Set-Content -Encoding utf8 evidence/s5-bytecode.txt
Write-Result 'S5' ($o -match 'length=12.5m' -and $o -notmatch 'NoSuchMethodError' -and $o -match 'reflectionGenerate\[lib\]: classes=5 written=0' -and $d -notmatch 'src_managed/reflect/spike/lib/Track' -and $d -match 'CHANGED  .*reflect-classes/spike/lib/Track\$\$Reflection.class' -and $bc -match 'Lspike/lib/Meters;') `
  "text unchanged, Track`$`$Reflection.class recompiled, now calls $(($bc -replace '.*// ', '').Trim()) (evidence/s5-*)"

# 6. Upstream change: a member added to the lib superclass reaches the generated code of the app subclass.
Copy-Item scenarios/Vehicle.scala.wheels lib/src/main/scala/spike/lib/Vehicle.scala
$o = Invoke-Sbt s6-upstream-change 'app/run'
Save-Snapshot s6 | Out-Null
$d = Compare-Snapshot s5 s6 s6-diff
Write-Result 'S6' ($o -match 'spike.app.Car via app: brand=acme, color=red, wheels=4' -and $o -match 'reflectionGenerate\[app\]: classes=1 written=1' -and $d -match 'CHANGED  .*app/src_managed/reflect/spike/app/Car\$\$Reflection.scala') `
  'app regenerated Car$$Reflection.scala with the inherited field wheels (evidence/s6-*)'

# 7. The JAR of lib contains the generated classes and the service file.
$o = Invoke-Sbt s7-package 'lib/package'
$jar = 'target/out/jvm/scala-3.9.0/lib/lib_3-0.1.0-SNAPSHOT.jar'
$entries = & jar tf $jar
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $jar))
try { $service = ([IO.StreamReader]::new($zip.GetEntry('META-INF/services/spike.Marker').Open())).ReadToEnd().Trim() }
finally { $zip.Dispose() }
@("== jar tf $jar") + $entries + @('== META-INF/services/spike.Marker', $service) | Set-Content -Encoding utf8 evidence/s7-jar-contents.txt
Write-Result 'S7' (($entries -contains 'spike/lib/Track$$Reflection.class') -and ($entries -contains 'spike/generated/lib/Module.class') -and ($service -eq 'spike.generated.lib.Module')) `
  "lib_3-0.1.0-SNAPSHOT.jar has $(@($entries | Where-Object { $_ -match 'Reflection.class|Module.class' }).Count) generated classes and META-INF/services/spike.Marker = $service (evidence/s7-jar-contents.txt)"

# 8. Regeneration after clean is byte-identical; so is a rebuild with an empty action cache.
$before = Save-Snapshot s8-before
$o = Invoke-Sbt s8-after-clean 'clean; app/run'
$afterClean = Save-Snapshot s8-after-clean
Reset-Build
$o2 = Invoke-Sbt s8-after-reset 'app/run'
$afterReset = Save-Snapshot s8-after-reset
function Get-Hashes($rows) { ($rows | ForEach-Object { $f = $_ -split ' ', 3; "$($f[0]) $($f[2])" }) -join "`n" }
$gen = { param($rows) Get-Hashes ($rows | Where-Object { $_ -match '_managed/' }) }
$sameGenClean = (& $gen $before) -eq (& $gen $afterClean)
$sameGenReset = (& $gen $before) -eq (& $gen $afterReset)
$sameAllReset = (Get-Hashes $before) -eq (Get-Hashes $afterReset)
"generated files identical after clean: $sameGenClean`ngenerated files identical after full reset: $sameGenReset`nall class and generated files identical after full reset: $sameAllReset" |
  Set-Content -Encoding utf8 evidence/s8-compare.txt
Write-Result 'S8' ($o -match 'reflectionGenerate\[lib\]: classes=5 written=7' -and $o2 -match 'reflectionGenerate\[lib\]' -and $sameGenClean -and $sameGenReset) `
  "generator re-ran after clean and after reset; generated files identical: $sameGenClean / $sameGenReset; all files incl. classes after reset: $sameAllReset (evidence/s8-*)"

# 10a. The same wiring for test classes (ReflectTest).
$o = Invoke-Sbt s10-test 'lib/test'
Write-Result 'S10' ($o -match 'providers on the Test classpath: lib, lib-test' -and $o -match 'Passed: Total 1, Failed 0') `
  'lib/test finds the lib and lib-test modules through ServiceLoader (evidence/s10-test.log)'

Restore-Baseline
Get-Content $Summary
