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
if ($FinalMaintenance) {
    $hostName = 'ep-cool-bread-banlwi86.c-8.eu-central-1.aws.neon.tech'
    $database = 'neondb'
    $role = 'neondb_owner'
    Write-Output 'Final maintenance target: Qaryati production Neon / neondb / neondb_owner.'
} else {
    $hostName = (Read-Host 'Direct Neon hostname from the production branch').Trim()
    $database = (Read-Host 'Production database name from the Neon console').Trim()
    $role = (Read-Host 'Authorized Neon inspection or backup role').Trim()
    if ($hostName -cnotmatch '^ep-[a-z0-9-]+(?:\.[a-z0-9-]+)*\.neon\.tech$' -or
            $hostName.Split('.')[0].EndsWith('-pooler') -or $database -cnotmatch '^[A-Za-z0-9_][A-Za-z0-9_-]{0,62}$' -or
            [string]::IsNullOrWhiteSpace($role)) {
        throw 'Supply the direct Neon target, database and authorized role.'
    }
}

function Assert-BackupIdentity([string[]]$Output, [string]$ExpectedDatabase, [string]$ExpectedRole) {
    # Neon terminates client TLS at its proxy. pg_stat_ssl describes the PostgreSQL backend leg.
    # psql reports the client leg for the same connection used by the identity query.
    if (!($Output -cmatch '^(?:[^|]+\|TLSv1\.[23]\s*$|SSL connection \(protocol:\s*TLSv1\.[23],)')) {
        throw 'Client TLS evidence was missing from psql connection information.'
    }
    $rows = @($Output | Where-Object { $_.StartsWith('qaryati-backup-identity=') })
    if ($rows.Count -ne 1) { throw 'Expected exactly one database identity record from psql.' }
    try { $identity = $rows[0].Substring('qaryati-backup-identity='.Length) | ConvertFrom-Json }
    catch { throw 'Invalid database identity record from psql.' }
    if ($identity.database -cne $ExpectedDatabase) { throw 'Authenticated database does not match the requested target.' }
    if ($identity.role -cne $ExpectedRole) { throw 'Authenticated PostgreSQL role does not match the requested role.' }
    if ($identity.version -cne '180007') { throw 'PostgreSQL server version does not match the rehearsed version 18.7.' }
    if ($identity.read_only -cne 'on' -or $identity.default_read_only -cne 'on') {
        throw 'Both session default and current transaction must be read-only.'
    }
    if ($null -eq $identity.failed -or $identity.failed -ne 0) { throw 'Flyway reports failed migration rows or an invalid failure count.' }
    if ($identity.applied -cne ((1..23) -join ',')) { throw 'Successful Flyway history must be exactly V1 through V23.' }
}

function Confirm-BackupConnection {
    $psql = Join-Path $PostgresBin 'psql.exe'
    $query = @'
SELECT 'qaryati-backup-identity=' || json_build_object(
    'database', current_database(), 'role', current_user,
    'version', current_setting('server_version_num'),
    'read_only', current_setting('transaction_read_only'),
    'default_read_only', current_setting('default_transaction_read_only'),
    'applied', (SELECT string_agg(version, ',' ORDER BY version::int)
                  FROM public.flyway_schema_history WHERE success AND version IS NOT NULL),
    'failed', (SELECT count(*) FROM public.flyway_schema_history WHERE NOT success))::text;
'@
    $originalPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $output = @(& $psql -X -w -qAt -v ON_ERROR_STOP=1 -v VERBOSITY=sqlstate -c '\conninfo' -c $query 2>&1)
        $code = $LASTEXITCODE
    } finally { $ErrorActionPreference = $originalPreference }
    if ($code -ne 0) {
        $diagnostic = $output -join "`n"
        $cause = switch -Regex ($diagnostic) {
            'channel binding' { 'required channel binding was not negotiated'; break }
            'certificate|SSL error|TLS error|does not support SSL' { 'TLS or certificate verification failed'; break }
            'password authentication failed|no password supplied|\b28P01\b|\b28000\b' { 'authentication failed'; break }
            '\b42P01\b' { 'Flyway history table is missing'; break }
            '\b42501\b' { 'permission to read the Flyway history was denied'; break }
            'timeout|could not translate|connection refused|network is unreachable' { 'network connection failed'; break }
            default { 'connection or identity query failed' }
        }
        throw "Read-only Neon inspection failed: $cause (psql exit $code)."
    }
    Assert-BackupIdentity @($output | ForEach-Object { [string]$_ }) $database $role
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
    $env:PGUSER = $role
    $secret = Read-Host 'Neon password' -AsSecureString
    try {
        if ($secret.Length -eq 0) { throw 'A Neon password is required.' }
        $env:PGPASSWORD = [Net.NetworkCredential]::new('', $secret).Password
    } finally { $secret.Dispose() }
    $env:PGSSLMODE = 'verify-full'
    $env:PGSSLROOTCERT = $ca.FullName
    $env:PGCHANNELBINDING = 'require'
    $env:PGGSSENCMODE = 'disable'
    $env:PGCONNECT_TIMEOUT = '15'
    $env:PGOPTIONS = '-c default_transaction_read_only=on'

    Confirm-BackupConnection
    Write-Output 'Verified Neon identity, client TLS, read-only session and successful Flyway V1-V23 history.'

    function Get-MaintenanceWriterSnapshot {
        $snapshot = @(& (Join-Path $PostgresBin 'psql.exe') -X -w -qAt -v ON_ERROR_STOP=1 `
            -f (Join-Path $PSScriptRoot 'inspect-photo-release-writers.sql'))
        if ($LASTEXITCODE -ne 0 -or $snapshot.Count -ne 7) { throw 'Read-only writer inspection failed.' }
        $snapshot
    }

    function Assert-MaintenanceWriterSnapshot([string[]]$Snapshot) {
        foreach ($value in 'full_activity_visibility=true','other_client_sessions=0','other_client_transactions=0',
                'replication_apply_workers=0','enabled_replication_subscriptions=0','prepared_transactions=0',
                'pg_cron_installed_here=false') {
            if ($Snapshot -cnotcontains $value) { throw "Final writer snapshot did not confirm: $value" }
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
        Confirm-BackupConnection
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
