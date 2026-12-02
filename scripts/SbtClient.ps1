# Thin-client calls for the scenario scripts (scripts/verify-annotations-incremental.ps1,
# scripts/verify-private-incremental.ps1), the same on Windows, Linux and in CI. Dot-source it: . "$PSScriptRoot/SbtClient.ps1"
#
# Why not `& sbt --client ... 2>&1 | ...`, as the scripts did before:
# * When the client has to start the sbt server, the server can inherit the client's standard output. On a GitHub
#   Windows runner the PowerShell pipeline then waited for the end of a stream that the running server never closes:
#   69 minutes in run 46784417140, until the job's time limit. Here the client writes into files, PowerShell waits for
#   the client process only, and a time limit turns a hang into an error that keeps the output so far.
# * On Linux the client ends its log lines with the escape sequence ESC[0J. The old filter dropped every line ending
#   in "[0J", which on Linux was every line after the welcome, so no generator run or compilation was ever seen. Here
#   escape sequences are removed first and only then are lines filtered.
# * The client gets an empty standard input, so that a question it might ask is answered by end of input, not by
#   waiting.

# Runs `sbt --client <Commands>` in the current directory. Writes the cleaned output, the exit code and the wall time to
# $LogFile and returns the cleaned lines. Throws if the client does not return within $TimeoutMinutes, if it exits with
# a code other than 0, or if its output reports a failed task or a failed connection; unless -NoThrow is given.
function Invoke-SbtClient {
  param(
    [Parameter(Mandatory)][string]$Commands,
    [Parameter(Mandatory)][string]$LogFile,
    [int]$TimeoutMinutes = 15,
    [switch]$NoThrow
  )
  $sbt = (Get-Command sbt -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
  # Temporary files outside the evidence: a server that the client starts may keep the output files open, which on
  # Windows prevents deleting them.
  $tmp = Join-Path ([IO.Path]::GetTempPath()) ('sbt-client-' + [Guid]::NewGuid().ToString('N'))
  $stdout = "$tmp.out"; $stderr = "$tmp.err"; $stdin = "$tmp.in"
  [IO.File]::WriteAllText($stdin, '')
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $process = Start-Process -FilePath $sbt -ArgumentList ('--client "' + $Commands + '"') -NoNewWindow -PassThru `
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
  $status = if ($exited) { "client exit code: $code" } else { "client did not return within $TimeoutMinutes minutes; killed" }
  ($lines + $status + "client wall time: $([math]::Round($sw.Elapsed.TotalSeconds, 2)) s") | Set-Content -Encoding utf8 $LogFile
  $text = $lines -join "`n"
  $failed = (-not $exited) -or (($null -ne $code) -and ($code -ne 0)) -or
    ($text -match '\[error\] \(') -or ($text -match 'failed to connect to server') -or ($text -match 'server did not start')
  if ($failed -and -not $NoThrow) { throw "sbt --client `"$Commands`" failed ($status); see $LogFile" }
  return $lines
}

# Shuts down the sbt server of the current build, if one is running. Starts none: `sbt --client shutdown` without a
# running server would start one first.
function Stop-SbtServer([string]$LogFile) {
  if (Test-Path (Join-Path (Get-Location) 'project/target/active.json')) {
    $null = Invoke-SbtClient -Commands 'shutdown' -LogFile $LogFile -TimeoutMinutes 5 -NoThrow
  }
}
