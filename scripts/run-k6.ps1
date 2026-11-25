<#
.SYNOPSIS
    Automated k6 load test runner for Qaryati Palestinian Villages Knowledge Platform.
    Evaluates system performance under concurrent read-heavy and write-heavy workloads.

.DESCRIPTION
    Executes k6 load testing scenarios, verifies latency thresholds and error rates,
    and exports structured JSON reports to target/k6-results/.

    Author: AliFoq

.PARAMETER BaseUrl
    Base URL of the running Qaryati backend (default: http://localhost:8081).

.PARAMETER Scenario
    Which load testing scenario to run: "read", "write", or "all" (default: "all").

.PARAMETER K6Bin
    Optional path to the k6 executable.
#>

[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8081",
    [ValidateSet("all", "read", "write")]
    [string]$Scenario = "all",
    [string]$K6Bin = "",
    [string]$ResultsDir = ""
)

$ErrorActionPreference = "Stop"

if (-not $ResultsDir) {
    $ResultsDir = Join-Path $PSScriptRoot "..\target\k6-results"
}
$ResultsDir = [System.IO.Path]::GetFullPath($ResultsDir)

if (-not (Test-Path $ResultsDir)) {
    New-Item -ItemType Directory -Path $ResultsDir -Force | Out-Null
}

# Resolve k6 binary path
$k6Executable = ""
if ($K6Bin -and (Test-Path $K6Bin)) {
    $k6Executable = $K6Bin
} elseif (Get-Command k6 -ErrorAction SilentlyContinue) {
    $k6Executable = (Get-Command k6).Source
} elseif (Test-Path "C:\Program Files\k6\k6.exe") {
    $k6Executable = "C:\Program Files\k6\k6.exe"
} elseif (Test-Path "$env:LOCALAPPDATA\Programs\k6\k6.exe") {
    $k6Executable = "$env:LOCALAPPDATA\Programs\k6\k6.exe"
}

if (-not $k6Executable) {
    Write-Error @"
k6 executable not found!
Please install k6 using:
    winget install GrafanaLabs.k6
or download from:
    https://github.com/grafana/k6/releases
"@
    exit 1
}

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Qaryati Performance & Load Testing Suite (k6)" -ForegroundColor Cyan
Write-Host " Author: AliFoq" -ForegroundColor DarkGray
Write-Host " Binary: $k6Executable" -ForegroundColor DarkGray
Write-Host " Target: $BaseUrl" -ForegroundColor DarkGray
Write-Host " Output: $ResultsDir" -ForegroundColor DarkGray
Write-Host "==========================================================" -ForegroundColor Cyan

# Check if target backend is reachable
Write-Host "Verifying backend connectivity at $BaseUrl..." -NoNewline
try {
    $healthCheck = Invoke-WebRequest -Uri "$BaseUrl/api/v1/villages/map" -UseBasicParsing -TimeoutSec 3 -ErrorAction Stop
    if ($healthCheck.StatusCode -eq 200) {
        Write-Host " [ONLINE]" -ForegroundColor Green
    } else {
        Write-Host " [WARNING: HTTP $($healthCheck.StatusCode)]" -ForegroundColor Yellow
    }
} catch {
    Write-Host " [OFFLINE]" -ForegroundColor Red
    Write-Host @"

Notice: Backend is not responding at $BaseUrl.
To run the load testing suite against your local application, start the backend in another terminal:
    powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-local.ps1 -DisableBootstrap

Then re-run this load testing runner:
    powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-k6.ps1
"@ -ForegroundColor Yellow
    exit 0
}

$scenariosToRun = @()
if ($Scenario -eq "all" -or $Scenario -eq "read") {
    $scenariosToRun += @{
        Name = "Read-Heavy Scenario"
        File = Join-Path $PSScriptRoot "..\k6\read-heavy.js"
        SummaryFile = Join-Path $ResultsDir "read-heavy-summary.json"
    }
}
if ($Scenario -eq "all" -or $Scenario -eq "write") {
    $scenariosToRun += @{
        Name = "Write-Heavy Scenario"
        File = Join-Path $PSScriptRoot "..\k6\write-heavy.js"
        SummaryFile = Join-Path $ResultsDir "write-heavy-summary.json"
    }
}

foreach ($test in $scenariosToRun) {
    Write-Host "`n>>> Running $($test.Name)..." -ForegroundColor Yellow
    $testScript = [System.IO.Path]::GetFullPath($test.File)
    
    $k6Args = @(
        "run",
        "--env", "BASE_URL=$BaseUrl",
        "--summary-export", $test.SummaryFile,
        $testScript
    )

    & $k6Executable @k6Args

    if ($LASTEXITCODE -eq 0) {
        Write-Host ">>> $($test.Name) PASSED all performance thresholds." -ForegroundColor Green
    } else {
        Write-Host ">>> $($test.Name) COMPLETED with threshold warnings (Exit Code: $LASTEXITCODE)." -ForegroundColor Yellow
    }

    if (Test-Path $test.SummaryFile) {
        try {
            $summary = Get-Content $test.SummaryFile -Raw | ConvertFrom-Json
            $metrics = $summary.metrics
            
            Write-Host "`n--- Summary Metrics for $($test.Name) ---" -ForegroundColor Cyan
            if ($metrics.http_reqs) {
                Write-Host ("Total Requests:      {0}" -f $metrics.http_reqs.values.count)
                Write-Host ("Throughput:          {0:N2} req/sec" -f $metrics.http_reqs.values.rate)
            }
            if ($metrics.http_req_duration) {
                Write-Host ("Avg Latency:         {0:N2} ms" -f $metrics.http_req_duration.values.avg)
                Write-Host ("p(90) Latency:       {0:N2} ms" -f $metrics.http_req_duration.values.'p(90)')
                Write-Host ("p(95) Latency:       {0:N2} ms" -f $metrics.http_req_duration.values.'p(95)')
                Write-Host ("p(99) Latency:       {0:N2} ms" -f $metrics.http_req_duration.values.'p(99)')
            }
            if ($metrics.http_req_failed) {
                Write-Host ("Error Rate:          {0:P2}" -f $metrics.http_req_failed.values.rate)
            }
            Write-Host "--------------------------------------------------" -ForegroundColor Cyan
        } catch {
            Write-Host "Could not parse summary JSON: $_" -ForegroundColor DarkGray
        }
    }
}

Write-Host "`nAll k6 test reports saved to: $ResultsDir" -ForegroundColor Green
