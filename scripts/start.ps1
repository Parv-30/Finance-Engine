<#
.SYNOPSIS
Starts Neo4j and then the application on this computer.

.DESCRIPTION
Neo4j is started in its own window, unless something already listens on its port. Close that
window, or press Ctrl+C in it, to stop Neo4j; stopping the application leaves it running. The
application works without Neo4j, so it is started even if Neo4j is not found.

When Neo4j is there, the graph is switched on for this start by setting
FINANCE_INTERESTS_GRAPH_ENABLED, unless that variable is already set. The application still
leaves it off if NEO4J_PASSWORD in .env is blank. This script does not read .env.

The website is built first, then the application runs in this window.

.EXAMPLE
.\scripts\start.ps1

.EXAMPLE
.\scripts\start.ps1 -SkipNeo4j -SkipWebBuild
#>
[CmdletBinding()]
param(
    # The folder that holds bin\neo4j.bat. When not given: NEO4J_HOME, else the newest version
    # in -Neo4jTools.
    [string] $Neo4jHome,

    [string] $Neo4jTools = 'D:\tools\neo4j',

    # The port checked to see whether Neo4j is already running. It does not change Neo4j's port.
    [ValidateRange(1, 65535)]
    [int] $Neo4jPort = 7687,

    [switch] $SkipNeo4j,

    [switch] $SkipWebBuild
)

$ErrorActionPreference = 'Stop'

function Test-Listening([int] $Port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $client.Connect('127.0.0.1', $Port)
        return $true
    } catch [System.Management.Automation.MethodInvocationException] {
        return $false
    } finally {
        $client.Close()
    }
}

function Find-Neo4jHome {
    if ($Neo4jHome) { return $Neo4jHome }
    if ($env:NEO4J_HOME) { return $env:NEO4J_HOME }
    # By version number: by name, 5.9 would come after 5.26.
    Get-ChildItem -Path $Neo4jTools -Directory -Filter 'neo4j-community-*' -ErrorAction SilentlyContinue |
        Sort-Object { [version] ($_.Name -replace '^neo4j-community-(\d+(\.\d+)+).*$', '$1') } |
        Select-Object -Last 1 -ExpandProperty FullName
}

# Says whether Neo4j is running or has been started.
function Start-Neo4j {
    if (Test-Listening $Neo4jPort) {
        Write-Host "Something already listens on port $Neo4jPort, so Neo4j is not started again."
        return $true
    }
    $folder = Find-Neo4jHome
    if (-not $folder -or -not (Test-Path -LiteralPath (Join-Path $folder 'bin\neo4j.bat'))) {
        Write-Warning 'Neo4j was not found. Give its folder with -Neo4jHome. Starting without it.'
        return $false
    }
    $folder = (Resolve-Path -LiteralPath $folder).ProviderPath
    Write-Host "Starting Neo4j from $folder in its own window."
    # neo4j.bat takes NEO4J_HOME over its own folder, so the two must agree.
    $before = $env:NEO4J_HOME
    $env:NEO4J_HOME = $folder
    try {
        Start-Process -FilePath (Join-Path $folder 'bin\neo4j.bat') -ArgumentList 'console' -WorkingDirectory $folder
    } finally {
        $env:NEO4J_HOME = $before
    }
    return $true
}

$graphBefore = $env:FINANCE_INTERESTS_GRAPH_ENABLED
# The application finds .env and its data folder from the working directory.
Push-Location -LiteralPath (Split-Path $PSScriptRoot -Parent)
try {
    if (-not $SkipNeo4j -and (Start-Neo4j) -and -not $graphBefore) {
        $env:FINANCE_INTERESTS_GRAPH_ENABLED = 'true'
    }

    # npm and Maven write warnings to stderr, which must not end the script.
    $ErrorActionPreference = 'Continue'
    if (-not $SkipWebBuild) {
        & npm.cmd --prefix web-ui run build
        if ($LASTEXITCODE -ne 0) {
            Write-Output 'The website did not build, so the application was not started.'
            Write-Output 'If it was never installed, run: npm --prefix web-ui ci'
            exit $LASTEXITCODE
        }
    }
    & .\mvnw.cmd spring-boot:run
    exit $LASTEXITCODE
} finally {
    # Run from a prompt, the script shares the session's environment and location.
    $env:FINANCE_INTERESTS_GRAPH_ENABLED = $graphBefore
    Pop-Location
}
