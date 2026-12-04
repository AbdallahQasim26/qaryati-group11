param(
    [Parameter(Mandatory)][string]$Jar,
    [Parameter(Mandatory)][string]$ExpectedTarget,
    [Parameter(Mandatory)][ValidateSet(23,24)][int]$ExpectedCurrent,
    [Parameter(Mandatory)][string]$Backup,
    [Parameter(Mandatory)][ValidatePattern('^[A-Fa-f0-9]{64}$')][string]$BackupSha256,
    [Parameter(Mandatory)][string]$RestoreReceipt,
    [switch]$AuthorizeV24
)

$ErrorActionPreference = 'Stop'
if ($ExpectedCurrent -eq 23 -and -not $AuthorizeV24) {
    throw 'V24 requires explicit authorization before a coordinated V24–V25 upgrade.'
}
if ($ExpectedCurrent -eq 24 -and $AuthorizeV24) {
    throw 'With V24 already applied, authorize V25 only.'
}
$backupFile = Get-Item -LiteralPath $Backup
if ($backupFile.PSIsContainer -or -not ($backupFile.Attributes -band [IO.FileAttributes]::Encrypted)) {
    throw 'A verified EFS-encrypted backup file is required.'
}
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')).TrimEnd('\')
if ($backupFile.FullName.StartsWith($workspace + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'The encrypted backup must be outside the repository.'
}
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $backupFile.FullName).Hash -ine $BackupSha256) {
    throw 'Backup checksum mismatch.'
}
$verified = Get-Item -LiteralPath $RestoreReceipt
if ($verified.PSIsContainer -or !($verified.Attributes -band [IO.FileAttributes]::Encrypted) -or
        $verified.Directory.Parent.FullName -ine $backupFile.DirectoryName) {
    throw 'An encrypted receipt from this backup directory is required.'
}
$receipt = Get-Content -Raw -Encoding UTF8 -LiteralPath $verified.FullName | ConvertFrom-Json
if ($receipt.backupSha256 -ine $BackupSha256 -or $receipt.postgresVersion -cne '18.7' -or
        $receipt.restoredFrom -ne $ExpectedCurrent -or $receipt.migratedTo -ne 25 -or
        $receipt.rowFingerprintsMatched -ne $true) {
    throw 'The receipt does not match the verified backup and approved upgrade.'
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Jar).Path)
try {
    foreach ($name in 'V24__personal_identity.sql','V25__managed_locality_photos.sql') {
        $migration = $archive.GetEntry("BOOT-INF/classes/db/migration/$name")
        if (!$migration) { throw "Missing packaged migration: $name" }
        $stream = $migration.Open()
        $sha = [Security.Cryptography.SHA256]::Create()
        try { $hash = [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-','') }
        finally { $sha.Dispose(); $stream.Dispose() }
        if ($hash -ine $receipt.migrationHashes.$name) {
            throw "Packaged and rehearsed migration checksums differ: $name"
        }
    }
} finally { $archive.Dispose() }
$job = @('-Dloader.main=com.group11.qaryati.locality.CloudCatalogCli','-cp',(Resolve-Path -LiteralPath $Jar).Path,
         'org.springframework.boot.loader.launch.PropertiesLauncher')

function Get-PhotoMigrationInspection {
    $history = @(& java @job inspect $ExpectedTarget)
    if ($LASTEXITCODE -ne 0) { throw 'Secure read-only inspection failed.' }
    $history
}

function Assert-PhotoMigrationHistory([object[]]$History, [int]$Current, [int[]]$Pending) {
    if ($History -notcontains 'PostgreSQL server_version_num=180007 | database identity=matched | read-only=true') {
        throw 'Production server version, database identity, or read-only inspection was not verified.'
    }
    $migrationLines = @($History | Where-Object { $_ -match '^Migration ' })
    if ($migrationLines.Count -ne 25 -or -not ($History -contains 'Applied migration checksums validated.')) {
        throw 'Unexpected migration inventory or missing checksum validation.'
    }
    foreach ($version in 1..25) {
        $status = if ($Pending -contains $version) { 'PENDING' } else { 'SUCCESS' }
        if ($migrationLines -notcontains "Migration $version $status") { throw "Unexpected Flyway state for V$version." }
    }
    if ($History -notcontains "Flyway history version=$Current | pending=$($Pending.Count)") {
        throw 'Current Flyway version differs from the reviewed target.'
    }
}

function Get-PreservedPhotoReleaseCounts([object[]]$Inspection) {
    $counts = @{}
    foreach ($name in 'villages','village_photos','village_population','village_history_events','village_landmarks',
            'village_agriculture','village_facilities','sources','app_users','auth_sessions','edit_requests','edit_reviews',
            'community_profiles','community_memberships','community_posts','community_replies','community_messages',
            'community_notifications','community_reports','user_role_changes','user_account_changes','shared_data_runs',
            'unvalidated_public_foreign_keys') {
        $line = @($Inspection | Where-Object { $_ -match "^$name=[0-9]+$" })
        if ($line.Count -ne 1) { throw "Missing or repeated inspection counter: $name" }
        $counts[$name] = [long]($line[0].Split('=')[1])
    }
    if ($counts.unvalidated_public_foreign_keys -ne 0) { throw 'Unvalidated public foreign keys found.' }
    return $counts
}

$pending = if ($ExpectedCurrent -eq 23) { @(24,25) } else { @(25) }
$before = Get-PhotoMigrationInspection
Assert-PhotoMigrationHistory $before $ExpectedCurrent $pending
$baseline = Get-PreservedPhotoReleaseCounts $before
Write-Output "Verified database and encrypted backup. Pending approved migration versions: $($pending -join ', ')."
if ((Read-Host 'Confirm the backup was restored in isolation and production writes are stopped. Enter APPLY-PHOTO-SCHEMA') -cne 'APPLY-PHOTO-SCHEMA') {
    throw 'The final production migration was not confirmed.'
}
& java @job migrate $ExpectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Migration failed. Inspect history before retrying.' }
$after = Get-PhotoMigrationInspection
Assert-PhotoMigrationHistory $after 25 @()
$current = Get-PreservedPhotoReleaseCounts $after
foreach ($name in $baseline.Keys) {
    if ($baseline[$name] -ne $current[$name]) { throw "Production counter changed: $name. Keep maintenance active." }
}
Write-Output "Verified $($baseline.Count) pre/post inspection counters."
$after
