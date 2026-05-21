$ErrorActionPreference = "SilentlyContinue"

$ports = @(5173, 8080, 7474, 7687)

Write-Host "Listening ports"
netstat -ano | Select-String -Pattern (($ports | ForEach-Object { ":$_" }) -join "|")

Write-Host ""
Write-Host "HTTP checks"

function Test-Http($Name, $Url) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 3
        $bodyStatus = ""
        try {
            $json = $response.Content | ConvertFrom-Json
            if ($json.status) {
                $bodyStatus = " status=$($json.status)"
            }
        } catch {
            $bodyStatus = ""
        }
        Write-Host "$Name OK $($response.StatusCode)$bodyStatus $Url"
    } catch {
        Write-Host "$Name DOWN $Url - $($_.Exception.Message)"
    }
}

Test-Http "frontend" "http://127.0.0.1:5173"
Test-Http "backend" "http://127.0.0.1:8080/api/health"
Test-Http "backend deps" "http://127.0.0.1:8080/api/health/dependencies"
Test-Http "neo4j browser" "http://127.0.0.1:7474"
