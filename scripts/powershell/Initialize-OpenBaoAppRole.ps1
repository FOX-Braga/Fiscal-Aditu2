# Configuração ÚNICA: cria no OpenBao a identidade de máquina (AppRole) da aplicação Fiscal Audit.
# Depois disso a API entra no cofre sozinha, sem ninguém digitar token.
#
# O token administrativo é pedido uma única vez, fica só neste processo e não é gravado.
# A credencial gerada (role_id + secret_id) vai para um arquivo fora do repositório, legível só pelo
# usuário do Windows que executa a API. Permissões concedidas (privilégio mínimo):
#   - leitura de kv/SIEG (chave da API do SIEG)
#   - criação/leitura de kv/fiscal-audit/certificates/* (certificados A1 cadastrados no painel)
[CmdletBinding()]
param(
    [string]$Address = 'http://127.0.0.1:8200',
    [string]$OutputFile = (Join-Path $env:USERPROFILE 'FiscalAudit\openbao-approle.json'),
    [string]$KvMount = 'kv',
    [switch]$RotateSecretId
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
if ([IO.Path]::GetFullPath($OutputFile).StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'A credencial não pode ficar dentro do repositório.'
}

function Invoke-Bao([string]$Method, [string]$Path, $Body) {
    $params = @{ Method = $Method; Uri = "$Address/v1/$Path"; Headers = @{ 'X-Vault-Token' = $script:adminToken }; UseBasicParsing = $true }
    if ($null -ne $Body) { $params.Body = ($Body | ConvertTo-Json -Depth 5 -Compress); $params.ContentType = 'application/json' }
    Invoke-RestMethod @params
}

$health = Invoke-RestMethod -Uri "$Address/v1/sys/seal-status" -UseBasicParsing
if ($health.sealed) { throw 'O OpenBao está selado. Desbloqueie o cofre e rode este script de novo.' }

$secure = Read-Host 'Token ADMINISTRATIVO do OpenBao (usado só agora, não é gravado)' -AsSecureString
$script:adminToken = [System.Net.NetworkCredential]::new('', $secure).Password
try {
    $auths = Invoke-Bao GET 'sys/auth' $null
    if (-not ($auths.PSObject.Properties.Name -contains 'approle/') -and -not ($auths.data.PSObject.Properties.Name -contains 'approle/')) {
        Invoke-Bao POST 'sys/auth/approle' @{ type = 'approle'; description = 'Identidades de máquina do Fiscal Audit' } | Out-Null
        Write-Host 'AppRole habilitado.'
    }

    $policy = @"
path "$KvMount/data/SIEG" {
  capabilities = ["read"]
}
path "$KvMount/data/fiscal-audit/certificates/*" {
  capabilities = ["create", "update", "read"]
}
"@
    Invoke-Bao PUT 'sys/policies/acl/fiscal-audit-app' @{ policy = $policy } | Out-Null

    Invoke-Bao POST 'auth/approle/role/fiscal-audit-app' @{
        token_policies = @('fiscal-audit-app')
        token_ttl      = '1h'
        token_max_ttl  = '2h'
        secret_id_ttl  = '0'
        token_type     = 'service'
    } | Out-Null

    $roleId = (Invoke-Bao GET 'auth/approle/role/fiscal-audit-app/role-id' $null).data.role_id
    if ((Test-Path -LiteralPath $OutputFile) -and -not $RotateSecretId) {
        $existing = Get-Content -LiteralPath $OutputFile -Raw | ConvertFrom-Json
        if ($existing.role_id -eq $roleId) {
            Write-Host "Política e papel atualizados. Credencial existente mantida em $OutputFile (use -RotateSecretId para trocar)."
            return
        }
    }
    $secretId = (Invoke-Bao POST 'auth/approle/role/fiscal-audit-app/secret-id' @{}).data.secret_id

    New-Item -ItemType Directory -Force -Path (Split-Path $OutputFile) | Out-Null
    @{ role_id = $roleId; secret_id = $secretId } | ConvertTo-Json -Compress |
        Set-Content -LiteralPath $OutputFile -Encoding ascii -NoNewline
    # Só o usuário atual lê o arquivo.
    $acl = New-Object Security.AccessControl.FileSecurity
    $acl.SetAccessRuleProtection($true, $false)
    $acl.AddAccessRule((New-Object Security.AccessControl.FileSystemAccessRule(
        [Security.Principal.WindowsIdentity]::GetCurrent().Name, 'Read,Write', 'Allow')))
    Set-Acl -LiteralPath $OutputFile -AclObject $acl

    # Prova: login com a credencial nova e leitura permitida.
    $login = Invoke-RestMethod -Method POST -Uri "$Address/v1/auth/approle/login" -UseBasicParsing `
        -ContentType 'application/json' -Body (@{ role_id = $roleId; secret_id = $secretId } | ConvertTo-Json -Compress)
    $policies = $login.auth.policies -join ', '
    Write-Host "Credencial da aplicação criada em $OutputFile (políticas: $policies, token de $($login.auth.lease_duration)s)."
} finally {
    $script:adminToken = $null
    $secure.Dispose()
}
