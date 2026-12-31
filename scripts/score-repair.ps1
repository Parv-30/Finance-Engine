<#
.SYNOPSIS
Scores the repair of a changed NAV file with the real model and writes docs\research\repair-score.md.

.DESCRIPTION
Runs twenty made-up faults three times: code alone, model alone, and both. Only made-up file lines
are sent. It makes about 25 model calls, never more than 30, at most one every 7 seconds, and they
count against your NVIDIA quota. Read docs\research\ai-terms-and-models.md first.

It needs NVIDIA_API_KEY and the database password in .env, and the local database
finance_engine_test, which it empties. Do not run it while tests are running.

.EXAMPLE
.\scripts\score-repair.ps1
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'

$root = Split-Path $PSScriptRoot -Parent
if (-not (Test-Path -LiteralPath (Join-Path $root '.env') -PathType Leaf)) {
    Write-Output 'No .env file was found in the project folder. It holds NVIDIA_API_KEY; see .env.example.'
    exit 1
}

# The application reads .env from the folder it is started in. The key is not read or shown here.
Push-Location $root
try {
    & .\mvnw.cmd -B test '-Dtest=RealModelScore' '-Drepairscore.real=true' '-Dsurefire.failIfNoSpecifiedTests=false'
    $result = $LASTEXITCODE
}
finally {
    Pop-Location
}
if ($result -eq 0) {
    Write-Output 'The scores are in docs\research\repair-score.md.'
}
exit $result
