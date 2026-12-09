[CmdletBinding()]
param(
    [string]$Jar = 'apps/api/target/api-0.1.0-SNAPSHOT.jar'
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$settings = @{
    FA_ACCESS_ORIGIN = 'http://127.0.0.1:5174'
    FA_OIDC_ISSUER = 'http://127.0.0.1:8180/realms/fiscal-audit'
    FA_OIDC_CLIENT_ID = 'fiscal-audit-bff'
    FA_ACCESS_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/fiscal_access'
    FA_ACCESS_DB_USER = 'fa_access'
    FA_ACCESS_ADMIN_SUBJECT = '5db0ef08-597a-4063-9a58-1c4dc44b023c'
    FA_ACCESS_DB_PASSWORD = ''
    FA_OIDC_CLIENT_SECRET = ''
}

foreach ($line in Get-Content -LiteralPath (Join-Path $root '.env') -Encoding UTF8) {
    if ($line -match '^([A-Z_]+)=(.*)$' -and $settings.ContainsKey($Matches[1]) -and $Matches[2].Trim()) {
        $settings[$Matches[1]] = $Matches[2].Trim()
    }
}
if (-not $settings.FA_ACCESS_DB_PASSWORD -or -not $settings.FA_OIDC_CLIENT_SECRET) {
    throw 'Preencha FA_ACCESS_DB_PASSWORD e FA_OIDC_CLIENT_SECRET no .env local.'
}
if ($settings.FA_ACCESS_ORIGIN -ne 'http://127.0.0.1:5174') {
    throw 'Este script inicia somente o perfil local na porta 5174.'
}

$settings.SPRING_PROFILES_ACTIVE = 'identity'
$settings.FA_SESSION_SECURE = 'false'
$settings.FA_API_PORT = '8083'
$settings.FA_ACCESS_BIND_ADDRESS = '127.0.0.1'
if (-not [IO.Path]::IsPathRooted($Jar)) { $Jar = Join-Path $root $Jar }
$jarPath = (Resolve-Path -LiteralPath $Jar).Path
$previous = @{}
try {
    foreach ($key in $settings.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $settings[$key], 'Process')
    }
    & java -jar $jarPath
    if ($LASTEXITCODE -ne 0) { throw "A API encerrou com código $LASTEXITCODE." }
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process')
    }
}
