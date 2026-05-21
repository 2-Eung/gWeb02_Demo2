$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$frontend = Join-Path $root "frontend"

Write-Host "Frontend starting at http://127.0.0.1:5173"
Write-Host "This process keeps running. Press Ctrl+C to stop it."
Push-Location $frontend
try {
    & npm.cmd run dev -- --host 127.0.0.1
} finally {
    Pop-Location
}
