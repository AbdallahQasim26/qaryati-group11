param(
    [ValidateRange(5,180)][int]$TimeoutSeconds = 90
)

$ErrorActionPreference = 'Stop'
$url = 'https://qaryati-group11.onrender.com/healthz'
$timer = [Diagnostics.Stopwatch]::StartNew()
$status = 'no response'

do {
    try {
        $response = Invoke-WebRequest -Uri $url -UseBasicParsing -MaximumRedirection 0 -TimeoutSec 8
        $status = 'HTTP ' + [int]$response.StatusCode
        if ($response.StatusCode -eq 200 -and $response.Headers['Content-Type'] -match 'json') {
            $health = ConvertFrom-Json -InputObject $response.Content
            if ($health.status -ceq 'UP') {
                Write-Output "Render service verified: HTTP 200, status UP, $([int]$timer.Elapsed.TotalSeconds)s."
                return
            }
        }
    } catch {
        if ($_.Exception.Response) { $status = 'HTTP ' + [int]$_.Exception.Response.StatusCode }
    }
    if ($timer.Elapsed.TotalSeconds -lt $TimeoutSeconds) { Start-Sleep -Seconds 4 }
} while ($timer.Elapsed.TotalSeconds -lt $TimeoutSeconds)

throw "Render health did not report UP within ${TimeoutSeconds}s. Last response: $status."
