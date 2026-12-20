param([switch]$PrepareOnly)
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if (!(Test-Path .env)) {
    $lines = Get-Content .env.example
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        foreach ($key in @('POSTGRES_PASSWORD','RABBITMQ_PASSWORD','JWT_SECRET')) {
            $bytes = New-Object byte[] 48
            $rng.GetBytes($bytes)
            $lines = $lines -replace "^$key=.*$", "$key=$([Convert]::ToBase64String($bytes))"
        }
        $lines | Out-File .env -Encoding ascii -NoClobber
    } finally { $rng.Dispose() }
}
# Add missing application credentials without rotating existing secrets.
$path = (Resolve-Path .env).Path
$original = [IO.File]::ReadAllText($path)
$updated = $original
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    foreach ($key in @('AUTH_DB_PASSWORD','HABIT_DB_PASSWORD','SAVINGS_DB_PASSWORD','GAMIFICATION_DB_PASSWORD')) {
        $pattern = "(?m)^[ \t]*$key[ \t]*=[ \t]*\r?$"
        if ($updated -match "(?m)^[ \t]*$key[ \t]*=" -and $updated -notmatch $pattern) { continue }
        $bytes = New-Object byte[] 48
        $rng.GetBytes($bytes)
        $line = "$key=$([Convert]::ToBase64String($bytes))"
        if ($updated -match $pattern) { $updated = $updated -replace $pattern, $line }
        else { $updated += "`r`n$line`r`n" }
    }
} finally { $rng.Dispose() }
if ($updated -cne $original) {
    [IO.File]::WriteAllText($path, $updated, [Text.UTF8Encoding]::new($false))
}
if ($PrepareOnly) { return }
docker compose config --quiet
if ($LASTEXITCODE) { throw 'Check .env and Docker Compose' }
docker compose up -d --build --wait --wait-timeout 300
if ($LASTEXITCODE) { docker compose ps -a; throw 'Check docker compose logs --tail=80' }
docker compose ps
$gateway = 'http://127.0.0.1:8080'
$result = Invoke-RestMethod "$gateway/healthz"
if ($result.gateway -ne 'UP') { throw 'NGINX is not ready' }
$api = Invoke-RestMethod "$gateway/swagger/openapi.json"
Write-Host "CoinHabit $($api.info.version) - $gateway/swagger/"
