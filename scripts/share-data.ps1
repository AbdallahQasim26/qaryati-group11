param(
    [Parameter(Mandatory=$true)][ValidateSet('Export','Validate','Import')][string]$Action,
    [string]$File = 'data/shared/public.json',
    [string]$Report = 'target/shared-data-report.json',
    [switch]$Apply,
    [string]$ApproveSha256,
    [switch]$Isolated,
    [switch]$UseExistingClasses,
    [string]$ClasspathFile = 'target/import-classpath.txt'
)
$ErrorActionPreference='Stop'
$workspace=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
if($Apply -and $Action -ne 'Import'){throw '-Apply is only valid with Import'}
if($Apply -and $ApproveSha256 -notmatch '^[a-f0-9]{64}$'){throw 'Apply requires the reviewed dataset SHA-256'}
$saved=@{}
foreach($key in @('DB_URL','DB_USER','DB_PASSWORD','QARYATI_SHARE_ISOLATED')){$saved[$key]=[Environment]::GetEnvironmentVariable($key,'Process')}
try {
    if($Action -ne 'Validate') {
        if($Isolated) {
            $run=$env:QARYATI_TEST_RUN_ID
            $expected=Join-Path $workspace "target\postgres-test-$run\data"
            if($run -notmatch '^[a-f0-9]{32}$' -or $env:QARYATI_TEST_DATA_DIR -ne $expected -or
                ([IO.File]::ReadAllText((Join-Path (Split-Path $expected) 'test-run.id'))).Trim() -ne $run){throw 'Use the owned disposable test workflow for -Isolated'}
            $env:DB_URL=$env:QARYATI_TEST_DB_URL;$env:DB_USER='qaryati_test';$env:DB_PASSWORD='';$env:QARYATI_SHARE_ISOLATED='1'
        } else {
            $env:QARYATI_SHARE_ISOLATED=$null
            $envFile=Join-Path $workspace '.env'
            if(!(Test-Path -LiteralPath $envFile)){throw 'Configure a local .env first'}
            foreach($line in [IO.File]::ReadAllLines($envFile)) {
                if($line -match '^\s*(?:export\s+)?(DB_URL|DB_USER|DB_PASSWORD)\s*=\s*(.*?)\s*$') {
                    $key=$matches[1];$value=$matches[2]
                    if($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))){$value=$value.Substring(1,$value.Length-2)}
                    [Environment]::SetEnvironmentVariable($key,$value,'Process')
                }
            }
        }
    }
    Push-Location $workspace
    try {
        if(!$UseExistingClasses){
            & .\mvnw.cmd -q -Plocality-tools -DskipTests compile dependency:build-classpath '-Dmdep.outputFile=target/import-classpath.txt'
            if($LASTEXITCODE -ne 0){throw 'Locality tools build failed'}
        }
        if(!(Test-Path -LiteralPath 'target/locality-build/classes/com/group11/qaryati/locality/LocalityImportCli.class')){throw 'Compile the locality tools first'}
        $classpath=(Join-Path $workspace 'target\locality-build\classes')+';'+[IO.File]::ReadAllText([IO.Path]::GetFullPath($ClasspathFile)).Trim()
        $toolArgs=@('-cp',$classpath,'com.group11.qaryati.locality.LocalityImportCli','--shared',$Action.ToLowerInvariant(),'--file',$File,'--report',$Report)
        if($Apply){$toolArgs+=@('--apply','--approve-sha256',$ApproveSha256)}
        & java @toolArgs
        if($LASTEXITCODE -ne 0){throw 'Shared data validation/conflict failure; no import was committed. Inspect the local report.'}
    } finally {Pop-Location}
} finally {foreach($key in $saved.Keys){[Environment]::SetEnvironmentVariable($key,$saved[$key],'Process')}}
