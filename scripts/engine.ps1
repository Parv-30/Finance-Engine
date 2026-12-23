<#
.SYNOPSIS
Lists, starts and retries the engine's runs on the application running on this computer.

.DESCRIPTION
Asks for the login password each time. It is not stored or printed, and is asked for only if what
listens on the port answers as the application does.

.EXAMPLE
.\scripts\engine.ps1 list -Status FAILED

.EXAMPLE
.\scripts\engine.ps1 start -Workflow marketdata.nav-collection -RunKey month-end

.EXAMPLE
.\scripts\engine.ps1 retry -RunId 0b8f3f0e-6f55-4a53-9d1b-2f6f3c1a7e10
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateSet('list', 'start', 'retry')]
    [string] $Action,

    # For start; narrows list.
    [string] $Workflow,

    # For start. Starting again with the same key gives the same run.
    [string] $RunKey,

    # For retry.
    [guid] $RunId,

    # For list.
    [ValidateSet('RUNNING', 'SUCCEEDED', 'FAILED')]
    [string] $Status,

    [ValidateRange(1, 200)]
    [int] $Limit = 50,

    # Only the port can be chosen, so the password never leaves this computer.
    [ValidateRange(1, 65535)]
    [int] $Port = 8090
)

$ErrorActionPreference = 'Stop'

if ($Action -eq 'start' -and -not $Workflow) {
    Write-Output 'start needs -Workflow.'
    exit 1
}
if ($Action -eq 'retry' -and -not $PSBoundParameters.ContainsKey('RunId')) {
    Write-Output 'retry needs -RunId.'
    exit 1
}

$base = "http://127.0.0.1:$Port"

# Without the password, the application answers 401 with a trace ID. This keeps the password from
# another program on the port by mistake; it is no proof against one that imitates the application.
function Test-Engine {
    try {
        Invoke-WebRequest -Uri "$base/api/v1/workflows" -UseBasicParsing -MaximumRedirection 0 | Out-Null
    } catch {
        $response = $_.Exception.Response
        return [bool] ($response -and [int] $response.StatusCode -eq 401 -and $response.Headers['X-Trace-Id'])
    }
    return $false
}

if (-not (Test-Engine)) {
    Write-Output "finance-engine is not on port $Port. Is the application running?"
    exit 1
}

$password = Read-Host -Prompt 'Password' -AsSecureString
$pair = 'owner:' + (New-Object System.Net.NetworkCredential('', $password)).Password
$headers = @{ Authorization = 'Basic ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair)) }
$pair = $null

$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession

# A redirect is not followed, as it could carry the password elsewhere.
function Invoke-Engine([string] $Method, [string] $Path, [string] $Body) {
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
    Invoke-Engine 'Get' '/api/v1/workflows' | Out-Null
    $cookie = $session.Cookies.GetCookies([uri] $base)['XSRF-TOKEN']
    if (-not $cookie) {
        throw 'The application sent no CSRF token.'
    }
    $headers['X-XSRF-TOKEN'] = $cookie.Value
}

function Show-Runs {
    $query = "limit=$Limit"
    if ($Workflow) { $query += '&workflow=' + [uri]::EscapeDataString($Workflow) }
    if ($Status) { $query += "&status=$Status" }
    $runs = Invoke-Engine 'Get' "/api/v1/runs?$query"
    if (-not $runs) {
        Write-Output 'No runs.'
        return
    }
    $table = $runs | Format-Table id, workflowName, runKey, status, createdAt -AutoSize | Out-String -Width 200
    Write-Output $table.Trim()
}

function Start-Run {
    $body = @{}
    if ($RunKey) { $body.runKey = $RunKey }
    Add-CsrfToken
    $path = '/api/v1/workflows/' + [uri]::EscapeDataString($Workflow) + '/runs'
    $started = Invoke-Engine 'Post' $path (ConvertTo-Json $body -Compress)
    Write-Output "Started run $($started.runId)"
}

function Restart-Run {
    Add-CsrfToken
    Invoke-Engine 'Post' "/api/v1/runs/$RunId/retry" | Out-Null
    Write-Output "Retrying run $RunId"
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
        'list' { Show-Runs }
        'start' { Start-Run }
        'retry' { Restart-Run }
    }
} catch {
    Write-Output (Get-FailureText $_)
    exit 1
}
