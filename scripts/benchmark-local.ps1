param(
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin',
    [string]$Label = 'current',
    [switch]$UseExistingClasses
)
$ErrorActionPreference = 'Stop'
if ($Label -notmatch '^[A-Za-z0-9_-]+$') { throw 'Label must contain only letters, digits, underscore or dash' }
$workspace = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
foreach ($tool in @('initdb.exe','pg_ctl.exe','createdb.exe','psql.exe')) {
    if (!(Test-Path -LiteralPath (Join-Path $PostgresBin $tool))) { throw "Missing PostgreSQL tool: $tool" }
}
$runId = [guid]::NewGuid().ToString('N')
$benchmarkRoot = Join-Path $workspace ("target\postgres-benchmark-" + $runId)
New-Item -ItemType Directory -Path $benchmarkRoot -Force | Out-Null
$dataPath = Join-Path $benchmarkRoot 'data'
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
$listener.Start(); $benchmarkPort = $listener.LocalEndpoint.Port; $listener.Stop()
$keys = @('QARYATI_BENCHMARK_DB_URL','QARYATI_BENCHMARK_DATA_DIR','QARYATI_BENCHMARK_RUN_ID','QARYATI_BENCHMARK_LABEL')
$keys += @(Get-ChildItem Env: | Where-Object Name -Like 'PG*' | Select-Object -ExpandProperty Name)
$saved = @{}
foreach ($key in $keys) { $saved[$key] = [Environment]::GetEnvironmentVariable($key, 'Process') }
$startupAttempted = $false
function Get-OwnedBenchmarkPostgres {
    $pidFile = Join-Path $dataPath 'postmaster.pid'
    if (!(Test-Path -LiteralPath $pidFile)) { return $null }
    $serverId = [int]([IO.File]::ReadAllLines($pidFile)[0])
    $process = Get-CimInstance Win32_Process -Filter "ProcessId=$serverId" -ErrorAction SilentlyContinue
    $command = ([string]$process.CommandLine).Replace('\','/').ToLowerInvariant()
    if ($process.Name -ne 'postgres.exe' -or !$command.Contains($dataPath.Replace('\','/').ToLowerInvariant())) {
        throw 'Cannot prove ownership of benchmark PostgreSQL; no process will be stopped'
    }
    return $process
}
try {
    foreach ($key in $keys | Where-Object { $_ -like 'PG*' }) { [Environment]::SetEnvironmentVariable($key, $null, 'Process') }
    $env:PGCONNECT_TIMEOUT = '5'
    & "$PostgresBin\initdb.exe" -D $dataPath -U qaryati_benchmark -A trust --encoding=UTF8 --locale=C | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Benchmark initdb failed' }
    Set-Content -LiteralPath (Join-Path $benchmarkRoot 'benchmark-run.id') -Value $runId -Encoding ASCII
    $startupAttempted = $true
    $startArgs = "-D `"$dataPath`" -l `"$(Join-Path $benchmarkRoot 'postgres.log')`" -o `"-h 127.0.0.1 -p $benchmarkPort`" -w start"
    $starter = Start-Process -FilePath "$PostgresBin\pg_ctl.exe" -ArgumentList $startArgs -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $benchmarkRoot 'startup.log') -RedirectStandardError (Join-Path $benchmarkRoot 'startup-error.log')
    $null = $starter.Handle
    if (!$starter.WaitForExit(60000)) { throw 'Benchmark PostgreSQL startup timed out' }
    $starter.Refresh()
    if ($starter.ExitCode -ne 0 -or $null -eq (Get-OwnedBenchmarkPostgres)) { throw 'Benchmark PostgreSQL startup failed' }
    $actual = & "$PostgresBin\psql.exe" -X -w -h 127.0.0.1 -p $benchmarkPort -U qaryati_benchmark -d postgres -Atqc 'SHOW data_directory'
    if ($LASTEXITCODE -ne 0 -or $actual.Trim().Replace('/','\') -ine $dataPath) { throw 'Benchmark database ownership mismatch' }
    & "$PostgresBin\createdb.exe" -w -h 127.0.0.1 -p $benchmarkPort -U qaryati_benchmark --maintenance-db=postgres qaryati_benchmark_db
    if ($LASTEXITCODE -ne 0) { throw 'Benchmark database creation failed' }
    $env:QARYATI_BENCHMARK_DB_URL = "jdbc:postgresql://127.0.0.1:$benchmarkPort/qaryati_benchmark_db"
    $env:QARYATI_BENCHMARK_DATA_DIR = $dataPath
    $env:QARYATI_BENCHMARK_RUN_ID = $runId
    $env:QARYATI_BENCHMARK_LABEL = $Label
    Push-Location $workspace
    try {
        # Compiles the real application; full correctness verification is scripts/test-local.ps1.
        if (!$UseExistingClasses) {
            & .\mvnw.cmd -Plocality-tools test-compile dependency:build-classpath '-Dmdep.outputFile=target/import-classpath.txt'
            if ($LASTEXITCODE -ne 0) { throw 'Benchmark compilation failed' }
        }
        if (!(Test-Path -LiteralPath (Join-Path $workspace 'target\locality-build\classes\com\group11\qaryati\QaryatiApplication.class'))) { throw 'Compile the application before using existing classes' }
        $dependencies = [IO.File]::ReadAllText((Join-Path $workspace 'target\import-classpath.txt')).Trim()
        $classPath = (Join-Path $workspace 'target\locality-build\classes') + ';' + $dependencies
        & java --class-path $classPath scripts/benchmark/BackendBenchmark.java
        if ($LASTEXITCODE -ne 0) { throw 'Backend benchmark failed' }
    } finally { Pop-Location }
} finally {
    try {
        if ($startupAttempted -and $null -ne (Get-OwnedBenchmarkPostgres)) {
            & "$PostgresBin\pg_ctl.exe" -D $dataPath -m fast -w stop | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'Could not stop owned benchmark cluster' }
            Write-Output 'Owned disposable benchmark PostgreSQL cluster stopped.'
        }
    } finally {
        foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key, $saved[$key], 'Process') }
        if (!$saved.ContainsKey('PGCONNECT_TIMEOUT')) { Remove-Item Env:PGCONNECT_TIMEOUT -ErrorAction SilentlyContinue }
    }
}
