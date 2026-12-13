# Ratchet check: tests may not shrink, coverage may not drop.
# Usage: run after `mvn verify` (surefire reports + jacoco csv must exist).
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$baselineFile = Join-Path $root '.ratchet\baseline.json'
$surefire = Join-Path $root 'backend\target\surefire-reports'
$jacocoCsv = Join-Path $root 'backend\target\site\jacoco\jacoco.csv'

if (-not (Test-Path $baselineFile)) { throw "missing $baselineFile" }
if (-not (Test-Path $surefire)) { throw "missing surefire reports; run: mvn -f backend/pom.xml verify" }
if (-not (Test-Path $jacocoCsv)) { throw "missing jacoco report; run: mvn -f backend/pom.xml verify" }

$baseline = Get-Content $baselineFile -Raw | ConvertFrom-Json

$tests = 0
$failures = 0
$errors = 0
$skipped = 0
Get-ChildItem $surefire -Filter 'TEST-*.xml' | ForEach-Object {
    [xml]$x = Get-Content $_.FullName
    $tests += [int]$x.testsuite.tests
    $failures += [int]$x.testsuite.failures
    $errors += [int]$x.testsuite.errors
    $skipped += [int]$x.testsuite.skipped
}

$rows = Import-Csv $jacocoCsv
$missed = ($rows | Measure-Object -Property LINE_MISSED -Sum).Sum
$covered = ($rows | Measure-Object -Property LINE_COVERED -Sum).Sum
$totalLines = $missed + $covered
$coverage = if ($totalLines -gt 0) { [math]::Round($covered * 100.0 / $totalLines, 2) } else { 0 }

Write-Host "ratchet: tests=$tests (baseline=$($baseline.minTests)) skipped=$skipped failures=$failures errors=$errors"
Write-Host "ratchet: lineCoverage=$coverage% (baseline=$($baseline.minLineCoverage)%)"

$violations = @()
if ($failures -gt 0 -or $errors -gt 0) { $violations += "tests failed or errored" }
if ($tests -lt [int]$baseline.minTests) { $violations += "test count dropped: $tests < $($baseline.minTests)" }
if ($skipped -gt [int]$baseline.maxSkipped) { $violations += "skipped tests: $skipped > $($baseline.maxSkipped)" }
if ($coverage -lt [double]$baseline.minLineCoverage) { $violations += "coverage dropped: $coverage% < $($baseline.minLineCoverage)%" }

if ($violations.Count -gt 0) {
    Write-Host ""
    Write-Host "RATCHET FAILED:"
    $violations | ForEach-Object { Write-Host "  - $_" }
    exit 1
}

Write-Host "RATCHET OK"
exit 0
