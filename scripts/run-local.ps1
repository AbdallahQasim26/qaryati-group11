param([switch]$DisableBootstrap)
$ErrorActionPreference = 'Stop'
$workspace = Split-Path -Parent $PSScriptRoot
$envPath = Join-Path $workspace '.env'
if (!(Test-Path -LiteralPath $envPath)) { throw 'Create .env from .env.example and configure your local database first.' }
# Parse assignments as data, never execute them or display their values.
foreach ($line in [System.IO.File]::ReadAllLines($envPath)) {
    if ($line -match '^\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
        $key = $matches[1]
        $value = $matches[2]
        if ($key -notin @('DB_URL','DB_USER','DB_PASSWORD','APP_BOOTSTRAP_ADMIN_EMAIL','APP_BOOTSTRAP_ADMIN_PASSWORD')) { continue }
        if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        [Environment]::SetEnvironmentVariable($key, $value, 'Process')
    }
}
try { $databaseUri = [uri]$env:DB_URL.Substring(5) } catch { throw 'DB_URL must be a local PostgreSQL JDBC URL.' }
if (!$env:DB_URL.StartsWith('jdbc:postgresql://') -or $databaseUri.Host -notin @('localhost','127.0.0.1','[::1]') -or $databaseUri.AbsolutePath -ne '/qaryati_test_db' -or $databaseUri.UserInfo) {
    throw 'This script only runs against a loopback PostgreSQL qaryati_test_db database.'
}
$listener = Get-NetTCPConnection -LocalPort 8081 -State Listen -ErrorAction SilentlyContinue
if ($listener) { throw "Port 8081 is occupied by PID $($listener[0].OwningProcess). Inspect that process before stopping it." }
Push-Location $workspace
try {
    $appArguments = '--server.port=8081 --debug=false'
    if ($DisableBootstrap) { $appArguments += ' --app.bootstrap.enabled=false' }
    & .\mvnw.cmd -Plocality-tools spring-boot:run "-Dspring-boot.run.arguments=$appArguments"
    if ($LASTEXITCODE -ne 0) { throw 'Spring Boot exited with an error.' }
} finally { Pop-Location }
