$ErrorActionPreference = 'Stop'
$root = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N'))
$null = New-Item -ItemType Directory -Path "$root/scripts" -Force
Copy-Item "$PSScriptRoot/start.ps1" "$root/scripts/"
Copy-Item "$PSScriptRoot/../.env.example" $root
Push-Location $root
try {
    & ./scripts/start.ps1 -PrepareOnly
    $initial = Get-Content .env
    $secrets = @($initial | Where-Object { $_ -match '^(POSTGRES_PASSWORD|RABBITMQ_PASSWORD|JWT_SECRET|[A-Z]+_DB_PASSWORD)=.+' })
    $values = @($secrets | ForEach-Object { ($_ -split '=', 2)[1] } | Sort-Object -Unique)
    if ($secrets.Count -ne 7 -or $values.Count -ne 7) { throw 'Expected seven distinct secrets' }
    $hash = (Get-FileHash .env).Hash
    & ./scripts/start.ps1 -PrepareOnly
    if ((Get-FileHash .env).Hash -ne $hash) { throw 'Startup changed existing credentials' }
    $legacy = @($initial | Where-Object { $_ -notmatch '^[A-Z]+_DB_PASSWORD=' })
    $legacy | Set-Content .env -Encoding Ascii
    & ./scripts/start.ps1 -PrepareOnly
    $upgraded = Get-Content .env
    foreach ($line in $legacy) {
        if ($upgraded -cnotcontains $line) { throw 'Lost existing configuration' }
    }
    if (@($upgraded | Where-Object { $_ -match '^[A-Z]+_DB_PASSWORD=.+' }).Count -ne 4) {
        throw 'Missing service credentials'
    }
} finally {
    Pop-Location
    Remove-Item -LiteralPath $root -Recurse -Force
}
