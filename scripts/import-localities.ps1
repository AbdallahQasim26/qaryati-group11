param(
    [string]$File = 'data/localities/starter-2026-11-02.json',
    [string]$Report = 'target/locality-import-preview.json',
    [switch]$Apply,
    [string]$ApproveSha256,
    [switch]$Migrate,
    [switch]$Isolated,
    [switch]$CandidatePreview
)
$ErrorActionPreference = 'Stop'
$workspace = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$saved = @{}
foreach ($key in @('DB_URL','DB_USER','DB_PASSWORD')) { $saved[$key] = [Environment]::GetEnvironmentVariable($key,'Process') }
try {
    if ($Isolated) {
        $runId = $env:QARYATI_TEST_RUN_ID
        $expectedPath = Join-Path $workspace "target\postgres-test-$runId\data"
        if ($runId -notmatch '^[a-f0-9]{32}$' -or $env:QARYATI_TEST_DATA_DIR -ne $expectedPath -or
            ([IO.File]::ReadAllText((Join-Path (Split-Path $expectedPath) 'test-run.id'))).Trim() -ne $runId) {
            throw 'Use the owned disposable database workflow for -Isolated.'
        }
        $env:DB_URL = $env:QARYATI_TEST_DB_URL; $env:DB_USER = 'qaryati_test'; $env:DB_PASSWORD = ''
    } else {
        $envPath = Join-Path $workspace '.env'
        if (!(Test-Path -LiteralPath $envPath)) { throw 'Missing local .env' }
        foreach ($line in [IO.File]::ReadAllLines($envPath)) {
            if ($line -match '^\s*(?:export\s+)?(DB_URL|DB_USER|DB_PASSWORD)\s*=\s*(.*?)\s*$') {
                $key=$matches[1]; $value=$matches[2]
                if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))) { $value=$value.Substring(1,$value.Length-2) }
                [Environment]::SetEnvironmentVariable($key,$value,'Process')
            }
        }
    }
    if ($Migrate -and !$Apply) { throw '-Migrate requires -Apply and the reviewed checksum' }
    if ($CandidatePreview -and ($Apply -or $Migrate)) { throw '-CandidatePreview is read-only' }
    Push-Location $workspace
    try {
        & .\mvnw.cmd -q -Plocality-tools -DskipTests compile dependency:build-classpath '-Dmdep.outputFile=target/import-classpath.txt'
        if ($LASTEXITCODE -ne 0) { throw 'Importer build failed' }
        $classpath = (Join-Path $workspace 'target\locality-build\classes') + ';' + ([IO.File]::ReadAllText((Join-Path $workspace 'target\import-classpath.txt'))).Trim()
        $importArgs = @('-cp',$classpath,'com.group11.qaryati.locality.LocalityImportCli','--file',$File,'--report',$Report)
        if ($Apply) { $importArgs += @('--apply','--approve-sha256',$ApproveSha256) }
        if ($Migrate) { $importArgs += '--migrate' }
        if ($CandidatePreview) { $importArgs += '--candidate-preview' }
        & java @importArgs
        if ($LASTEXITCODE -ne 0) { throw 'Import did not pass; inspect the JSON preview/report.' }
    } finally { Pop-Location }
} finally {
    foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key,$saved[$key],'Process') }
}
