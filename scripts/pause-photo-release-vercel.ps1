param(
    [Parameter(Mandatory)][ValidatePattern('^prj_[A-Za-z0-9]+$')][string]$ProjectId,
    [Parameter(Mandatory)][ValidatePattern('^team_[A-Za-z0-9]+$')][string]$TeamId
)

$ErrorActionPreference = 'Stop'
$secret = Read-Host 'Vercel token scoped to the Qaryati team' -AsSecureString
try {
    $headers = @{Authorization = 'Bearer ' + [Net.NetworkCredential]::new('', $secret).Password}
    $project = Invoke-RestMethod -TimeoutSec 20 -Headers $headers -Uri "https://api.vercel.com/v9/projects/${ProjectId}?teamId=$TeamId"
    if ($project.id -cne $ProjectId -or $project.accountId -cne $TeamId -or $project.name -cne 'qaryati-group11') {
        throw 'The selected Vercel project and team were not verified.'
    }
    if ((Read-Host 'Pause only Qaryati production. Enter PAUSE-QARYATI') -cne 'PAUSE-QARYATI') {
        throw 'Production pause was not confirmed.'
    }
    Invoke-RestMethod -Method Post -TimeoutSec 20 -Headers $headers -ContentType 'application/json' -Body '{}' `
        -Uri "https://api.vercel.com/v1/projects/$ProjectId/pause?teamId=$TeamId" | Out-Null
    Write-Output 'Pause request accepted for qaryati-group11. Verify DEPLOYMENT_PAUSED on the production domain.'
} finally {
    if ($headers) { $headers.Clear() }
    $secret.Dispose()
}
