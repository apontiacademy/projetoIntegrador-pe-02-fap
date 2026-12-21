# Execute com JDK 21 e Docker. A CI fornece o banco pelo ambiente.
param([switch]$UseTestDatabase)

$ErrorActionPreference = 'Stop'
$container = $null
$saved = @{}
foreach ($key in 'POSTGRES_PASSWORD','TERAPLOY_TEST_JDBC_URL','TERAPLOY_TEST_DB_USER','TERAPLOY_TEST_DB_PASSWORD') {
    $saved[$key] = [Environment]::GetEnvironmentVariable($key)
}

Push-Location "$PSScriptRoot/../apps/backend"
try {
    if ($UseTestDatabase) {
        if ($env:TERAPLOY_TEST_JDBC_URL -notmatch '^jdbc:postgresql:.+') {
            throw 'Informe TERAPLOY_TEST_JDBC_URL para o banco de teste.'
        }
    } else {
        $env:POSTGRES_PASSWORD = [guid]::NewGuid().ToString('N')
        $container = docker run --rm -d -p 127.0.0.1::5432 -e POSTGRES_PASSWORD `
            -e POSTGRES_USER=teraploy -e POSTGRES_DB=teraploy_test postgres:17-alpine
        if ($LASTEXITCODE) { throw 'Falha ao iniciar PostgreSQL.' }
        $endpoint = docker port $container 5432/tcp
        if ($endpoint -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Porta de teste indisponivel.' }
        $env:TERAPLOY_TEST_JDBC_URL = "jdbc:postgresql://127.0.0.1:$($Matches[1])/teraploy_test"
        $env:TERAPLOY_TEST_DB_USER = 'teraploy'
        $env:TERAPLOY_TEST_DB_PASSWORD = $env:POSTGRES_PASSWORD
        for ($i = 0; $i -lt 30; $i++) {
            docker exec $container pg_isready -q -h 127.0.0.1 -U teraploy -d teraploy_test
            if ($LASTEXITCODE -eq 0) { break }
            Start-Sleep -Seconds 1
        }
        if ($LASTEXITCODE) { throw 'PostgreSQL indisponivel.' }
    }

    if ($env:OS -eq 'Windows_NT') {
        .\mvnw.cmd -B -ntp clean verify
    } else {
        sh ./mvnw -B -ntp clean verify
    }
    if ($LASTEXITCODE) { throw 'Falha no Maven verify.' }

    $report = 'target/surefire-reports/TEST-br.com.teraploy.api.ApiIntegrationTest.xml'
    [xml]$result = Get-Content -Raw $report
    if ([int]$result.testsuite.tests -lt 1 -or [int]$result.testsuite.skipped -ne 0) {
        throw 'O teste HTTP com PostgreSQL precisa ser executado.'
    }
} finally {
    Pop-Location
    foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key, $saved[$key]) }
    if ($container) { docker stop -t 2 $container | Out-Null }
}
