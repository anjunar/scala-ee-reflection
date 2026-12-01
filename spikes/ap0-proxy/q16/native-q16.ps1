# Q-16 (architecture 16.4): can InvocationHandler.invokeDefault work in a native image with any registration?
# Builds q16.Q16Main as a native image once per registration variant and runs both modes (invokeDefault, forwarder).
# Prerequisite: `sbt --server -batch q16/package` (the JAR below). Output: q16/out/<variant>-*.txt and q16/out/summary.txt.
#
# Variants (all with --exact-reachability-metadata; the proxy shape [q16.Defaults] is registered by the constant
# interface array of the call site in every variant):
#   v0-none      no metadata at all
#   v1-methods   the interface methods registered for reflective invocation, and the proxy class's own
#                proxyClassLookup(Lookup), which java.lang.reflect.Proxy calls reflectively for invokeDefault
#   v2-agent     everything native-image-agent records for a JVM run of `Q16Main invokeDefault` (no caller filter)
#   v3-broad     v2 plus all declared and public methods, constructors and fields of the interface and the proxy class
$ErrorActionPreference = 'Continue'
Set-Location $PSScriptRoot
$root    = Split-Path $PSScriptRoot -Parent
$jar     = Join-Path $root 'target\out\jvm\scala-3.9.0\ap0p-q16\ap0p-q16_3-0.1.0-SNAPSHOT.jar'
$scala3  = "$env:USERPROFILE\AppData\Local\Coursier\Cache\v1\https\repo1.maven.org\maven2\org\scala-lang\scala3-library_3\3.9.0\scala3-library_3-3.9.0.jar"
$scala2  = "$env:USERPROFILE\.sbt\boot\scala-3.9.0\lib\scala-library.jar"
$cp      = "$jar;$scala3;$scala2"
$out     = Join-Path $PSScriptRoot 'out'
New-Item -ItemType Directory -Force $out | Out-Null
foreach ($f in @($jar, $scala3, $scala2)) { if (-not (Test-Path $f)) { throw "missing $f (run sbt q16/package first)" } }

function Write-Metadata($variant, $json) {
  $dir = Join-Path $out "$variant\META-INF\native-image\q16\$variant"
  New-Item -ItemType Directory -Force $dir | Out-Null
  Set-Content -Encoding utf8 (Join-Path $dir 'reachability-metadata.json') $json
  return (Join-Path $out $variant)
}

$variants = [ordered]@{}
$variants['v0-none'] = $null

$variants['v1-methods'] = Write-Metadata 'v1-methods' @'
{
  "reflection": [
    { "type": "q16.Defaults",
      "methods": [ { "name": "greet", "parameterTypes": [] }, { "name": "name", "parameterTypes": [] } ] },
    { "type": { "proxy": ["q16.Defaults"] },
      "methods": [ { "name": "proxyClassLookup", "parameterTypes": ["java.lang.invoke.MethodHandles$Lookup"] } ] }
  ]
}
'@

# v2: record with the agent on the JVM
$agentDir = Join-Path $out 'v2-agent\META-INF\native-image\q16\v2-agent'
Remove-Item -Recurse -Force (Join-Path $out 'v2-agent') -ErrorAction SilentlyContinue
& java "-agentlib:native-image-agent=config-output-dir=$($agentDir.Replace('\','/'))" -cp $cp q16.Q16Main invokeDefault 2>&1 | Out-File -Encoding utf8 (Join-Path $out 'v2-agent-jvm-run.txt')
$variants['v2-agent'] = Join-Path $out 'v2-agent'

$agentJson = Get-Content -Raw (Join-Path $agentDir 'reachability-metadata.json')
$broad = $agentJson -replace '"reflection":\s*\[', @'
"reflection": [
    { "type": "q16.Defaults", "allDeclaredMethods": true, "allPublicMethods": true, "allDeclaredFields": true, "allDeclaredConstructors": true },
    { "type": { "proxy": ["q16.Defaults"] }, "allDeclaredMethods": true, "allPublicMethods": true, "allDeclaredFields": true, "allDeclaredConstructors": true, "allPublicConstructors": true },
    { "type": "java.lang.reflect.Proxy", "allDeclaredMethods": true, "allDeclaredFields": true },
'@
$variants['v3-broad'] = Write-Metadata 'v3-broad' $broad

$summary = New-Object System.Collections.Generic.List[string]
$summary.Add("JVM: " + ((& java -cp $cp q16.Q16Main 2>&1) -join ' | '))
foreach ($v in $variants.Keys) {
  $vcp = if ($variants[$v]) { "$cp;$($variants[$v])" } else { $cp }
  $exe = Join-Path $out "q16-$v"
  $t0 = Get-Date
  & native-image -cp $vcp -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces -o $exe q16.Q16Main 2>&1 | Out-File -Encoding utf8 (Join-Path $out "$v-build.txt")
  $buildExit = $LASTEXITCODE
  $secs = [int]((Get-Date) - $t0).TotalSeconds
  if ($buildExit -ne 0) { $summary.Add("${v}: native-image failed (exit $buildExit, $secs s); see $v-build.txt"); continue }
  $run = & "$exe.exe" 2>&1 | ForEach-Object { "$_" }
  $run | Out-File -Encoding utf8 (Join-Path $out "$v-run.txt")
  $summary.Add("${v}: build $secs s; run: " + ($run -join ' | '))
}
# v4-addreads: v1's metadata plus a build flag for the missing module read edge of the proxy module. The proxy
# module (jdk.proxyN) is created during the build, so the builder reports it as unknown and the flag has no effect.
$exe = Join-Path $out 'q16-v4-addreads'
& native-image -cp "$cp;$($variants['v1-methods'])" -J-Xmx8g --exact-reachability-metadata -H:+ReportExceptionStackTraces --add-reads=jdk.proxy4=ALL-UNNAMED -o $exe q16.Q16Main 2>&1 | Out-File -Encoding utf8 (Join-Path $out 'v4-addreads-build.txt')
$warn = (Select-String -Path (Join-Path $out 'v4-addreads-build.txt') -Pattern 'Unknown module' | Select-Object -First 1).Line
$run = & "$exe.exe" 2>&1 | ForEach-Object { "$_" }
$summary.Add("v4-addreads: build warning: $warn; run: " + ($run -join ' | '))
$summary | Out-File -Encoding utf8 (Join-Path $out 'summary.txt')
$summary
