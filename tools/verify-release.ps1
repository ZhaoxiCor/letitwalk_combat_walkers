param(
    [int]$Runs = 3,
    [switch]$Offline
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$reportRoot = Join-Path $root "build\verification"
New-Item -ItemType Directory -Path $reportRoot -Force | Out-Null
$gradleArgs = @("--console=plain")
if ($Offline) {
    $gradleArgs += "--offline"
}

function Invoke-GradleTask {
    param([string[]]$TaskArgs)
    & (Join-Path $root "gradlew.bat") @TaskArgs @gradleArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle failed with exit code $LASTEXITCODE : $($TaskArgs -join ' ')"
    }
}

Push-Location $root
try {
    Invoke-GradleTask @("fetchDependencies", "verifyDependencies")
    Invoke-GradleTask @("clean", "build", "writeReleaseJarPath")
    New-Item -ItemType Directory -Path $reportRoot -Force | Out-Null
    $jar = (Get-Content -LiteralPath (Join-Path $reportRoot "release-jar.txt") -Raw -Encoding UTF8).Trim()
    if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) {
        throw "Gradle did not produce the expected release JAR: $jar"
    }

    $expected = $null
    for ($i = 1; $i -le $Runs; $i++) {
        Write-Host "=== Clean GameTest run $i/$Runs ==="
        Invoke-GradleTask @("runGameTestServer")
        $log = Join-Path $root "run\logs\latest.log"
        if (-not (Test-Path -LiteralPath $log)) {
            throw "GameTest run $i did not produce run/logs/latest.log"
        }
        $content = Get-Content -LiteralPath $log -Raw -Encoding UTF8
        $summary = [regex]::Match($content, "All (\d+) required tests passed :\)")
        if (-not $summary.Success) {
            throw "GameTest run $i did not report all required tests passing."
        }
        $count = [int]$summary.Groups[1].Value
        if ($count -le 0 -or ($null -ne $expected -and $count -ne $expected)) {
            throw "Unexpected GameTest count on run $i : $count (expected $expected)"
        }
        if ($content -match "GAME TESTS FAILED|Required tests failed|No test functions were given") {
            throw "GameTest run $i log contains a failure signature."
        }
        $expected = $count
        Copy-Item -LiteralPath $log -Destination (Join-Path $reportRoot "gametest-run-$i.log") -Force
    }

    $hash = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
    $summary = [ordered]@{
        timestamp = (Get-Date).ToString("o")
        gitCommit = (& git rev-parse HEAD)
        gameTestRuns = $Runs
        gameTestsPerRun = $expected
        jar = $jar
        jarSha256 = $hash
    }
    $summary | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $reportRoot "summary.json") -Encoding UTF8
    Write-Host "Release verification passed: $Runs clean runs x $expected GameTests; JAR $hash"
}
finally {
    Pop-Location
}
