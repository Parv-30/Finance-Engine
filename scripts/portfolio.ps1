<#
.SYNOPSIS
Adds a SIP, or starts a backfill of past prices, on the application running on this computer.

.DESCRIPTION
Asks for the login password each time. It is not stored or printed, and is asked for only if what
listens on the port answers as the application does. No amount is printed.

.EXAMPLE
.\scripts\portfolio.ps1 add-sip -SchemeCode 100000 -Amount 1000 -DayOfMonth 5 -StartDate 2024-01-05

.EXAMPLE
.\scripts\portfolio.ps1 backfill

.EXAMPLE
.\scripts\portfolio.ps1 download-funds

Five years of prices for every Direct Growth fund; no SIP is needed.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateSet('add-sip', 'backfill', 'download-funds')]
    [string] $Action,

    # For add-sip.
    [int] $SchemeCode,

    # For add-sip. Rupees, with at most 2 decimal places.
    [string] $Amount,

    # For add-sip. 1 to 31; a shorter month uses its last day.
    [int] $DayOfMonth,

    # For add-sip, as yyyy-mm-dd.
    [string] $StartDate,

    # For add-sip, as yyyy-mm-dd; leave out for no end.
    [string] $EndDate,

    # Only the port can be chosen, so the password never leaves this computer.
    [ValidateRange(1, 65535)]
    [int] $Port = 8090
)

$ErrorActionPreference = 'Stop'

if ($Action -eq 'add-sip') {
    foreach ($name in 'SchemeCode', 'Amount', 'DayOfMonth', 'StartDate') {
        if (-not $PSBoundParameters.ContainsKey($name)) {
            Write-Output "add-sip needs -$name."
            exit 1
        }
    }
}

$base = "http://127.0.0.1:$Port"

# Without the password, the application answers 401 with a trace ID. This keeps the password from
# another program on the port by mistake; it is no proof against one that imitates the application.
function Test-Application {
    try {
        Invoke-WebRequest -Uri "$base/api/v1/portfolio/sips" -UseBasicParsing -MaximumRedirection 0 | Out-Null
    } catch {
        $response = $_.Exception.Response
        return [bool] ($response -and [int] $response.StatusCode -eq 401 -and $response.Headers['X-Trace-Id'])
    }
    return $false
}

if (-not (Test-Application)) {
    Write-Output "finance-engine is not on port $Port. Is the application running?"
    exit 1
}

$password = Read-Host -Prompt 'Password' -AsSecureString
$pair = 'owner:' + (New-Object System.Net.NetworkCredential('', $password)).Password
$headers = @{ Authorization = 'Basic ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair)) }
$pair = $null

$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession

# A redirect is not followed, as it could carry the password elsewhere.
function Invoke-Application([string] $Method, [string] $Path, [string] $Body) {
    $request = @{
        Method             = $Method
        Uri                = $base + $Path
        Headers            = $headers
        WebSession         = $session
        MaximumRedirection = 0
    }
    if ($Body) {
        $request.Body = $Body
        $request.ContentType = 'application/json'
    }
    Invoke-RestMethod @request
}

# A change needs the token the server puts in a cookie.
function Add-CsrfToken {
    Invoke-Application 'Get' '/api/v1/portfolio/sips' | Out-Null
    $cookie = $session.Cookies.GetCookies([uri] $base)['XSRF-TOKEN']
    if (-not $cookie) {
        throw 'The application sent no CSRF token.'
    }
    $headers['X-XSRF-TOKEN'] = $cookie.Value
}

function Add-Sip {
    $sip = [ordered] @{
        schemeCode = $SchemeCode
        amount     = $Amount
        dayOfMonth = $DayOfMonth
        startDate  = $StartDate
    }
    if ($EndDate) { $sip.endDate = $EndDate }
    Add-CsrfToken
    $added = Invoke-Application 'Post' '/api/v1/portfolio/sips' (ConvertTo-Json $sip -Compress)
    Write-Output "Added SIP $($added.id)"
}

function Start-Backfill([string] $Body) {
    Add-CsrfToken
    try {
        $job = Invoke-Application 'Post' '/api/v1/marketdata/nav-jobs' $Body
    } catch [System.Net.WebException] {
        if ($_.Exception.Response -and [int] $_.Exception.Response.StatusCode -eq 404) {
            throw 'This application cannot backfill yet.'
        }
        throw
    }
    Write-Output "Started backfill $($job.jobId)"
}

# The server's own words for a refusal; the request, which holds the password, is never shown.
function Get-FailureText($Failure) {
    # Windows PowerShell's own wording for this does not mention the redirect.
    if ($Failure.FullyQualifiedErrorId -like 'MaximumRedirect*') {
        return "Failed: $base answered with a redirect, which is not followed."
    }
    $exception = $Failure.Exception
    # Only these come from calling the server; anything else is reported in its own words.
    $response = if ($exception -is [System.Net.WebException]) { $exception.Response }
    if (-not $response) {
        if ($exception -is [System.Net.WebException]) {
            return "No answer from $base. Is the application running?"
        }
        return "Failed: $($exception.Message)"
    }
    $code = [int] $response.StatusCode
    if ($code -eq 401) {
        return '401: the password was refused.'
    }
    return "Request failed: $code $(Get-ProblemDetail $Failure)"
}

# Windows PowerShell may leave the body unread on the response instead of attaching it to the error.
function Get-ProblemDetail($Failure) {
    try {
        $body = $Failure.ErrorDetails.Message
        if (-not $body) {
            $stream = $Failure.Exception.Response.GetResponseStream()
            $stream.Position = 0
            $body = (New-Object System.IO.StreamReader($stream)).ReadToEnd()
        }
        return (ConvertFrom-Json $body).detail
    } catch {
        # Not every refusal has a body.
        return ''
    }
}

try {
    switch ($Action) {
        'add-sip' { Add-Sip }
        'backfill' { Start-Backfill '{"kind":"BACKFILL"}' }
        'download-funds' { Start-Backfill '{"kind":"BACKFILL","scope":"DIRECT_GROWTH"}' }
    }
} catch {
    Write-Output (Get-FailureText $_)
    exit 1
}
