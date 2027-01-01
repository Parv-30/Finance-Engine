<#
.SYNOPSIS
Measures the interest suggestions on made-up data and writes docs\research\interest-evaluation.md.

.DESCRIPTION
Measures learning (simulated), agreement of the Neo4j and Java paths, recovery from a killed and
wiped Neo4j, and speed with 5,000 items. Seeds are fixed, so all but the times come out the same
each run. It takes several minutes.

It starts its own Neo4j server from the installed program, with its data in a temporary folder and on
port 17687, and stops only that one. The installation and its data are not changed.

It needs the database password and NEO4J_PASSWORD, from the environment or from .env, and the local
database finance_engine_test, which it empties. Do not run it while tests are running. It needs about
2 GB of free memory.

.PARAMETER Neo4jHome
The folder Neo4j 5.26 is unzipped in. Its password must already be set.

.PARAMETER EnvFile
The file with DB_PASSWORD and NEO4J_PASSWORD; .env in the project folder if not given.

.EXAMPLE
.\scripts\evaluate-interests.ps1 -Neo4jHome D:\tools\neo4j\neo4j-community-5.26.35
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$Neo4jHome,
    [string]$EnvFile
)

$ErrorActionPreference = 'Stop'

$root = Split-Path $PSScriptRoot -Parent
if (-not $EnvFile) { $EnvFile = Join-Path $root '.env' }
if (-not (Test-Path -LiteralPath (Join-Path $Neo4jHome 'bin\neo4j.bat') -PathType Leaf)) {
    Write-Output "No Neo4j was found in $Neo4jHome."
    exit 1
}

# The passwords are only put in this process's environment, never shown, and taken out again.
$added = @()
$earlierHome = $env:NEO4J_HOME
if (Test-Path -LiteralPath $EnvFile -PathType Leaf) {
    foreach ($line in Get-Content -LiteralPath $EnvFile) {
        if ($line -match '^\s*(DB_PASSWORD|NEO4J_PASSWORD)\s*=(.*)$') {
            $name = $Matches[1]
            $value = $Matches[2].Trim()
            if (-not [Environment]::GetEnvironmentVariable($name)) {
                [Environment]::SetEnvironmentVariable($name, $value)
                $added += $name
            }
        }
    }
}

Push-Location $root
try {
    if (-not $env:NEO4J_PASSWORD) {
        Write-Output 'NEO4J_PASSWORD is not set, in the environment or in .env.'
        exit 1
    }
    $env:NEO4J_HOME = (Resolve-Path -LiteralPath $Neo4jHome).Path
    & .\mvnw.cmd -B test '-Dtest=InterestEvaluation' '-Dneo4j.test.wipe=true' '-Dsurefire.failIfNoSpecifiedTests=false'
    $result = $LASTEXITCODE
}
finally {
    foreach ($name in $added) { [Environment]::SetEnvironmentVariable($name, $null) }
    $env:NEO4J_HOME = $earlierHome
    Pop-Location
}
if ($result -eq 0) {
    Write-Output 'The figures are in docs\research\interest-evaluation.md.'
}
exit $result
