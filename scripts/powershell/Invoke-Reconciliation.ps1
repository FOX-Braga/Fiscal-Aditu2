# Conciliação mensal ADN x SIEG das NFS-e emitidas por uma empresa. Somente leitura e somente aviso.
# O token do OpenBao é digitado aqui, fica apenas neste processo e é removido ao final.
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [string]$Cnpj,

    [Parameter(Mandatory)]
    [ValidatePattern('\A\d{4}-\d{2}\z')]
    [string]$Mes,

    [Parameter(Mandatory)]
    [ValidatePattern('\A[0-9a-fA-F]{40}\z')]
    [string]$Thumbprint,

    [string]$OutputDir = (Join-Path $env:USERPROFILE 'FiscalAudit\execucoes'),
    [string]$Jar = 'workers/fiscal-worker/target/fiscal-worker-0.1.0-SNAPSHOT.jar',
    [string]$SiegSecretRef = 'kv/SIEG',
    [string]$SiegSecretField = 'TOKEN_TESTE'
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
if (-not [IO.Path]::IsPathRooted($Jar)) { $Jar = Join-Path $root $Jar }
$jarPath = (Resolve-Path -LiteralPath $Jar).Path
if ($OutputDir.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'O relatório contém dados fiscais reais: use uma pasta fora do repositório.'
}

$approleFile = Join-Path $env:USERPROFILE 'FiscalAudit\openbao-approle.json'
if (Test-Path -LiteralPath $approleFile) {
    # Login automático (AppRole) criado por Initialize-OpenBaoAppRole.ps1: nada é digitado.
    $login = Invoke-RestMethod -Method POST -Uri 'http://127.0.0.1:8200/v1/auth/approle/login' -UseBasicParsing `
        -ContentType 'application/json' -Body (Get-Content -LiteralPath $approleFile -Raw)
    $secure = ConvertTo-SecureString $login.auth.client_token -AsPlainText -Force
    $login = $null
} else {
    $secure = Read-Host 'Token de leitura do OpenBao (nao sera exibido)' -AsSecureString
}
$settings = @{
    FA_BAO_TOKEN              = [System.Net.NetworkCredential]::new('', $secure).Password
    FA_EXTERNAL_CALLS_ENABLED = 'true'
    FA_EXTERNAL_WRITES_ENABLED = 'false'
    FA_DEMO_MODE              = 'false'
    ADN_READ_ENABLED          = 'true'
    SIEG_READ_ENABLED         = 'true'
    SIEG_WRITE_ENABLED        = 'false'
    ADN_BASE_URL              = 'https://adn.nfse.gov.br/contribuintes'
    ADN_CERT_THUMBPRINT       = $Thumbprint.ToUpperInvariant()
    SIEG_BASE_URL             = 'https://api.sieg.com/api/v1'
    SIEG_SECRET_REF           = $SiegSecretRef
    SIEG_SECRET_FIELD         = $SiegSecretField
    OPENBAO_ADDR              = 'http://127.0.0.1:8200'
}
$previous = @{}
try {
    foreach ($key in $settings.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $settings[$key], 'Process')
    }
    & java -jar $jarPath --spring.profiles.active=reconcile-once "--fa.reconcile.cnpj=$Cnpj" "--fa.reconcile.month=$Mes" "--fa.reconcile.output-dir=$OutputDir"
    $code = $LASTEXITCODE
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process')
    }
    $settings.FA_BAO_TOKEN = $null
    $secure.Dispose()
}
switch ($code) {
    0 { Write-Host 'Resultado: conciliação concluída sem pendências.' }
    2 { Write-Host 'Resultado: conciliação concluída COM AVISOS. Veja a lista acima.' }
    3 { Write-Host 'Resultado: conciliação INCONCLUSIVA. Uma das fontes não foi lida por completo.' }
    default { Write-Host "Resultado: a execução falhou (código $code). Veja a mensagem de erro acima." }
}
