# Regenerates excel-xirr-cases.txt: seeded, made-up cash flows with the answers Excel's XIRR gives.
# Needs Windows and desktop Excel. It starts its own hidden Excel and leaves any other one alone.
#   powershell -NoProfile -ExecutionPolicy Bypass -File generate-excel-xirr-cases.ps1
param(
    [int]$Seed = 20260101,
    [string]$OutFile = (Join-Path $PSScriptRoot 'excel-xirr-cases.txt')
)
$ErrorActionPreference = 'Stop'
$inv = [Globalization.CultureInfo]::InvariantCulture
$rng = New-Object System.Random $Seed
$cases = New-Object System.Collections.ArrayList

function Uniform([double]$low, [double]$high) { $low + ($high - $low) * $rng.NextDouble() }
function Whole([int]$low, [int]$high) { $rng.Next($low, $high + 1) }
function StartDate { (Get-Date -Year 2005 -Month 1 -Day 1).Date.AddDays((Whole 0 5800)) }
function Flow([datetime]$date, [double]$amount) {
    [pscustomobject]@{ Date = $date; Amount = [math]::Round($amount, 2) }
}
# Flows are kept oldest first because Excel takes the first row as the start date.
function Add-Case([string]$category, $flows) {
    $sorted = @($flows | Sort-Object -Property Date)
    $id = '{0}-{1:D3}' -f $category, (@($cases | Where-Object { $_.Category -eq $category }).Count + 1)
    [void]$cases.Add([pscustomobject]@{ Id = $id; Category = $category; Flows = $sorted })
}

# Monthly buys on a random-walk price, optionally with sells, ending in a valuation.
function Sip([double]$drift, [int]$minMonths, [int]$maxMonths, [int]$sells, [switch]$SellAll) {
    $start = StartDate
    $months = Whole $minMonths $maxMonths
    $instalment = 500 * (Whole 1 40)
    $price = Uniform 10 500
    $units = 0.0
    $sellMonths = @(for ($s = 0; $s -lt $sells; $s++) { Whole 2 ($months - 1) })
    $flows = @()
    for ($m = 0; $m -lt $months; $m++) {
        $price = [math]::Max(1.0, $price * (1 + $drift + (Uniform -0.05 0.05)))
        $date = $start.AddMonths($m)
        $flows += Flow $date (-$instalment)
        $units += $instalment / $price
        if ($sellMonths -contains $m) {
            $sold = $units * (Uniform 0.1 0.7)
            $units -= $sold
            $flows += Flow $date.AddDays((Whole 1 20)) ($sold * $price)
        }
    }
    $end = $start.AddMonths($months).AddDays((Whole 0 25))
    $flows += Flow $end ($units * $price)
    if ($SellAll) { $flows[-1].Date = $end.AddDays((Whole 1 400)) }
    $flows
}

function LumpSum([int]$days, [double]$multiple) {
    $start = StartDate
    $paid = Uniform 1000 1000000
    @((Flow $start (-$paid)), (Flow $start.AddDays($days) ($paid * $multiple)))
}

for ($i = 0; $i -lt 50; $i++) { Add-Case 'sip-gain' (Sip 0.012 12 120 0) }
for ($i = 0; $i -lt 40; $i++) { Add-Case 'sip-loss' (Sip -0.02 6 60 0) }
for ($i = 0; $i -lt 30; $i++) { Add-Case 'sip-redemption' (Sip (Uniform -0.01 0.015) 12 96 (Whole 1 4)) }
for ($i = 0; $i -lt 15; $i++) { Add-Case 'sip-sold-all' (Sip (Uniform -0.01 0.015) 6 60 1 -SellAll) }
for ($i = 0; $i -lt 30; $i++) { $d = Whole 365 5000; Add-Case 'lump-gain' (LumpSum $d (1 + (Uniform 0.001 0.25) * $d / 365)) }
for ($i = 0; $i -lt 30; $i++) { Add-Case 'lump-loss' (LumpSum (Whole 365 3000) (Uniform 0.05 0.999)) }
for ($i = 0; $i -lt 30; $i++) { Add-Case 'short-small-move' (LumpSum (Whole 2 364) (Uniform 0.93 1.07)) }
for ($i = 0; $i -lt 20; $i++) { Add-Case 'short-big-move' (LumpSum (Whole 1 90) (Uniform 0.5 1.6)) }
for ($i = 0; $i -lt 10; $i++) { Add-Case 'short-sip' (Sip (Uniform -0.02 0.02) 3 11 0) }
foreach ($d in 1, 30, 364, 365, 366, 730) {
    foreach ($m in 0.99, 1.0, 1.01) { Add-Case 'boundary' (LumpSum $d $m) }
}

# No answer is possible.
for ($i = 0; $i -lt 5; $i++) {
    $s = StartDate
    Add-Case 'no-answer-only-paid' @((Flow $s (-(Uniform 100 9000))), (Flow $s.AddDays((Whole 1 900)) (-(Uniform 100 9000))))
    Add-Case 'no-answer-only-received' @((Flow $s (Uniform 100 9000)), (Flow $s.AddDays((Whole 1 900)) (Uniform 100 9000)))
    Add-Case 'no-answer-same-day' @((Flow $s (-1000)), (Flow $s (Uniform 500 1500)))
    Add-Case 'no-answer-worth-nothing' @((Flow $s (-(Uniform 100 9000))), (Flow $s.AddDays((Whole 30 900)) 0))
}

# Random signs: several sign changes, so there can be none, one or several rates.
for ($i = 0; $i -lt 50; $i++) {
    $date = StartDate
    $flows = @(Flow $date (-(Uniform 1000 10000)))
    $n = Whole 3 9
    for ($k = 0; $k -lt $n; $k++) {
        $date = $date.AddDays((Whole 20 500))
        $sign = 1
        if ($rng.NextDouble() -lt 0.5) { $sign = -1 }
        $flows += Flow $date ($sign * (Uniform 500 15000))
    }
    Add-Case 'sign-changes' $flows
}
# Two rates by construction: -P, +P(a+b), -Pab at yearly steps solves to factors a and b.
foreach ($pair in @(@(1.1, 1.2), @(0.9, 1.3), @(1.05, 1.06), @(0.5, 2.0), @(0.8, 0.95), @(1.0, 1.5))) {
    $s = (Get-Date -Year 2021 -Month 1 -Day 1).Date
    Add-Case 'two-rates' @((Flow $s (-10000)), (Flow $s.AddDays(365) (10000 * ($pair[0] + $pair[1]))),
        (Flow $s.AddDays(730) (-10000 * $pair[0] * $pair[1])))
}
# Three rates by construction.
foreach ($t in @(@(0.8, 1.1, 1.5), @(1.05, 1.15, 1.25))) {
    $s = (Get-Date -Year 2021 -Month 1 -Day 1).Date
    $a, $b, $c = $t
    Add-Case 'three-rates' @((Flow $s (-10000)), (Flow $s.AddDays(365) (10000 * ($a + $b + $c))),
        (Flow $s.AddDays(730) (-10000 * ($a * $b + $a * $c + $b * $c))), (Flow $s.AddDays(1095) (10000 * $a * $b * $c)))
}
# Returns far outside ordinary ranges.
foreach ($x in @(@(365, 0.0001), @(365, 0.0005), @(365, 0.001), @(365, 0.01), @(365, 30), @(365, 37), @(365, 39),
        @(365, 100), @(30, 1.3), @(30, 1.4), @(7, 2.0), @(1, 1.0099), @(1, 1.011), @(1, 0.981), @(1, 0.979), @(10, 0.5))) {
    Add-Case 'extreme' (LumpSum $x[0] $x[1])
}

# ---- Excel ----
$before = @(Get-Process -Name EXCEL -ErrorAction SilentlyContinue | ForEach-Object Id)
Add-Type -Namespace Native -Name Window -MemberDefinition '[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(System.IntPtr hWnd, out uint processId);'
$excel = New-Object -ComObject Excel.Application
[uint32]$excelId = 0
[void][Native.Window]::GetWindowThreadProcessId([IntPtr]$excel.Hwnd, [ref]$excelId)
if ($before -contains [int]$excelId) { throw 'COM handed back an Excel that was already running; nothing was touched.' }

$guesses = '0.1', '-0.9', '-0.5', '0', '0.5', '2', '20'
$lines = New-Object System.Collections.ArrayList
$book = $null
try {
    $excel.Visible = $false
    $excel.DisplayAlerts = $false
    $book = $excel.Workbooks.Add()
    $sheet = $book.Worksheets.Item(1)
    foreach ($case in $cases) {
        $n = $case.Flows.Count
        [void]$sheet.Cells.Clear()
        for ($r = 0; $r -lt $n; $r++) {
            $sheet.Cells.Item($r + 1, 1).Value2 = [double]$case.Flows[$r].Amount
            $sheet.Cells.Item($r + 1, 2).Value2 = [double]$case.Flows[$r].Date.ToOADate()
        }
        $values = "A1:A$n"
        $dates = "B1:B$n"
        $answers = @()
        for ($g = 0; $g -lt $guesses.Count; $g++) {
            $row = $g + 1
            # the first is Excel's plain XIRR with no guess given
            $guess = ''
            if ($g -gt 0) { $guess = ",$($guesses[$g])" }
            $sheet.Cells.Item($row, 4).Formula = "=XIRR($values,$dates$guess)"
            # net present value at Excel's own rate, relative to the money moved: shows a false answer
            $sheet.Cells.Item($row, 5).Formula = "=ABS(SUMPRODUCT($values/(1+D$row)^(($dates-B1)/365)))/SUMPRODUCT(ABS($values)/(1+D$row)^(($dates-B1)/365))"
        }
        $excel.Calculate()
        for ($g = 0; $g -lt $guesses.Count; $g++) {
            $rate = $sheet.Cells.Item($g + 1, 4).Value2
            $residual = $sheet.Cells.Item($g + 1, 5).Value2
            if ($rate -is [double]) {
                $shown = 'ERR'
                if ($residual -is [double]) { $shown = $residual.ToString('E2', $inv) }
                $answers += '{0}={1}@{2}' -f $guesses[$g], $rate.ToString('R', $inv), $shown
            } else {
                $answers += '{0}={1}' -f $guesses[$g], $sheet.Cells.Item($g + 1, 4).Text
            }
        }
        $flowText = @($case.Flows | ForEach-Object { $_.Date.ToString('yyyy-MM-dd', $inv) + ':' + $_.Amount.ToString('0.00', $inv) }) -join ','
        [void]$lines.Add("$($case.Id)|$($answers -join ';')|$flowText")
    }
    $header = @(
        "# Made-up cash flows with Excel's XIRR answers. Written by generate-excel-xirr-cases.ps1; do not edit.",
        "# Excel $($excel.Version) build $($excel.Build), seed $Seed.",
        '# id|guess=rate@relativeNpv or guess=error, separated by ;|date:amount, oldest first')
    [IO.File]::WriteAllLines($OutFile, [string[]]($header + $lines))
    Write-Output "Wrote $($lines.Count) cases to $OutFile"
} finally {
    if ($book) { $book.Close($false) }
    # A file opened from the desktop can land in this instance; never quit on top of it.
    if ($excel.Workbooks.Count -eq 0) { $excel.Quit() } else { $excel.Visible = $true }
    [void][Runtime.InteropServices.Marshal]::ReleaseComObject($excel)
    $excel = $null
    [GC]::Collect()
    [GC]::WaitForPendingFinalizers()
}
