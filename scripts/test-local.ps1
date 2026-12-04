param([string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin', [switch]$BrowserTests, [switch]$AcademicDemo, [switch]$PhotoReview, [switch]$PhotoManagement, [switch]$ReleaseFeatures)
$ErrorActionPreference = 'Stop'
if (@($AcademicDemo,$BrowserTests,$PhotoReview,$PhotoManagement,$ReleaseFeatures).Where({$_}).Count -gt 1) { throw 'Choose one test mode.' }
$workspace = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
foreach ($tool in @('initdb.exe','pg_ctl.exe','createdb.exe','pg_isready.exe','psql.exe')) {
    if (!(Test-Path -LiteralPath (Join-Path $PostgresBin $tool))) { throw "Missing PostgreSQL tool: $tool" }
}
$runId = [guid]::NewGuid().ToString('N')
$testRoot = Join-Path $workspace ("target\postgres-test-" + $runId)
New-Item -ItemType Directory -Path $testRoot -Force | Out-Null
$dataPath = Join-Path $testRoot 'data'
$logPath = Join-Path $testRoot 'postgres.log'
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$listener.Start()
$testPort = $listener.LocalEndpoint.Port
$listener.Stop()
$startupAttempted = $false
$savedEnvironment = @{}
$environmentKeys = @('QARYATI_TEST_DB_URL','QARYATI_TEST_DATA_DIR','QARYATI_TEST_RUN_ID')
$environmentKeys += @(Get-ChildItem Env: | Where-Object Name -Like 'PG*' | Select-Object -ExpandProperty Name)
foreach ($key in $environmentKeys) {
    $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
}
function Get-OwnedPostgres {
    $pidFile = Join-Path $dataPath 'postmaster.pid'
    if (!(Test-Path -LiteralPath $pidFile)) { return $null }
    $serverId = [int]([IO.File]::ReadAllLines($pidFile)[0])
    $serverProcess = Get-CimInstance Win32_Process -Filter "ProcessId=$serverId" -ErrorAction SilentlyContinue
    $command = ([string]$serverProcess.CommandLine).Replace('\','/').ToLowerInvariant()
    if ($serverProcess.Name -ne 'postgres.exe' -or !$command.Contains($dataPath.Replace('\','/').ToLowerInvariant())) {
        throw 'Cannot prove ownership of the temporary PostgreSQL process; no process will be stopped.'
    }
    return $serverProcess
}
try {
    # Prevent inherited libpq service/password/options settings from redirecting commands.
    foreach ($key in $environmentKeys | Where-Object { $_ -like 'PG*' }) {
        [Environment]::SetEnvironmentVariable($key, $null, 'Process')
    }
    $env:PGCONNECT_TIMEOUT = '5'
    & "$PostgresBin\initdb.exe" -D $dataPath -U qaryati_test -A trust --encoding=UTF8 --locale=C | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'initdb failed' }
    Set-Content -LiteralPath (Join-Path $testRoot 'test-run.id') -Value $runId -Encoding ASCII
    $pgArguments = "-D `"$dataPath`" -l `"$logPath`" -o `"-h 127.0.0.1 -p $testPort`" -w start"
    $startupAttempted = $true
    $starter = Start-Process -FilePath "$PostgresBin\pg_ctl.exe" -ArgumentList $pgArguments -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $testRoot 'startup.log') -RedirectStandardError (Join-Path $testRoot 'startup-error.log')
    $null = $starter.Handle
    # Wait only for pg_ctl, not its long-running postgres descendants.
    if (!$starter.WaitForExit(60000)) { throw 'Temporary PostgreSQL startup timed out' }
    $starter.Refresh()
    if ($starter.ExitCode -ne 0) { throw 'Temporary PostgreSQL startup failed; see startup logs under target/' }
    $ownedServer = Get-OwnedPostgres
    if ($null -eq $ownedServer) { throw 'Temporary PostgreSQL did not create its PID file' }
    & "$PostgresBin\pg_isready.exe" -h 127.0.0.1 -p $testPort -U qaryati_test -d postgres | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Temporary PostgreSQL is not ready' }
    $actualDataPath = & "$PostgresBin\psql.exe" -X -w -h 127.0.0.1 -p $testPort -U qaryati_test -d postgres -Atqc 'SHOW data_directory'
    if ($LASTEXITCODE -ne 0 -or $actualDataPath.Trim().Replace('/','\') -ine $dataPath) {
        throw 'Database identity mismatch; refusing to create a database or run migrations/tests'
    }
    & "$PostgresBin\createdb.exe" -w -h 127.0.0.1 -p $testPort -U qaryati_test --maintenance-db=postgres qaryati_test_db
    if ($LASTEXITCODE -ne 0) { throw 'Temporary database creation failed' }
    $env:QARYATI_TEST_DB_URL = "jdbc:postgresql://127.0.0.1:$testPort/qaryati_test_db"
    $env:QARYATI_TEST_DATA_DIR = $dataPath
    $env:QARYATI_TEST_RUN_ID = $runId
    Write-Output 'Verified disposable PostgreSQL process and data directory. Developer database and .env are not used.'
    $testStarted = [DateTime]::UtcNow
    Push-Location $workspace
    try {
        # Never run clean here: the live disposable database is inside target/.
        if ($PhotoReview) {
            & node scripts/preview-photo-archive.mjs --fixture
            if ($LASTEXITCODE -ne 0) { throw 'Photo rehearsal fixture preparation failed' }
            & .\mvnw.cmd -Plocality-tools -DskipTests package dependency:build-classpath '-Dmdep.outputFile=target/import-classpath.txt'
            if ($LASTEXITCODE -ne 0) { throw 'Photo rehearsal packaging failed' }
            & node scripts/preview-photo-archive.mjs
            if ($LASTEXITCODE -ne 0) { throw 'Photo rehearsal failed' }
            return
        }
        if ($AcademicDemo) {
            & .\mvnw.cmd -Plocality-tools -DskipTests package
            if ($LASTEXITCODE -ne 0) { throw 'Maven packaging failed' }
            & node scripts/browser-smoke.mjs --academic-demo
            if ($LASTEXITCODE -ne 0) { throw 'Isolated academic demonstration failed' }
            return
        }
        if ($PhotoManagement -or $ReleaseFeatures) {
            & .\mvnw.cmd -DskipTests '-Dproject.build.outputTimestamp=2026-01-01T00:00:00Z' package
            if ($LASTEXITCODE -ne 0) { throw 'Photo management packaging failed' }
            $browserMode = if ($ReleaseFeatures) { '--release-features' } else { '--photo-management' }
            & node scripts/browser-smoke.mjs $browserMode
            if ($LASTEXITCODE -ne 0) { throw 'Isolated release browser verification failed' }
            return
        }
        & .\mvnw.cmd -Plocality-tools verify dependency:build-classpath '-Dmdep.outputFile=target/import-classpath.txt'
        if ($LASTEXITCODE -ne 0) { throw 'Maven verification failed' }
        $reports = @(Get-ChildItem target\locality-build\surefire-reports -Filter 'TEST-*.xml' | Where-Object LastWriteTimeUtc -ge $testStarted)
        $tests = 0; $failures = 0; $errors = 0; $skipped = 0; $integrationRan = $false
        foreach ($report in $reports) {
            [xml]$result = Get-Content -LiteralPath $report.FullName
            $suite = $result.testsuite
            $tests += [int]$suite.tests; $failures += [int]$suite.failures
            $errors += [int]$suite.errors; $skipped += [int]$suite.skipped
            if ($suite.name -eq 'com.group11.qaryati.QaryatiApplicationTests' -and [int]$suite.tests -gt 0) { $integrationRan = $true }
        }
        if (!$integrationRan -or $tests -eq 0 -or $failures -ne 0 -or $errors -ne 0 -or $skipped -ne 0) {
            throw 'Incomplete verification: integration tests must execute and every test must pass without skips'
        }
        Write-Output "VERIFIED: Tests run: $tests, Failures: $failures, Errors: $errors, Skipped: $skipped"
        if ($BrowserTests) {
            & node scripts/browser-smoke.mjs
            if ($LASTEXITCODE -ne 0) { throw 'Isolated browser verification failed' }
        }
    } finally { Pop-Location }
} finally {
    try {
        if ($startupAttempted -and $null -ne (Get-OwnedPostgres)) {
            & "$PostgresBin\pg_ctl.exe" -D $dataPath -m fast -w stop | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'Could not stop the owned temporary PostgreSQL cluster; inspect target/ logs' }
            Write-Output 'Temporary PostgreSQL cluster stopped.'
        }
    } finally {
        foreach ($key in $savedEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($key, $savedEnvironment[$key], 'Process')
        }
        if (!$savedEnvironment.ContainsKey('PGCONNECT_TIMEOUT')) { Remove-Item Env:PGCONNECT_TIMEOUT -ErrorAction SilentlyContinue }
    }
    # Keep ignored diagnostic files; do not delete existing databases or directories.
}
