param(
    [Parameter(Mandatory)][string]$Jar,
    [Parameter(Mandatory)][string]$ExpectedTarget,
    [Parameter(Mandatory)][ValidateSet(23,24)][int]$ExpectedCurrent,
    [Parameter(Mandatory)][string]$Backup,
    [Parameter(Mandatory)][ValidatePattern('^[A-Fa-f0-9]{64}$')][string]$BackupSha256,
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
$job = @('-Dloader.main=com.group11.qaryati.locality.CloudCatalogCli','-cp',(Resolve-Path -LiteralPath $Jar).Path,
         'org.springframework.boot.loader.launch.PropertiesLauncher')

function Get-PhotoMigrationHistory {
    $history = @(& java @job diagnose $ExpectedTarget)
    if ($LASTEXITCODE -ne 0) { throw 'Secure read-only diagnosis failed.' }
    $history
}

function Assert-PhotoMigrationHistory([object[]]$History, [int]$Current, [int[]]$Pending) {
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

$pending = if ($ExpectedCurrent -eq 23) { @(24,25) } else { @(25) }
Assert-PhotoMigrationHistory (Get-PhotoMigrationHistory) $ExpectedCurrent $pending
Write-Output "Verified database and encrypted backup. Pending approved migration versions: $($pending -join ', ')."
if ((Read-Host 'Confirm the backup was restored in isolation and production writes are stopped. Enter APPLY-PHOTO-SCHEMA') -cne 'APPLY-PHOTO-SCHEMA') {
    throw 'The final production migration was not confirmed.'
}
& java @job migrate $ExpectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Migration failed. Inspect history before retrying.' }
Assert-PhotoMigrationHistory (Get-PhotoMigrationHistory) 25 @()
& java @job inspect $ExpectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Post-migration inspection failed.' }
