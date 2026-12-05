# sbt calls for the scenario scripts (scripts/verify-annotations-incremental.ps1, scripts/verify-private-incremental.ps1),
# the same on Windows, Linux and in CI. Dot-source it: . "$PSScriptRoot/SbtClient.ps1"
#
# Two modes. By default each call goes through the thin client to one sbt server, which is quick on a developer
# machine. With -Batch each call is one sbt process (`sbt --server -batch`), as in every other CI step; the server state
# that the scenarios rely on lives on disk (Zinc's analysis, the action cache named by SBT_LOCAL_CACHE), so both modes
# test the same incremental builds. CI uses -Batch: on GitHub's Windows runner the thin client never got its server
# started ("server was not detected. starting an instance", then nothing for 15 minutes, run 46802675209), and on Linux
# one thin-client call returned no output and did not end while the server stayed responsive.
#
# Why not `& sbt ... 2>&1 | ...`, as the scripts did before:
# * When the client has to start the sbt server, the server can inherit the client's standard output, and a
#   PowerShell pipeline then waits for the end of a stream that the running server never closes. Here sbt writes into
#   files, PowerShell waits for the started process only, and a time limit turns a hang into an error that keeps the
#   output so far (run 46784417140 hung for 69 minutes, until the job's time limit).
# * On Linux the client ends its log lines with the escape sequence ESC[0J. The old filter dropped every line ending
#   in "[0J", which on Linux was every line after the welcome, so no generator run or compilation was ever seen. Here
#   escape sequences are removed first and only then are lines filtered.
# * sbt gets an empty standard input, so that a question it might ask is answered by end of input, not by waiting.

# Runs <Commands> in the current directory, through the thin client or with -Batch as one sbt process. Writes the cleaned
# output, the exit code and the wall time to $LogFile and returns the cleaned lines. Throws if sbt does not return within
# $TimeoutMinutes, if it exits with a code other than 0, or if its output reports a failed task or a failed connection;
# unless -NoThrow is given. -SbtArgs are passed to the sbt runner before the commands, each quoted (sbt.bat splits an
# unquoted `-Dkey=value` at the `=`); system properties such as `-Dsbt.ivy.home=<dir>` reach a -Batch process only.
function Invoke-SbtCommands {
  param(
    [Parameter(Mandatory)][string]$Commands,
    [Parameter(Mandatory)][string]$LogFile,
    [int]$TimeoutMinutes = 15,
    [switch]$Batch,
    [switch]$NoThrow,
    [string[]]$SbtArgs = @()
  )
  $sbt = (Get-Command sbt -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
  $mode = if ($Batch) { '--server -batch' } else { '--client' }
  if ($SbtArgs.Count -gt 0) { $mode += ' ' + (($SbtArgs | ForEach-Object { '"' + $_ + '"' }) -join ' ') }
  # Temporary files outside the evidence: a server that the client starts may keep the output files open, which on
  # Windows prevents deleting them.
  $tmp = Join-Path ([IO.Path]::GetTempPath()) ('sbt-client-' + [Guid]::NewGuid().ToString('N'))
  $stdout = "$tmp.out"; $stderr = "$tmp.err"; $stdin = "$tmp.in"
  [IO.File]::WriteAllText($stdin, '')
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $process = Start-Process -FilePath $sbt -ArgumentList ($mode + ' "' + $Commands + '"') -NoNewWindow -PassThru `
    -RedirectStandardOutput $stdout -RedirectStandardError $stderr -RedirectStandardInput $stdin
  $null = $process.Handle   # keeps the handle, so that ExitCode is available after the process has exited
  $exited = $process.WaitForExit($TimeoutMinutes * 60 * 1000)
  if (-not $exited) {
    try { $process.Kill($true) } catch { }
    $null = $process.WaitForExit(30 * 1000)
  }
  $sw.Stop()
  $raw = @()
  foreach ($file in $stdout, $stderr) {
    if (Test-Path $file) { $raw += @(Get-Content $file) }
    Remove-Item -ErrorAction SilentlyContinue $file
  }
  Remove-Item -ErrorAction SilentlyContinue $stdin
  $lines = @($raw | ForEach-Object {
      ("$_" -replace '\x1b\[[0-9;?]*[ -/]*[@-~]', '' -replace '\x1b\][^\x07]*\x07', '').TrimEnd("`r")
    } | Where-Object { $_.Trim() -ne '' -and $_ -notmatch '^WARNING' -and $_ -notmatch 'jsonRpcNotify' })
  $code = if ($exited) { $process.ExitCode } else { $null }
  $status = if ($exited) { "sbt $mode exit code: $code" } else { "sbt $mode did not return within $TimeoutMinutes minutes; killed" }
  ($lines + $status + "wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s") | Set-Content -Encoding utf8 $LogFile
  $text = $lines -join "`n"
  $failed = (-not $exited) -or (($null -ne $code) -and ($code -ne 0)) -or
    ($text -match '\[error\] \(') -or ($text -match 'failed to connect to server') -or ($text -match 'server did not start')
  if ($failed -and -not $NoThrow) { throw "sbt $mode `"$Commands`" failed ($status); see $LogFile" }
  return $lines
}

# Shuts down the sbt server of the current build, if one is running. Starts none: `sbt --client shutdown` without a
# running server would start one first. Not needed with -Batch, where no server outlives its call.
function Stop-SbtServer([string]$LogFile) {
  if (Test-Path (Join-Path (Get-Location) 'project/target/active.json')) {
    $null = Invoke-SbtCommands -Commands 'shutdown' -LogFile $LogFile -TimeoutMinutes 5 -NoThrow
  }
}

# The version of the build in $Root (its version.sbt).
function Get-BuildVersion([string]$Root) {
  $v = [regex]::Match((Get-Content -Raw (Join-Path $Root 'version.sbt')), 'version\s*:=\s*"([^"]+)"').Groups[1].Value
  if (-not $v) { throw "Could not read the version from $(Join-Path $Root 'version.sbt')" }
  return $v
}

# Writes $Version into the fallback of a copied sample's project/plugins.sbt (`sys.props.getOrElse("plugin.version",
# ...)`), so that the copy resolves the plugin of this build. The samples fall back to the latest release, which a
# snapshot build has not published. A system property -Dplugin.version is no substitute: on GitHub's Windows runner it
# did not reach the sample's build definition (CI run 47492695456 on 737d1f3), and the BSP server that verify-bsp.ps1
# starts from the connection file gets none at all. Used by verify-sample*.ps1 and verify-bsp.ps1.
function Set-SamplePluginVersion([string]$SampleDir, [string]$Version) {
  $file = Join-Path $SampleDir 'project/plugins.sbt'
  $pattern = 'getOrElse\("plugin\.version", "[^"]*"\)'
  $text = Get-Content -Raw $file
  if ([regex]::Matches($text, $pattern).Count -ne 1) { throw "Expected one plugin.version fallback in $file" }
  [IO.File]::WriteAllText($file, ($text -replace $pattern, "getOrElse(`"plugin.version`", `"$Version`")"))
}
