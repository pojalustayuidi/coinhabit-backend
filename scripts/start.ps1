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
docker compose config --quiet
if ($LASTEXITCODE) { throw 'Check .env and Docker Compose' }
docker compose up -d --build --wait --wait-timeout 300
if ($LASTEXITCODE) { docker compose ps -a; throw 'Check docker compose logs --tail=80' }
docker compose ps
Invoke-RestMethod http://127.0.0.1:8080/healthz
