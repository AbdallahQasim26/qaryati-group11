param(
    [Parameter(Mandatory=$true)][ValidateRange(1,[long]::MaxValue)][long]$UserId,
    [Parameter(Mandatory=$true)][string]$CurrentEmail,
    [string]$NewEmail='admin@gmail.com',
    [switch]$Apply,
    [Nullable[long]]$ExpectedVersion,
    [switch]$Isolated,
    [switch]$UseExistingClasses,
    [string]$ClasspathFile='target/import-classpath.txt'
)
$ErrorActionPreference='Stop'
$workspace=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
if($Apply -and ($null -eq $ExpectedVersion -or $ExpectedVersion -lt 0)){throw '-Apply requires the version reviewed in the read-only preview'}
$saved=@{}
foreach($key in @('DB_URL','DB_USER','DB_PASSWORD')){$saved[$key]=[Environment]::GetEnvironmentVariable($key,'Process')}
try {
    if($Isolated) {
        $run=$env:QARYATI_TEST_RUN_ID
        if($run -notmatch '^[a-f0-9]{32}$'){throw 'Use the owned disposable PostgreSQL test runner for -Isolated'}
        $expected=Join-Path $workspace "target\postgres-test-$run\data"
        if($env:QARYATI_TEST_DATA_DIR -ne $expected -or
            ([IO.File]::ReadAllText((Join-Path (Split-Path $expected) 'test-run.id'))).Trim() -ne $run){throw 'Invalid owned test cluster identity'}
        $env:DB_URL=$env:QARYATI_TEST_DB_URL;$env:DB_USER='qaryati_test';$env:DB_PASSWORD=''
    } else {
        $envFile=Join-Path $workspace '.env'
        if(!(Test-Path -LiteralPath $envFile)){throw 'Configure the local database in .env first'}
        # Parse DB settings as data. Bootstrap credentials are neither read nor executed.
        foreach($line in [IO.File]::ReadAllLines($envFile)) {
            if($line -match '^\s*(?:export\s+)?(DB_URL|DB_USER|DB_PASSWORD)\s*=\s*(.*?)\s*$') {
                $key=$matches[1];$value=$matches[2]
                if($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))){$value=$value.Substring(1,$value.Length-2)}
                [Environment]::SetEnvironmentVariable($key,$value,'Process')
            }
        }
    }
    Push-Location $workspace
    try {
        if(!$UseExistingClasses) {
            & .\mvnw.cmd -q -Plocality-tools -DskipTests compile dependency:build-classpath '-Dmdep.outputFile=target/import-classpath.txt'
            if($LASTEXITCODE -ne 0){throw 'Local tools build failed'}
        }
        if(!(Test-Path -LiteralPath 'target/locality-build/classes/com/group11/qaryati/auth/LocalAdminResetCli.class')){throw 'Compile the local tools first'}
        $classpath=(Join-Path $workspace 'target/locality-build/classes')+';'+[IO.File]::ReadAllText([IO.Path]::GetFullPath($ClasspathFile)).Trim()
        $toolArgs=@('-cp',$classpath,'com.group11.qaryati.auth.LocalAdminResetCli','--user-id',[string]$UserId,'--current-email',$CurrentEmail,'--new-email',$NewEmail)
        if($Isolated){$toolArgs+='--isolated'}
        if($Apply){$toolArgs+=@('--apply','--expected-version',[string]$ExpectedVersion)}
        # Passwords are read by Java Console.readPassword, never arguments, environment or a file.
        & java @toolArgs
        if($LASTEXITCODE -ne 0){throw 'Reset refused or failed; no partial update was committed. Rerun preview before retrying.'}
    } finally {Pop-Location}
} finally {foreach($key in $saved.Keys){[Environment]::SetEnvironmentVariable($key,$saved[$key],'Process')}}
