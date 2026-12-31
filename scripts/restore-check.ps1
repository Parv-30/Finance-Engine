<#
.SYNOPSIS
Restores a backup made by backup.ps1 into the database finance_engine_restore and shows that it worked.

.DESCRIPTION
It cannot write to finance_engine. The database and the role it connects as are fixed, and before
restoring it asks the server whether that role may connect to finance_engine, belongs to another
role or may create databases or roles. It restores nothing unless the answer is no to all of them,
so the server itself refuses the role, whatever the backup file holds.

Set up once, as the PostgreSQL superuser. finance_engine must not be open to every role:

  createuser -h 127.0.0.1 -U postgres -W --pwprompt finance_restore
  createdb -h 127.0.0.1 -U postgres -W -O finance_restore finance_engine_restore
  psql -h 127.0.0.1 -U postgres -W -c "REVOKE CONNECT ON DATABASE finance_engine FROM PUBLIC"

The restore needs an empty database and nothing here removes one. The restored copy holds private
data, so drop it afterwards, and create it again before the next run:

  dropdb -h 127.0.0.1 -U postgres -W finance_engine_restore

psql and pg_restore ask for the password of finance_restore themselves, three times in all, so it
is not stored or printed here.

It shows that every table with data in the backup is there with the same number of rows. It does
not compare the values, nor the backup with finance_engine.

.EXAMPLE
.\scripts\restore-check.ps1
#>
[CmdletBinding()]
param(
    # The newest finance_engine backup in data\backup when not given.
    [string] $Backup,

    [ValidateRange(1, 65535)]
    [int] $Port = 5432,

    [string] $PgBin = 'C:\Program Files\PostgreSQL\17\bin'
)

$ErrorActionPreference = 'Stop'

# Not parameters: nothing given to this script can point it at another database.
$target = 'finance_engine_restore'
$role = 'finance_restore'

if (-not $Backup) {
    $folder = Join-Path (Split-Path $PSScriptRoot -Parent) 'data\backup'
    $Backup = Get-ChildItem -Path (Join-Path $folder 'finance_engine-*.dump') -ErrorAction SilentlyContinue |
        Sort-Object Name | Select-Object -Last 1 -ExpandProperty FullName
}
if (-not $Backup -or -not (Test-Path -LiteralPath $Backup -PathType Leaf)) {
    Write-Output 'No backup file was found. Make one with backup.ps1 or give it with -Backup.'
    exit 1
}
$file = (Resolve-Path -LiteralPath $Backup).ProviderPath

$psql = Join-Path $PgBin 'psql.exe'
$pgRestore = Join-Path $PgBin 'pg_restore.exe'
if (-not (Test-Path -LiteralPath $psql) -or -not (Test-Path -LiteralPath $pgRestore)) {
    Write-Output "psql.exe and pg_restore.exe are not both in $PgBin. Give their folder with -PgBin."
    exit 1
}

$connection = @('--host=127.0.0.1', "--port=$Port", "--username=$role", '--password', "--dbname=$target")
$query = $connection + @('--no-psqlrc', '--tuples-only', '--no-align')

# The tools write prompts and warnings to stderr, which must not end the script.
$ErrorActionPreference = 'Continue'

# The rows the backup holds, counted from the script pg_restore would run. No database is used.
$expected = @{}
$table = $null
& $pgRestore --data-only --file=- $file | ForEach-Object {
    if ($null -ne $table) {
        if ($_ -ceq '\.') { $table = $null } else { $expected[$table]++ }
    } elseif ($_ -cmatch '^COPY (\S+) .*FROM stdin;$') {
        $table = $Matches[1] -replace '"', ''
        $expected[$table] = 0
    }
}
if ($LASTEXITCODE -ne 0) {
    Write-Output "Reading the backup failed with exit code $LASTEXITCODE. Nothing was restored."
    exit 1
}
if ($expected.Count -eq 0) {
    Write-Output 'The backup holds no table data, so restoring it would show nothing.'
    exit 1
}

# One answer: safe, or the first reason not to restore. No double quotes: they do not reach psql.
$me = '(select oid from pg_roles where rolname = current_user)'
$check = @(
    'select case'
    "when exists (select 1 from pg_roles where oid = $me and (rolsuper or rolcreatedb or rolcreaterole))"
    "then 'privileged'"
    "when exists (select 1 from pg_auth_members where member = $me) then 'member'"
    "when exists (select 1 from pg_database where datname = 'finance_engine'"
    "and (datdba = $me or has_database_privilege(oid, 'CONNECT'))) then 'reaches'"
    "when current_database() <> '$target' then 'elsewhere'"
    'when exists (select 1 from pg_class c join pg_namespace n on n.oid = c.relnamespace'
    "where n.nspname not in ('pg_catalog', 'information_schema') and n.nspname !~ '^pg_toast') then 'notempty'"
    "else 'safe' end"
) -join ' '
$answer = "$(& $psql @query "--command=$check")".Trim()
if ($LASTEXITCODE -ne 0) {
    $answer = ''
}
if ($answer -cne 'safe') {
    $reasons = @{
        privileged = "The role $role may do more than restore: it is a superuser or may create databases or roles."
        member     = "The role $role is a member of another role."
        reaches    = "The role $role can connect to finance_engine. Revoke that first (see Get-Help)."
        elsewhere  = "psql is not connected to $target."
        notempty   = "$target is not empty. Drop it and create it again (see Get-Help)."
    }
    $reason = $reasons[$answer]
    if (-not $reason) {
        $reason = "$target could not be checked. Is it set up? See Get-Help."
    }
    Write-Output "$reason Nothing was restored."
    exit 1
}

& $pgRestore @connection --no-owner --no-privileges --single-transaction $file
if ($LASTEXITCODE -ne 0) {
    Write-Output "pg_restore failed with exit code $LASTEXITCODE. $target is left as it was."
    exit 1
}

$count = @(
    "select schemaname || '.' || tablename || '|' ||"
    "(xpath('/row/n/text()', query_to_xml(format('select count(*) as n from %I.%I', schemaname, tablename),"
    "false, true, '')))[1]::text"
    "from pg_tables where schemaname not in ('pg_catalog', 'information_schema') order by 1"
) -join ' '
$lines = & $psql @query "--command=$count"
if ($LASTEXITCODE -ne 0) {
    Write-Output "The restored tables could not be counted: psql failed with exit code $LASTEXITCODE."
    exit 1
}
$restored = @{}
foreach ($line in $lines) {
    $name, $rows = "$line".Trim() -split '\|'
    if ($rows) {
        $restored[$name] = [long] $rows
    }
}

$different = 0
foreach ($name in $expected.Keys | Sort-Object) {
    if ($restored.ContainsKey($name) -and $restored[$name] -eq $expected[$name]) {
        Write-Output "${name}: $($restored[$name]) rows"
    } else {
        $found = if ($restored.ContainsKey($name)) { "$($restored[$name]) rows" } else { 'no table' }
        Write-Output "${name}: the backup holds $($expected[$name]) rows, the database has $found"
        $different++
    }
}
if ($different -gt 0) {
    Write-Output "$target does not match the backup in $different tables. Do not rely on this backup."
    exit 1
}
Write-Output "The restore worked: $($expected.Count) tables in $target match $file"
Write-Output "That copy holds private data. Drop it when you are done (see Get-Help)."
