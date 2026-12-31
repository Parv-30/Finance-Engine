<#
.SYNOPSIS
Writes a dated dump of the database to data\backup.

.DESCRIPTION
pg_dump asks for the database password itself, so it is not stored or printed here.
The file holds private data and is not encrypted.

To show that a backup can be restored, run restore-check.ps1.

To restore, create an empty database and load the file into it. Creating a database needs
a role that may do so, which the application's role may not:

  createdb -h 127.0.0.1 -U postgres -W -O finance <empty database>
  pg_restore -h 127.0.0.1 -U finance -W --no-owner --exit-on-error -d <empty database> <file>

.EXAMPLE
.\scripts\backup.ps1
#>
[CmdletBinding()]
param(
    # Letters, digits and underscores only: pg_dump would read anything more as connection settings.
    [ValidatePattern('^\w+$')]
    [string] $Database = 'finance_engine',

    [string] $User = 'finance',

    [ValidateRange(1, 65535)]
    [int] $Port = 5432,

    # data\backup in the project when not given.
    [string] $OutDir,

    [string] $PgBin = 'C:\Program Files\PostgreSQL\17\bin'
)

$ErrorActionPreference = 'Stop'

if (-not $OutDir) {
    $OutDir = Join-Path (Split-Path $PSScriptRoot -Parent) 'data\backup'
}
$pgDump = Join-Path $PgBin 'pg_dump.exe'
if (-not (Test-Path -LiteralPath $pgDump)) {
    Write-Output "pg_dump.exe is not in $PgBin. Give its folder with -PgBin."
    exit 1
}

$folder = (New-Item -ItemType Directory -Path $OutDir -Force).FullName
$file = Join-Path $folder ('{0}-{1}.dump' -f $Database, (Get-Date -Format 'yyyyMMdd-HHmmss'))
# The final name is given only to a finished dump, so a broken one is never taken for a backup.
$partial = "$file.partial"

try {
    # pg_dump writes its prompt and warnings to stderr, which must not end the script.
    $ErrorActionPreference = 'Continue'
    & $pgDump --host=127.0.0.1 "--port=$Port" "--username=$User" --password --format=custom "--file=$partial" $Database
    $code = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'

    if ($code -ne 0) {
        Write-Output "pg_dump failed with exit code $code. No backup was written."
        exit 1
    }
    Move-Item -LiteralPath $partial -Destination $file
    Write-Output "Backup written to $file"
    Write-Output 'It holds private data and is not encrypted.'
} finally {
    if (Test-Path -LiteralPath $partial) {
        Remove-Item -LiteralPath $partial -Force
    }
}
