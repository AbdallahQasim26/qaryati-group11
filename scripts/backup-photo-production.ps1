param(
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin',
    [string]$BackupRoot = 'C:\Users\Abdallah\Qaryati-Secure-Backups',
    [string]$TrustedCa = 'C:\Users\Abdallah\neon-ca-bundle.pem',
    [switch]$InspectWritersOnly,
    [switch]$FinalMaintenance
)

$ErrorActionPreference = 'Stop'
if ($InspectWritersOnly -and $FinalMaintenance) { throw 'Choose one maintenance mode.' }
$root = Get-Item -LiteralPath $BackupRoot
$ca = Get-Item -LiteralPath $TrustedCa
if (!$root.PSIsContainer -or !($root.Attributes -band [IO.FileAttributes]::Encrypted) -or
        ($root.Attributes -band [IO.FileAttributes]::ReparsePoint) -or $ca.PSIsContainer) {
    throw 'The existing EFS directory and trusted CA file are required.'
}
foreach ($binary in 'psql.exe','pg_dump.exe','pg_restore.exe') {
    $program = Join-Path $PostgresBin $binary
    if (!(Test-Path -LiteralPath $program -PathType Leaf)) { throw "Missing $binary" }
    $version = & $program --version
    if ($LASTEXITCODE -ne 0 -or $version -notmatch '\(PostgreSQL\) 18\.') {
        throw "PostgreSQL 18 tooling required: $binary"
    }
}
$hostName = (Read-Host 'Direct Neon hostname from the production branch').Trim()
$database = (Read-Host 'Production database name from the Neon console').Trim()
if ($hostName -cnotmatch '^ep-[a-z0-9-]+(?:\.[a-z0-9-]+)*\.neon\.tech$' -or
        $hostName.Split('.')[0].EndsWith('-pooler') -or $database -cnotmatch '^[A-Za-z0-9_][A-Za-z0-9_-]{0,62}$') {
    throw 'Supply the direct production Neon target.'
}
$saved = @{}
foreach ($entry in (Get-ChildItem Env: | Where-Object Name -Like 'PG*')) {
    $saved[$entry.Name] = $entry.Value
    [Environment]::SetEnvironmentVariable($entry.Name, $null, 'Process')
}
try {
    $env:PGHOST = $hostName
    $env:PGPORT = '5432'
    $env:PGDATABASE = $database
    $env:PGUSER = (Read-Host 'Authorized Neon inspection or backup role').Trim()
    $env:PGPASSWORD = [Net.NetworkCredential]::new('', (Read-Host 'Neon password' -AsSecureString)).Password
    $env:PGSSLMODE = 'verify-full'
    $env:PGSSLROOTCERT = $ca.FullName
    $env:PGCHANNELBINDING = 'require'
    $env:PGCONNECT_TIMEOUT = '15'
    $env:PGOPTIONS = '-c default_transaction_read_only=on'

    $identity = & (Join-Path $PostgresBin 'psql.exe') -X -w -At -v ON_ERROR_STOP=1 -c @'
SELECT current_database() || '|' || current_setting('server_version_num') || '|'
    || current_setting('transaction_read_only') || '|'
    || (SELECT string_agg(version, ',' ORDER BY version::int) FROM public.flyway_schema_history WHERE success AND version IS NOT NULL) || '|'
    || (SELECT count(*) FROM public.flyway_schema_history WHERE NOT success);
'@
    $versions = (1..23) -join ','
    if ($LASTEXITCODE -ne 0 -or $identity -cne "$database|180007|on|$versions|0") {
        throw 'The selected target is not the verified read-only PostgreSQL 18.7/V23 database. Stop and recheck.'
    }

    function Get-MaintenanceWriterSnapshot {
        $snapshot = @(& (Join-Path $PostgresBin 'psql.exe') -X -w -qAt -v ON_ERROR_STOP=1 `
            -f (Join-Path $PSScriptRoot 'inspect-photo-release-writers.sql'))
        if ($LASTEXITCODE -ne 0 -or $snapshot.Count -ne 7) { throw 'Read-only writer inspection failed.' }
        $snapshot
    }

    function Assert-MaintenanceWriterSnapshot([string[]]$Snapshot) {
        foreach ($value in 'full_activity_visibility=true','other_client_sessions=0','other_client_transactions=0',
                'replication_apply_workers=0','enabled_replication_subscriptions=0','prepared_transactions=0') {
            if ($Snapshot -cnotcontains $value) { throw 'Writer inspection is incomplete or found another session or transaction.' }
        }
    }

    if ($InspectWritersOnly) {
        Get-MaintenanceWriterSnapshot
        return
    }
    if ($FinalMaintenance) {
        if ((Read-Host 'After stopping all writers and scheduled jobs, enter WRITERS-STOPPED') -cne 'WRITERS-STOPPED') {
            throw 'Final maintenance backup was not confirmed.'
        }
        $snapshot = Get-MaintenanceWriterSnapshot
        $snapshot
        Assert-MaintenanceWriterSnapshot $snapshot
    }
    $stamp = (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0,8)
    $directory = New-Item -ItemType Directory -Path (Join-Path $root.FullName "photo-release-$stamp")
    $owner = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl = Get-Acl -LiteralPath $directory.FullName
    $acl.SetAccessRuleProtection($true,$false)
    $rule = [Security.AccessControl.FileSystemAccessRule]::new($owner, 'FullControl',
            'ContainerInherit,ObjectInherit', 'None', 'Allow')
    $acl.SetAccessRule($rule)
    Set-Acl -LiteralPath $directory.FullName -AclObject $acl
    $private = Get-Acl -LiteralPath $directory.FullName
    $access = @($private.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]))
    if (!$private.AreAccessRulesProtected -or $access.Count -ne 1 -or $access[0].IdentityReference.Value -ne $owner.Value -or
            !((Get-Item -LiteralPath $directory.FullName).Attributes -band [IO.FileAttributes]::Encrypted)) {
        throw 'The backup directory did not retain its private ACL and EFS protection.'
    }
    $dump = Join-Path $directory.FullName 'qaryati-pre-v24-v25.dump'
    if (Test-Path -LiteralPath $dump) { throw 'Refusing to overwrite an existing backup.' }
    & (Join-Path $PostgresBin 'pg_dump.exe') --no-password --format=custom --serializable-deferrable --file=$dump
    if ($LASTEXITCODE -ne 0) { throw 'Backup failed. Do not use the partial file.' }
    $file = Get-Item -LiteralPath $dump
    $fileAcl = Get-Acl -LiteralPath $dump
    $fileAccess = @($fileAcl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]))
    if (!($file.Attributes -band [IO.FileAttributes]::Encrypted) -or $fileAccess.Count -ne 1 -or
            $fileAccess[0].IdentityReference.Value -ne $owner.Value) { throw 'Backup encryption or file access verification failed.' }
    & (Join-Path $PostgresBin 'pg_restore.exe') --list $dump | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Backup archive inventory could not be read.' }
    if ($FinalMaintenance) {
        $snapshot = Get-MaintenanceWriterSnapshot
        Assert-MaintenanceWriterSnapshot $snapshot
        Write-Output 'Read-only writer snapshots passed before and after the backup.'
    }
    $hash = (Get-FileHash -LiteralPath $dump -Algorithm SHA256).Hash
    "$hash  $($file.Name)" | Set-Content -LiteralPath (Join-Path $directory.FullName 'backup.sha256') -Encoding ASCII
    Write-Output "Backup path=$dump"
    Write-Output "Bytes=$($file.Length) | SHA-256=$hash | EFS=true | PrivateACL=true | ArchiveList=true"
} finally {
    foreach ($entry in (Get-ChildItem Env: | Where-Object Name -Like 'PG*')) {
        [Environment]::SetEnvironmentVariable($entry.Name, $null, 'Process')
    }
    foreach ($entry in $saved.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($entry.Key,$entry.Value,'Process')
    }
}
