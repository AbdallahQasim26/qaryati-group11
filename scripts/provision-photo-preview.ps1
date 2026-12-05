param(
    [Parameter(Mandatory)]
    [ValidatePattern('^ep-shiny-river-bgrrqa3m(?:\.[a-z0-9-]+)*\.neon\.tech$')]
    [string]$TestHost,
    [string]$Jar = 'target/qaryati-0.0.1-SNAPSHOT.jar'
)

$ErrorActionPreference = 'Stop'
$team = 'team_4qrReogG617CndA0mOfKSmWK'
$projectId = 'prj_9EZZX3qzSYm2Ss5WPQs3Zh0Oz9FT'
$archive = (Resolve-Path -LiteralPath $Jar).Path
if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -cne
        '503D444AB5EEBD7E333F148DAD8D1AD13ED8F14C4A666171821855A3C7B556D5') {
    throw 'The reviewed release JAR is required.'
}

$saved = @{}
foreach ($name in 'DB_URL','DB_USER','DB_PASSWORD') {
    $saved[$name] = [Environment]::GetEnvironmentVariable($name,'Process')
}
$step = 'isolated database inspection'
try {
    $dbSecret = Read-Host 'Password for qaryati_preview_owner on isolated Neon only' -AsSecureString
    $database = 'qaryati_preview_v25'
    $env:DB_URL = 'jdbc:postgresql://{0}/{1}?sslmode=verify-full&channelBinding=require&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory' -f $TestHost,$database
    $env:DB_USER = 'qaryati_preview_owner'
    $env:DB_PASSWORD = [Net.NetworkCredential]::new('', $dbSecret).Password
    $cli = @('-Dloader.main=com.group11.qaryati.locality.CloudCatalogCli','-cp',$archive,
             'org.springframework.boot.loader.launch.PropertiesLauncher')
    $inspection = @(& java @cli inspect "$TestHost/$database")
    if ($LASTEXITCODE -ne 0) { throw 'The isolated database could not be read.' }
    foreach ($line in 'PostgreSQL server_version_num=180007 | database identity=matched | read-only=true',
            'Flyway history version=25 | pending=0','Applied migration checksums validated.',
            'villages=2','sources=0','app_users=0','auth_sessions=0','village_photos=0','managed_approved_photos=0',
            'stored_photo_bytes=0','unvalidated_public_foreign_keys=0') {
        if ($inspection -cnotcontains $line) { throw 'Isolated database identity, Flyway or fixture checks failed.' }
    }

    $step = 'Vercel project inspection'
    $vercelSecret = Read-Host 'Existing Vercel token scoped to the Qaryati Hobby team' -AsSecureString
    $headers = @{Authorization = 'Bearer ' + [Net.NetworkCredential]::new('', $vercelSecret).Password}
    $projectUrl = 'https://api.vercel.com/v9/projects/{0}?teamId={1}' -f $projectId,$team
    $project = Invoke-RestMethod -TimeoutSec 20 -Uri $projectUrl -Headers $headers
    if ($project.id -cne $projectId -or $project.accountId -cne $team -or $project.name -cne 'qaryati-group11') {
        throw 'Vercel project identity not verified.'
    }
    $envUrl = 'https://api.vercel.com/v10/projects/{0}/env?teamId={1}' -f $projectId,$team
    $getUrl = $envUrl + '&decrypt=false'
    $listing = Invoke-RestMethod -TimeoutSec 20 -Uri $getUrl -Headers $headers
    if (!$listing.PSObject.Properties['envs']) { throw 'Unrecognized environment inventory.' }
    if (@($listing.envs | Where-Object { 'preview' -in $_.target }).Count -ne 0) {
        throw 'Existing Preview variables require inspection before any provisioning.'
    }
    $keys = 'DB_URL','DB_USER','DB_PASSWORD','APP_BOOTSTRAP_ENABLED'
    $step = 'Preview-only environment provisioning'
    $values = @($env:DB_URL,$env:DB_USER,$env:DB_PASSWORD,'false')
    $items = for ($i=0; $i -lt $keys.Length; $i++) {
        $type = if ($keys[$i] -eq 'APP_BOOTSTRAP_ENABLED') { 'plain' } else { 'sensitive' }
        @{key=$keys[$i];value=$values[$i];type=$type;target=@('preview');comment='Isolated V25 test project only'}
    }
    $post = @{Method='Post';TimeoutSec=20;Uri=$envUrl;Headers=$headers;ContentType='application/json';
             Body=(ConvertTo-Json -InputObject @($items) -Depth 5 -Compress)}
    Invoke-RestMethod @post | Out-Null
    $verified = Invoke-RestMethod -TimeoutSec 20 -Uri $getUrl -Headers $headers
    foreach ($key in $keys) {
        $match = @($verified.envs | Where-Object { $_.key -ceq $key -and 'preview' -in $_.target })
        if ($match.Count -ne 1 -or @($match[0].target).Count -ne 1) { throw 'Unexpected environment scope.' }
    }
    'Verified isolated V25 over TLS; four test settings are scoped solely to Preview. No deployment requested.'
} catch {
    Write-Error ("Stopped during " + $step + ". Review project metadata before repeating; no deployment was requested.")
} finally {
    foreach ($name in $saved.Keys) { [Environment]::SetEnvironmentVariable($name,$saved[$name],'Process') }
    if ($headers) { $headers.Clear() }
    if ($vercelSecret) { $vercelSecret.Dispose() }
    if ($dbSecret) { $dbSecret.Dispose() }
    Remove-Variable values,items,post -ErrorAction SilentlyContinue
}
