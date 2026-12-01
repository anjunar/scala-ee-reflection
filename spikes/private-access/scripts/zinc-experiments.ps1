# Question 6: what incremental compilation does when the author changes a private member of an opted-in class, and
# what a stale accessor does. Edits fixture/src/main/scala/ext/Persistence.scala (OrderRecord) in four ways, each
# followed by the same steps, then restores the file from git:
#
#   A  rename   `private var customer` -> `client`
#   B  retype   `private var amount: Double` -> `BigDecimal`
#   C  insert   `private var discount: Double` before `amount` (same type: every later index shifts by one)
#   D  insert   `private var archived: Boolean` after `paid` (only the index of the read-only `version` shifts)
#
# Run it against a fresh action cache: sbt 2 replays cached compile results (also failures) for inputs it has seen,
# which makes a repeated run show the cache, not Zinc. Start the sbt server with SBT_LOCAL_CACHE set to an empty
# directory (README.md).
#
# Steps after each edit (evidence files q6-<edit>-<step>.txt):
#   1 `app/run`              which projects Zinc recompiles (fixture? meta, the generated class? app?), and the run
#                            with the run-time layout check of the stand-in runtime
#   2 `app/run --no-verify`  the same run without the check: what the stale delegation does
#   3 `meta/clean; meta/compile`  the generated class compiled again without being regenerated: the compile-time check
#
#   pwsh scripts/zinc-experiments.ps1
$ErrorActionPreference = 'Stop'
$spike  = Split-Path -Parent $PSScriptRoot
$file   = Join-Path $spike 'fixture\src\main\scala\ext\Persistence.scala'
$record = Join-Path $PSScriptRoot 'record.ps1'

function Edit-Fixture([hashtable]$Replacements) {
    $text = Get-Content $file -Raw
    foreach ($k in $Replacements.Keys) {
        if (-not $text.Contains($k)) { throw "not found in Persistence.scala: $k" }
        $text = $text.Replace($k, $Replacements[$k])
    }
    Set-Content -NoNewline -Encoding utf8 $file $text
}

# Step 3 of the previous edit leaves meta cleaned: compile the restored state first, so that step 1 shows Zinc's own
# invalidation and not a rebuild of missing classes.
function Prepare-Baseline {
    Restore-Fixture
    Push-Location $spike
    try { & sbt --client 'app/compile' | Out-Null } finally { Pop-Location }
}

function Restore-Fixture {
    Push-Location $spike
    try { git checkout -- 'fixture/src/main/scala/ext/Persistence.scala' } finally { Pop-Location }
}

function Invoke-Steps([string]$Edit) {
    & $record -Name "q6-$Edit-1-run" -Command 'app/run' | Out-Null
    & $record -Name "q6-$Edit-2-no-verify" -Command 'app/run --no-verify' | Out-Null
    & $record -Name "q6-$Edit-3-meta-recompiled" -Command 'meta/clean; meta/compile' | Out-Null
}

Restore-Fixture
& $record -Name 'q6-0-baseline' -Command 'app/run' | Out-Null

try {
    Prepare-Baseline
    Edit-Fixture @{
        'private var customer: String = null' = 'private var client: String   = null'
        'OrderRecord($id, $customer,'         = 'OrderRecord($id, $client,'
        'r.customer = row(1)'                 = 'r.client = row(1)'
    }
    Invoke-Steps 'a-rename'
} finally { Restore-Fixture }

try {
    Prepare-Baseline
    Edit-Fixture @{
        'private var amount: Double   = 0.0'           = 'private var amount: BigDecimal = BigDecimal(0)'
        'def total: Double            = if paid then 0.0 else amount' = 'def total: Double            = if paid then 0.0 else amount.toDouble'
        'r.amount = row(2).asInstanceOf[Double]'        = 'r.amount = BigDecimal(row(2).asInstanceOf[Double])'
    }
    Invoke-Steps 'b-retype'
} finally { Restore-Fixture }

try {
    Prepare-Baseline
    Edit-Fixture @{
        "  private var amount: Double   = 0.0" = "  private var discount: Double = 0.0`n  private var amount: Double   = 0.0"
    }
    Invoke-Steps 'c-insert'
} finally { Restore-Fixture }

try {
    Prepare-Baseline
    Edit-Fixture @{
        '  private var paid: Boolean    = false' = "  private var paid: Boolean    = false`n  private var archived: Boolean = false"
    }
    Invoke-Steps 'd-insert-before-read'
} finally { Restore-Fixture }

& $record -Name 'q6-9-restored' -Command 'app/run' | Out-Null
Get-ChildItem (Join-Path $spike '..\..\docs\ap0r\q10-evidence') -Filter 'q6-*' | Select-Object Name, Length
