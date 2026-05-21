$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$backend = Join-Path $root "backend"

$gradle = Get-Command gradle -ErrorAction SilentlyContinue
if ($gradle) {
    $gradlePath = $gradle.Source
} else {
    $wrapperRoot = Join-Path $env:USERPROFILE ".gradle\wrapper\dists"
    $gradlePath = Get-ChildItem -Path $wrapperRoot -Recurse -Filter "gradle.bat" -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -match "gradle-(9|8\.(1[4-9]|[2-9][0-9]))" } |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}

if (-not $gradlePath) {
    throw "Gradle 8.14+ or 9.x was not found. Install Gradle or run this project from IntelliJ."
}

Write-Host "Backend starting at http://127.0.0.1:8080/api/health"
Write-Host "This process keeps running. Press Ctrl+C to stop it."
Push-Location $backend
try {
    & $gradlePath bootRun
} finally {
    Pop-Location
}
