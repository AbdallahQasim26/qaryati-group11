param(
    [Parameter(Mandatory)][string]$Backup,
    [Parameter(Mandatory)][ValidatePattern('^[0-9A-Fa-f]{64}$')][string]$BackupSha256,
    [Parameter(Mandatory)][string]$PostgresBin,
    [ValidateSet(23,24)][int]$ExpectedCurrent = 23,
    [string]$ApplicationJar
)

$ErrorActionPreference = 'Stop'
$file = Get-Item -LiteralPath $Backup
$owner = [Security.Principal.WindowsIdentity]::GetCurrent().User
$access = @((Get-Acl -LiteralPath $file.FullName).GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier]))
$directory = $file.Directory
if ($file.PSIsContainer -or !($file.Attributes -band [IO.FileAttributes]::Encrypted) -or
        !($directory.Attributes -band [IO.FileAttributes]::Encrypted) -or
        ($directory.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        $access.Count -ne 1 -or $access[0].IdentityReference.Value -ne $owner.Value -or
        (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash -ine $BackupSha256) {
    throw 'The actual backup must match the recorded digest, EFS status and private ACL.'
}
foreach ($tool in 'postgres.exe','pg_ctl.exe','pg_controldata.exe','initdb.exe','createdb.exe','psql.exe','pg_restore.exe') {
    if (!(Test-Path -LiteralPath (Join-Path $PostgresBin $tool) -PathType Leaf)) { throw "Missing $tool" }
}
if ((& (Join-Path $PostgresBin 'postgres.exe') --version) -cne 'postgres (PostgreSQL) 18.7') {
    throw 'Use the verified isolated PostgreSQL 18.7 binaries.'
}
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')).TrimEnd('\')
if ($directory.FullName.StartsWith($workspace+'\',[StringComparison]::OrdinalIgnoreCase)) {
    throw 'Restored data must stay in encrypted storage outside Git.'
}
$classes = Join-Path $workspace 'target/locality-build/classes'
$dependencies = Join-Path $workspace 'target/import-classpath.txt'
$classpath = $classes+';'+(Get-Content -LiteralPath $dependencies -Raw).Trim()
if (!(Test-Path -LiteralPath (Join-Path $classes 'db/migration/V25__managed_locality_photos.sql'))) {
    throw 'Build the existing locality-tools release classes and dependency classpath first.'
}

$id = [guid]::NewGuid().ToString('N')
$cluster = New-Item -ItemType Directory -Path (Join-Path $directory.FullName "isolated-restore-$id")
if (!( (Get-Item -LiteralPath $cluster.FullName).Attributes -band [IO.FileAttributes]::Encrypted)) {
    throw 'The isolated cluster directory did not inherit EFS.'
}
$dataPath = Join-Path $cluster.FullName 'data'
$serverLog = Join-Path $cluster.FullName 'postgres.log'
$passwordPath = Join-Path $cluster.FullName 'private-init.txt'
$random = New-Object byte[] 36
$generator = [Security.Cryptography.RandomNumberGenerator]::Create()
try { $generator.GetBytes($random) } finally { $generator.Dispose() }
$password = [Convert]::ToBase64String($random)
$role = "restore_$id"
$database = "photo_restore_$id"
$socket = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
$socket.Start()
$port = $socket.LocalEndpoint.Port
$socket.Stop()
$saved = @{}
foreach ($item in (Get-ChildItem Env: | Where-Object Name -Like 'PG*')) {
    $saved[$item.Name] = $item.Value
    [Environment]::SetEnvironmentVariable($item.Name,$null,'Process')
}
try {
    Set-Content -LiteralPath $passwordPath -Value $password -NoNewline -Encoding ASCII
    if (!( (Get-Item -LiteralPath $passwordPath).Attributes -band [IO.FileAttributes]::Encrypted)) {
        throw 'The temporary isolated password file is not encrypted.'
    }
    try {
        & (Join-Path $PostgresBin 'initdb.exe') -D $dataPath -U $role -A scram-sha-256 --encoding=UTF8 --locale=C --pwfile=$passwordPath | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Disposable cluster initialization failed.' }
    } finally { Remove-Item -LiteralPath $passwordPath -ErrorAction SilentlyContinue }
    if (!( (Get-Item -LiteralPath $dataPath).Attributes -band [IO.FileAttributes]::Encrypted)) {
        throw 'The isolated cluster data directory is not encrypted.'
    }
    $options = "-D `"$dataPath`" -l `"$serverLog`" -o `"-h 127.0.0.1 -p $port`" -w start"
    $starter = Start-Process -FilePath (Join-Path $PostgresBin 'pg_ctl.exe') -ArgumentList $options -PassThru -WindowStyle Hidden
    if (!$starter.WaitForExit(60000) -or $starter.ExitCode -ne 0) { throw 'Disposable PostgreSQL startup failed.' }
    $env:PGPASSWORD = $password
    $env:PGCONNECT_TIMEOUT = '5'
    $local = @('-w','-h','127.0.0.1','-p',"$port",'-U',$role)
    $actual = & (Join-Path $PostgresBin 'psql.exe') @local -X -d postgres -At -v ON_ERROR_STOP=1 -c 'SHOW data_directory'
    if ($LASTEXITCODE -ne 0 -or $actual.Replace('/','\') -ine $dataPath) { throw 'Isolated cluster identity mismatch.' }
    & (Join-Path $PostgresBin 'createdb.exe') @local --maintenance-db=postgres $database
    if ($LASTEXITCODE -ne 0) { throw 'Isolated database creation failed.' }
    $restoreLog = Join-Path $cluster.FullName 'restore-errors.log'
    $emptyLog = New-Item -ItemType File -Path $restoreLog
    if (!($emptyLog.Attributes -band [IO.FileAttributes]::Encrypted)) { throw 'Restore log did not inherit EFS.' }
    $ErrorActionPreference = 'Continue'
    try {
        & (Join-Path $PostgresBin 'pg_restore.exe') @local -d $database --single-transaction --exit-on-error --no-owner --no-privileges $file.FullName 2> $restoreLog
        $restoreExit = $LASTEXITCODE
    } finally { $ErrorActionPreference = 'Stop' }
    if ($restoreExit -ne 0) { throw 'Restore failed. Inspect the encrypted restore log privately.' }

    $env:QARYATI_RESTORE_USER = $role
    $env:QARYATI_RESTORE_PASSWORD = $password
    & java -cp $classpath (Join-Path $PSScriptRoot 'PhotoSchemaRehearsal.java') "jdbc:postgresql://127.0.0.1:$port/$database" $dataPath "$ExpectedCurrent"
    if ($LASTEXITCODE -ne 0) { throw 'Local migration rehearsal or preserved rows verification failed.' }
    if ($ApplicationJar) {
        $jar = (Resolve-Path -LiteralPath $ApplicationJar).Path
        & node (Join-Path $PSScriptRoot 'photo-restored-app-smoke.mjs') "$port" $database $role $dataPath $PostgresBin $jar
        if ($LASTEXITCODE -ne 0) { throw 'Isolated application rehearsal failed.' }
    }
    $migrationHashes = [ordered]@{}
    foreach ($name in 'V24__personal_identity.sql','V25__managed_locality_photos.sql') {
        $migrationHashes[$name] = (Get-FileHash -LiteralPath (Join-Path $classes "db/migration/$name") -Algorithm SHA256).Hash
    }
} finally {
    Remove-Item Env:QARYATI_RESTORE_USER,Env:QARYATI_RESTORE_PASSWORD -ErrorAction SilentlyContinue
    foreach ($item in (Get-ChildItem Env: | Where-Object Name -Like 'PG*')) {
        [Environment]::SetEnvironmentVariable($item.Name,$null,'Process')
    }
    foreach ($item in $saved.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($item.Key,$item.Value,'Process')
    }
    $pidFile = Join-Path $dataPath 'postmaster.pid'
    if (Test-Path -LiteralPath $pidFile) {
        $processId = [int]([IO.File]::ReadLines($pidFile) | Select-Object -First 1)
        $process = Get-CimInstance Win32_Process -Filter "ProcessId=$processId" -ErrorAction SilentlyContinue
        if ($process.Name -ne 'postgres.exe' -or !([string]$process.CommandLine).Replace('/','\').Contains($dataPath)) {
            throw 'Could not establish ownership of the isolated process. No process was stopped.'
        }
        $ownedProcess = Get-Process -Id $processId -ErrorAction Stop
        & (Join-Path $PostgresBin 'pg_ctl.exe') -D $dataPath -m fast -W stop | Out-Null
        if ($LASTEXITCODE -ne 0 -or !$ownedProcess.WaitForExit(180000)) {
            throw 'Isolated PostgreSQL could not be stopped.'
        }
        $control = & (Join-Path $PostgresBin 'pg_controldata.exe') $dataPath
        if ($LASTEXITCODE -ne 0 -or !($control -match '^Database cluster state:\s+shut down\s*$')) {
            throw 'Isolated PostgreSQL did not report a clean shutdown.'
        }
    }
}
$receiptPath = Join-Path $cluster.FullName 'verified-restoration.json'
[ordered]@{backupSha256=$BackupSha256; postgresVersion='18.7'; restoredFrom=$ExpectedCurrent; migratedTo=25;
    rowFingerprintsMatched=$true; applicationSmokeVerified=[bool]$ApplicationJar; migrationHashes=$migrationHashes} |
    ConvertTo-Json | Set-Content -LiteralPath $receiptPath -Encoding UTF8
if (!((Get-Item -LiteralPath $receiptPath).Attributes -band [IO.FileAttributes]::Encrypted)) {
    throw 'Restore receipt did not inherit EFS.'
}
Write-Output "Verified restore receipt=$receiptPath"
