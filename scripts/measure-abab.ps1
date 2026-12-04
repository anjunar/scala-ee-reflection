# ABAB measurement driver of phase 6b (docs/phase6/performance.md, sections 2 and 8). Runs a list of steps, each a
# label, a checkout (root) and a bash command, in the given order with the processor affinity 0xFFFF (the P-cores of
# the measuring machine; sbt, its forks and native-image inherit it), so that a snapshot of master (A) and the branch
# (B) can be measured alternately on a machine that other work shares. The step list is JSON:
#   [{"label": "M1 A1", "root": "C:/.../snap-master", "command": "sbt --server -batch ..."}, ...]
#
# Before each step the driver waits until the machine's busy time over 15 s is under two cores (at most 45 minutes).
# It puts itself into a Windows job object, which every process it starts and their descendants join (exited ones
# included), so that per step:
#   own CPU     = the job's accounted CPU time (QueryInformationJobObject, basic accounting),
#   foreign CPU = the machine's busy time (GetSystemTimes: kernel + user - idle, all logical CPUs) - own CPU.
# Per process names of the foreign load come from samples every 2 s (IsProcessInJob). Processes outside the job whose
# parent chain reaches it count as own (pwsh from WindowsApps starts outside any job of its caller, and so does all it
# starts), with their CPU time at the last sample; a process that starts and ends between two samples is not seen.
# The summary (summary.txt in -Out) has one line per step; each step logs to <label>.txt, and processes counted from
# outside the job are listed in <label>.outside.txt. Windows only.
# Usage: pwsh -File scripts/measure-abab.ps1 -Steps steps.json -Out <dir> [-Bash <path of Git Bash bash.exe>]
param([Parameter(Mandatory)][string]$Steps, [Parameter(Mandatory)][string]$Out, [string]$Bash = 'C:\Program Files\Git\bin\bash.exe')

$ErrorActionPreference = 'Stop'
Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class AbabJob {
  [StructLayout(LayoutKind.Sequential)]
  public struct Basic { public long TotalUserTime, TotalKernelTime, ThisPeriodTotalUserTime, ThisPeriodTotalKernelTime;
    public uint TotalPageFaultCount, TotalProcesses, ActiveProcesses, TotalTerminatedProcesses; }
  [DllImport("kernel32.dll", CharSet = CharSet.Unicode)] static extern IntPtr CreateJobObject(IntPtr attributes, string name);
  [DllImport("kernel32.dll")] static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
  [DllImport("kernel32.dll")] static extern IntPtr GetCurrentProcess();
  [DllImport("kernel32.dll")] static extern bool QueryInformationJobObject(IntPtr job, int infoClass, out Basic info, int length, IntPtr returned);
  [DllImport("kernel32.dll")] static extern bool GetSystemTimes(out long idle, out long kernel, out long user);
  [DllImport("kernel32.dll")] static extern IntPtr OpenProcess(uint access, bool inherit, int pid);
  [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr h);
  [DllImport("kernel32.dll")] static extern bool IsProcessInJob(IntPtr process, IntPtr job, out bool result);
  [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
  struct StartupInfo { public int cb; public string reserved, desktop, title; public int x, y, xSize, ySize, xChars, yChars, fill, flags;
    public short show, reserved2; public IntPtr reserved3, stdIn, stdOut, stdErr; }
  [StructLayout(LayoutKind.Sequential)] struct ProcessInfo { public IntPtr process, thread; public int pid, tid; }
  [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
  static extern bool CreateProcess(string app, System.Text.StringBuilder cmd, IntPtr pa, IntPtr ta, bool inherit, uint flags, IntPtr env, string cwd, ref StartupInfo si, out ProcessInfo pi);
  [DllImport("kernel32.dll")] static extern uint ResumeThread(IntPtr thread);
  [DllImport("kernel32.dll")] static extern uint WaitForSingleObject(IntPtr h, uint ms);
  [DllImport("kernel32.dll")] static extern bool GetExitCodeProcess(IntPtr h, out uint code);
  static IntPtr job;
  static ProcessInfo current;
  public static bool Init() { job = CreateJobObject(IntPtr.Zero, null); return job != IntPtr.Zero; }
  // Starts app with the command line suspended, puts it into the job before it runs, so every descendant joins it too.
  public static int Start(string app, string commandLine, string cwd) {
    var si = new StartupInfo(); si.cb = Marshal.SizeOf(typeof(StartupInfo));
    if (!CreateProcess(app, new System.Text.StringBuilder(commandLine), IntPtr.Zero, IntPtr.Zero, false, 0x4 | 0x08000000, IntPtr.Zero, cwd, ref si, out current))
      throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
    if (!AssignProcessToJobObject(job, current.process)) throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
    ResumeThread(current.thread);
    return current.pid;
  }
  public static bool Wait(uint ms) { return WaitForSingleObject(current.process, ms) == 0; }
  public static int ExitCode() { uint c; GetExitCodeProcess(current.process, out c); CloseHandle(current.thread); CloseHandle(current.process); return (int)c; }
  public static double JobCpu() { Basic b; if (!QueryInformationJobObject(job, 1, out b, Marshal.SizeOf(typeof(Basic)), IntPtr.Zero)) return -1; return (b.TotalUserTime + b.TotalKernelTime) / 1e7; }
  public static uint JobProcesses() { Basic b; QueryInformationJobObject(job, 1, out b, Marshal.SizeOf(typeof(Basic)), IntPtr.Zero); return b.TotalProcesses; }
  public static double Busy() { long i, k, u; GetSystemTimes(out i, out k, out u); return (k + u - i) / 1e7; }
  public static int InJob(int pid) {
    IntPtr h = OpenProcess(0x1000, false, pid);
    if (h == IntPtr.Zero) return -1;
    bool r; bool ok = IsProcessInJob(h, job, out r); CloseHandle(h);
    return ok ? (r ? 1 : 0) : -1;
  }
}
'@
if (-not [AbabJob]::Init()) { throw 'could not create a job object' }
[Diagnostics.Process]::GetCurrentProcess().ProcessorAffinity = [IntPtr]0xFFFF
New-Item -ItemType Directory -Force $Out | Out-Null
$Out = (Resolve-Path $Out).Path
$Summary = Join-Path $Out 'summary.txt'
$list = Get-Content -Raw $Steps | ConvertFrom-Json

function Get-Cpu {
  $h = @{}
  foreach ($p in Get-Process) {
    if ($p.Id -eq 0) { continue }
    try { $h[$p.Id] = @{ Name = $p.ProcessName; Start = $p.StartTime; Cpu = $p.TotalProcessorTime.TotalSeconds } } catch { }
  }
  $h
}

# Before each step: the machine's busy time over 15 s, while nothing of this driver runs, is foreign load. Waits until it
# is under 2 cores, at most 45 minutes, and reports the wait and the load it started with.
function Wait-Quiet {
  $waited = 0
  while ($true) {
    $b0 = [AbabJob]::Busy(); Start-Sleep -Seconds 15; $load = ([AbabJob]::Busy() - $b0) / 15
    if ($load -lt 2.0 -or $waited -ge 2700) { return @{ Waited = $waited; Load = $load } }
    Start-Sleep -Seconds 45; $waited += 60
  }
}

foreach ($s in $list) {
  $gate = Wait-Quiet
  $safe = ($s.label -replace '[^A-Za-z0-9._-]', '_')
  $log = Join-Path $Out "$safe.txt"
  # The measured command is never the script's last line (bash would exec it).
  $logU = $log.Replace('\', '/')
  $script = "exec >'$logU' 2>'$logU.err'`nexport SBT_OPTS='-Xmx6g -Xss4M' MSYS_NO_PATHCONV=1`ncd '$($s.root)' || exit 1`n$($s.command)`nrc=`$?`nexit `$rc"
  $sh = Join-Path $Out "$safe.sh"
  [IO.File]::WriteAllText($sh, $script + "`n", [Text.UTF8Encoding]::new($false))
  $base = Get-Cpu
  $inJob = @{}
  $parentOf = @{}
  $escapees = @{}
  $last = @{}
  $seen = @{}
  $job0 = [AbabJob]::JobCpu(); $busy0 = [AbabJob]::Busy(); $procs0 = [AbabJob]::JobProcesses()
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $null = [AbabJob]::Start($Bash, '"' + $Bash + '" "' + $sh + '"', $Out)
  while ($true) {
    $done = [AbabJob]::Wait(2000)
    $now = Get-Cpu
    foreach ($id in $now.Keys) {
      # A reused pid is a new process: the cached state belongs to the process with the start time it was read for.
      if ($last.ContainsKey($id) -and $last[$id].Start -ne $now[$id].Start) { $inJob.Remove($id); $parentOf.Remove($id); $escapees.Remove($id) }
      if (-not $inJob.ContainsKey($id)) { $inJob[$id] = [AbabJob]::InJob($id) }
      $last[$id] = $now[$id]
      $seen[$id] = Get-Date
    }
    # Processes the step started outside the job (the sbt thin client starts its server detached): a new process whose
    # parent is in the job, or is such a process itself, counts as the step's own, with its sampled CPU time.
    $outside = @($now.Keys | Where-Object { $inJob[$_] -ne 1 -and -not $base.ContainsKey($_) -and -not $parentOf.ContainsKey($_) })
    if ($outside.Count -gt 0) {
      # One unfiltered query: a WQL filter with many OR terms is rejected ("not valid for the query language").
      $wanted = @{}; foreach ($id in $outside) { $wanted[[int]$id] = $true }
      foreach ($c in @(Get-CimInstance Win32_Process | Where-Object { $wanted.ContainsKey([int]$_.ProcessId) })) {
        $parentOf[[int]$c.ProcessId] = [int]$c.ParentProcessId
        # measure-phase1.ps1 starts its sbt server through the thin client with this option, which nothing else uses.
        if ($c.CommandLine -match 'sbt.task.timings.threshold=50') { $escapees[[int]$c.ProcessId] = $true }
        Add-Content -Encoding utf8 (Join-Path $Out "$safe.outside.txt") ("{0:HH:mm:ss} pid {1} parent {2} (in job {3}) {4} match {5}: {6}" -f (Get-Date), $c.ProcessId, $c.ParentProcessId, $inJob[[int]$c.ParentProcessId], $c.Name, ($c.CommandLine -match 'sbt.task.timings.threshold=50'), ([string]$c.CommandLine).Substring(0, [math]::Min(200, ([string]$c.CommandLine).Length)))
      }
    }
    # To a fixed point: a child can be seen in the same sample as its parent, in either order.
    do {
      $changed = $false
      foreach ($id in @($parentOf.Keys)) {
        if ($escapees.ContainsKey($id)) { continue }
        $pp = $parentOf[$id]
        # The parent must have started before the child, or its pid was reused by an unrelated process.
        # ... and was still alive then (last seen at most one sample interval before the child started).
        $related = $last.ContainsKey($pp) -and $last.ContainsKey($id) -and ($last[$pp].Start -le $last[$id].Start) -and ($seen[$pp].AddSeconds(2.5) -ge $last[$id].Start)
        if ($related -and ($inJob[$pp] -eq 1 -or $escapees.ContainsKey($pp))) { $escapees[$id] = $true; $changed = $true }
      }
    } while ($changed)
    if ($done) { break }
  }
  $sw.Stop()
  $exit = [AbabJob]::ExitCode()
  $own = [AbabJob]::JobCpu() - $job0
  $escaped = 0.0
  foreach ($id in $escapees.Keys) {
    $escaped += $last[$id].Cpu
    Add-Content -Encoding utf8 (Join-Path $Out "$safe.outside.txt") ("counted pid {0} {1}: {2:N1} s (started {3:HH:mm:ss}, last seen {4:HH:mm:ss})" -f $id, $last[$id].Name, $last[$id].Cpu, $last[$id].Start, $seen[$id])
  }
  $own += $escaped
  $busy = [AbabJob]::Busy() - $busy0
  $foreign = $busy - $own
  $count = [AbabJob]::JobProcesses() - $procs0
  $top = @{}
  foreach ($id in $last.Keys) {
    if ($inJob[$id] -eq 1 -or $escapees.ContainsKey($id)) { continue }
    $start = if ($base.ContainsKey($id) -and $base[$id].Start -eq $last[$id].Start) { $base[$id].Cpu } else { 0.0 }
    $n = $last[$id].Name; $top[$n] = ($top[$n] + ($last[$id].Cpu - $start))
  }
  $heavy = ($top.GetEnumerator() | Sort-Object Value -Descending | Select-Object -First 3 | ForEach-Object { "$($_.Key) $([math]::Round($_.Value, 1))" }) -join ', '
  $wall = $sw.Elapsed.TotalSeconds
  $line = "{0}: exit {1}, wall {2:N1} s, own CPU {3:N1} s ({4} processes, {11:N1} s of it outside the job), foreign CPU {5:N1} s ({6:N2} cores; sampled: {7}); before: waited {8} s, load {9:N2} cores; {10:HH:mm}" -f $s.label, $exit, $wall, $own, $count, $foreign, ($foreign / [math]::Max(1, $wall)), $heavy, $gate.Waited, $gate.Load, (Get-Date), $escaped
  Add-Content -Encoding utf8 $Summary $line
  Write-Host $line
}
Add-Content -Encoding utf8 $Summary 'abab-done'
