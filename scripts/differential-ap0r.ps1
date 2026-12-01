# AP0-R prototype (docs/ap0r/prototype.md): differential checks of the static and the dynamic backend, all in one sbt
# server, and the evidence files of the report.
#
#   1. Static, Dynamic, Static in one server: the conformance main on the JVM after each switch, and the content of the
#      fixture JARs (generated classes and service file only with Static, resources only with Dynamic).
#   2. Per backend: conformance on the JVM and in a native image, the registry dumps of the fixture (JVM and native)
#      and of the synthetic module (JVM and native), the differential calls over the synthetic module (JVM and native),
#      the forbidden-API scan; with Static also the generated-class scan, the agent trace, the no-module check and the
#      golden test.
#   3. Dynamic with the opt-in: the extension checks (JVM and native) and the differential calls; Static: the
#      extension checks (refusals).
#   4. Comparison: every result file of the two backends, with the backend name masked, must be identical.
#   5. The native executable of the static conformance main contains no class of the dynamic backend.
#
# Usage (PowerShell, project root; the thin client does not work from Git Bash):
#   scripts/differential-ap0r.ps1 [-Evidence docs/ap0r/prototype-evidence] [-Skip native]
param(
  [string]$Evidence = (Join-Path (Split-Path -Parent $PSScriptRoot) 'docs/ap0r/prototype-evidence'),
  [string[]]$Skip = @()
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root
New-Item -ItemType Directory -Force $Evidence | Out-Null
$Out = Join-Path $Root 'target/out/jvm/scala-3.9.0'
$Summary = Join-Path $Evidence 'differential-summary.txt'
Remove-Item -ErrorAction SilentlyContinue $Summary

function Add-Line([string]$Line) { Add-Content -Encoding utf8 $Summary $Line; Write-Host $Line }

function Invoke-Sbt([string]$Log, [string]$Commands) {
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $out = @(& sbt --client $Commands 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -notmatch 'jsonRpcNotify' -and $_ -notmatch '\[0J$' })
  $sw.Stop()
  ($out + "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s") | Set-Content -Encoding utf8 (Join-Path $Evidence "log-$Log.txt")
  $text = $out -join "`n"
  if ($text -match '\[error\] \(' -or $text -match 'failed to connect to server') { throw "sbt failed: $Log (see log-$Log.txt)" }
  return $text
}

function Set-Backend([string]$Backend, [bool]$Extensions) {
  $b = if ($Backend -eq 'dynamic') { 'Dynamic' } else { 'Static' }
  return "set ThisBuild / reflectionBackend := ReflectionBackend.$b; set ThisBuild / reflectionDynamicExtensions := $($Extensions.ToString().ToLower())"
}

function Copy-Result([string]$From, [string]$To) {
  if (Test-Path $From) { Copy-Item $From (Join-Path $Evidence $To) } else { Add-Line "missing: $From" }
}

function Jar-Summary([string]$Jar) {
  $z = [IO.Compression.ZipFile]::OpenRead($Jar)
  try {
    $names = $z.Entries | ForEach-Object { $_.FullName }
    $reflection = @($names | Where-Object { $_.EndsWith('.class') -and ($_ -match '\$\$Reflection' -or $_ -match 'anjunar/reflection/generated/') }).Count
    $service = @($names | Where-Object { $_ -match 'META-INF/services/anjunar.reflection.spi.MetadataModule$' }).Count
    $resources = @($names | Where-Object { $_ -match '^META-INF/scala-ee-reflection/' -and -not $_.EndsWith('/') }).Count
    return "generated class files $reflection, service file $service, dynamic-backend resources $resources"
  } finally { $z.Dispose() }
}

Add-Line "# differential-ap0r.ps1, $(Get-Date -Format s), git $(git rev-parse --short HEAD) $(git log -1 --format=%s)"

# ---- 1. Static, Dynamic, Static in one server ------------------------------------------------------------------------
$domainJar = Join-Path $Out 'ap0-domain/ap0-domain_3-0.1.0-SNAPSHOT.jar'
$i = 0
foreach ($b in 'static', 'dynamic', 'static') {
  $i++
  $t = Invoke-Sbt "switch-$i-$b" "$(Set-Backend $b $false); ap0Native/jvmConformance; ap0Domain/packageBin"
  $result = [regex]::Match($t, 'RESULT: (\d+ passed, \d+ failed)').Groups[1].Value
  $modules = [regex]::Match($t, '07 automatic registration: ([^\r\n]*)').Groups[1].Value
  Add-Line "SWITCH $i $b`: conformance $result; check 07: $modules; ap0-domain JAR: $(Jar-Summary $domainJar)"
}

# ---- 2. Per backend --------------------------------------------------------------------------------------------------
foreach ($b in 'static', 'dynamic') {
  $commands = "$(Set-Backend $b $false); ap0Native/nativeCompare; ap0Native/registryDump; ap0Synthetic/registryDumpNative; ap0SyntheticDiff/differentialCalls; forbiddenApiCheck"
  if ($b -eq 'static') { $commands += '; ap0Synthetic/forbiddenApiCheck; ap0Native/agentTrace; ap0Synthetic/noModuleCheck; ap0GoldenTest; reflectionApi/test; reflectionRuntime/test' }
  $t = Invoke-Sbt "checks-$b" $commands
  Copy-Result (Join-Path $Out 'ap0-native/ap0/jvm-stdout.txt') "$b-conformance-jvm.txt"
  Copy-Result (Join-Path $Out 'ap0-native/ap0/native-stdout.txt') "$b-conformance-native.txt"
  Copy-Result (Join-Path $Out 'ap0-native/ap0/compare.txt') "$b-conformance-compare.txt"
  Copy-Result (Join-Path $Out 'ap0-native/ap0/dump/fixture-registry-dump-jvm.txt') "$b-fixture-registry-dump-jvm.txt"
  Copy-Result (Join-Path $Out 'ap0-native/ap0/dump/fixture-registry-dump-native.txt') "$b-fixture-registry-dump-native.txt"
  Copy-Result (Join-Path $Out 'ap0-synthetic/ap0/dump-native/synthetic-registry-dump-jvm.txt') "$b-synthetic-registry-dump-jvm.txt"
  Copy-Result (Join-Path $Out 'ap0-synthetic/ap0/dump-native/synthetic-registry-dump-native.txt') "$b-synthetic-registry-dump-native.txt"
  Copy-Result (Join-Path $Out 'ap0-synthetic-diff/ap0/calls/calls-jvm-output.txt') "$b-synthetic-calls-jvm.txt"
  Copy-Result (Join-Path $Out 'ap0-synthetic-diff/ap0/calls/calls-native-output.txt') "$b-synthetic-calls-native.txt"
  Copy-Result (Join-Path $Out 'scala-ee-reflection/ap0/forbidden-api-scan.txt') "$b-forbidden-api-scan.txt"
  if ($b -eq 'static') {
    Copy-Result (Join-Path $Out 'ap0-synthetic/ap0/forbidden-api-scan.txt') 'static-forbidden-api-scan-synthetic.txt'
    Copy-Result (Join-Path $Out 'ap0-native/ap0/agent/recorded/reachability-metadata.json') 'static-agent-reachability-metadata.json.txt'
    Copy-Result (Join-Path $Out 'ap0-synthetic/ap0/no-module/no-module.txt') 'static-no-module.txt'
    Copy-Result (Join-Path $Out 'scala-ee-reflection/ap0/golden/golden-test.txt') 'static-golden-test.txt'
    # 5. the static conformance executable contains no class of the dynamic backend
    $exe = Join-Path $Out 'ap0-native/ap0/ap0-conformance.exe'
    $bytes = [IO.File]::ReadAllBytes($exe)
    $text = [Text.Encoding]::ASCII.GetString($bytes)
    $hits = ([regex]::Matches($text, 'anjunar\.reflection\.dynamic|anjunar/reflection/dynamic')).Count
    $runtimeHits = ([regex]::Matches($text, 'anjunar\.reflection\.runtime|anjunar/reflection/runtime')).Count
    Add-Line "ISOLATION static conformance executable ($($bytes.Length) bytes): occurrences of anjunar.reflection.dynamic $hits (for comparison, anjunar.reflection.runtime $runtimeHits)"
    $cp = Get-Content (Join-Path $Out 'ap0-native/ap0/ap0-conformance.native-image.args') -Raw
    Add-Line "ISOLATION static image classpath contains reflection-backend-dynamic: $($cp -match 'reflection-backend-dynamic')"
  } else {
    $exe = Join-Path $Out 'ap0-native/ap0/ap0-conformance.exe'
    $text = [Text.Encoding]::ASCII.GetString([IO.File]::ReadAllBytes($exe))
    Add-Line "ISOLATION dynamic conformance executable: occurrences of anjunar.reflection.dynamic $(([regex]::Matches($text, 'anjunar\.reflection\.dynamic|anjunar/reflection/dynamic')).Count)"
    Copy-Result (Join-Path $Out 'ap0-domain/resource_managed/reflect/META-INF/native-image/scala-ee-reflection/com_anjunar_ap0_domain/reachability-metadata.json') 'dynamic-sample-reachability-metadata-ap0-domain.json.txt'
    Copy-Result (Join-Path $Out 'ap0-domain/resource_managed/reflect/META-INF/scala-ee-reflection/com_anjunar_ap0_domain/2') 'dynamic-sample-resource-com.acme.domain.User.txt'
    Copy-Result (Join-Path $Out 'ap0-synthetic/reflect-diagnostics/reflect/com_anjunar_ap0_synthetic-availability.txt') 'dynamic-availability-synthetic.txt'
    Copy-Result (Join-Path $Out 'ap0-domain/reflect-diagnostics/reflect/com_anjunar_ap0_domain-availability.txt') 'dynamic-availability-ap0-domain.txt'
    Copy-Result (Join-Path $Out 'ap0-app/reflect-diagnostics/reflect/com_anjunar_ap0_app-availability.txt') 'dynamic-availability-ap0-app.txt'
  }
  $passed = [regex]::Matches($t, 'RESULT: (\d+ passed, \d+ failed)') | ForEach-Object { $_.Groups[1].Value }
  Add-Line "CHECKS $b`: conformance $($passed -join ' / '); $(@([regex]::Matches($t, '\[success\]')).Count) sbt commands succeeded"
}

# ---- 3. Opt-in ---------------------------------------------------------------------------------------------------------
$t = Invoke-Sbt 'ext-static' "$(Set-Backend 'static' $false); ap0DynamicExtApp/extChecks"
Copy-Result (Join-Path $Out 'ap0-dynamic-ext-app/ap0/ext/ext-checks-jvm.txt') 'static-ext-checks-jvm.txt'
Copy-Result (Join-Path $Out 'ap0-dynamic-ext-app/ap0/ext/ext-checks-native.txt') 'static-ext-checks-native.txt'
$t = Invoke-Sbt 'ext-dynamic' "$(Set-Backend 'dynamic' $false); ap0DynamicExtApp/extChecks"
Copy-Result (Join-Path $Out 'ap0-dynamic-ext-app/ap0/ext/ext-checks-jvm.txt') 'dynamic-ext-checks-jvm.txt'
Copy-Result (Join-Path $Out 'ap0-dynamic-ext-app/ap0/ext/ext-checks-native.txt') 'dynamic-ext-checks-native.txt'
$t = Invoke-Sbt 'ext-dynamic-optin' "$(Set-Backend 'dynamic' $true); ap0DynamicExtApp/extChecks; ap0SyntheticDiff/differentialCalls"
Copy-Result (Join-Path $Out 'ap0-dynamic-ext-app/ap0/ext/ext-checks-jvm.txt') 'dynamic-optin-ext-checks-jvm.txt'
Copy-Result (Join-Path $Out 'ap0-dynamic-ext-app/ap0/ext/ext-checks-native.txt') 'dynamic-optin-ext-checks-native.txt'
Copy-Result (Join-Path $Out 'ap0-synthetic-diff/ap0/calls/calls-jvm-output.txt') 'dynamic-optin-synthetic-calls-jvm.txt'
Copy-Result (Join-Path $Out 'ap0-dynamic-ext/reflect-diagnostics/reflect/com_anjunar_ap0_dynamic_ext-availability.txt') 'dynamic-optin-availability-ext.txt'
Copy-Result (Join-Path $Out 'ap0-dynamic-ext/resource_managed/reflect/META-INF/native-image/scala-ee-reflection/com_anjunar_ap0_dynamic_ext/reachability-metadata.json') 'dynamic-optin-reachability-metadata-ext.json.txt'
Invoke-Sbt 'restore-static' "$(Set-Backend 'static' $false); compile" | Out-Null

# ---- 4. Comparison -----------------------------------------------------------------------------------------------------
function Masked([string]$File) {
  return @(Get-Content (Join-Path $Evidence $File) | ForEach-Object { $_ -replace ' backend=(static|dynamic)', ' backend=<backend>' -replace 'backend (static|dynamic)', 'backend <backend>' })
}
foreach ($f in 'conformance-jvm', 'conformance-native', 'fixture-registry-dump-jvm', 'fixture-registry-dump-native', 'synthetic-registry-dump-jvm', 'synthetic-registry-dump-native', 'synthetic-calls-jvm', 'synthetic-calls-native') {
  $s = Masked "static-$f.txt"; $d = Masked "dynamic-$f.txt"
  $diff = Compare-Object $s $d -SyncWindow 0
  $raw = Compare-Object @(Get-Content (Join-Path $Evidence "static-$f.txt")) @(Get-Content (Join-Path $Evidence "dynamic-$f.txt")) -SyncWindow 0
  Add-Line ("COMPARE {0,-32} static {1,6} lines, dynamic {2,6} lines; lines that differ: {3} unmasked, {4} with the backend name masked" -f $f, $s.Count, $d.Count, ($raw.Count / 2), ($diff.Count / 2))
  $diff | Select-Object -First 10 | ForEach-Object { Add-Line "  $($_.SideIndicator) $($_.InputObject)" }
}
# The opt-in run has more lines (instances that now exist give more calls): a set comparison, not a positional one.
$opt = Compare-Object (Masked 'dynamic-synthetic-calls-jvm.txt') (Masked 'dynamic-optin-synthetic-calls-jvm.txt')
Add-Line "COMPARE synthetic calls, dynamic without the opt-in (<=) and with it (=>): $($opt.Count) lines only on one side"
$opt | Select-Object -First 20 | ForEach-Object { Add-Line "  $($_.SideIndicator) $($_.InputObject)" }
Add-Line "# done $(Get-Date -Format s)"
