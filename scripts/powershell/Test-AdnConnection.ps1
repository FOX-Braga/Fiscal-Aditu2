# Diagnóstico de transporte em homologação. O certificado fica no Windows.
[CmdletBinding(DefaultParameterSetName = 'Certificate')]
param(
    [Parameter(Mandatory, ParameterSetName = 'Certificate')]
    [ValidatePattern('\A[0-9a-fA-F]{40}\z')]
    [string]$Thumbprint,

    [Parameter(ParameterSetName = 'Certificate')]
    [ValidateSet('CurrentUser', 'LocalMachine')]
    [string]$Store = 'CurrentUser',

    [ValidateSet('ADN', 'SEFIN', 'NFe', 'CTe', 'CampoGrande')]
    [string[]]$Service = @('ADN'),

    [Parameter(Mandatory, ParameterSetName = 'Public')]
    [switch]$Public
)

$ErrorActionPreference = 'Stop'
$targets = @{
    ADN = 'https://adn.producaorestrita.nfse.gov.br/contribuintes/docs/index.html'
    SEFIN = 'https://sefin.producaorestrita.nfse.gov.br/API/SefinNacional/docs/index'
    NFe = 'https://hom1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx?WSDL'
    CTe = 'https://hom1.cte.fazenda.gov.br/CTeDistribuicaoDFe/CTeDistribuicaoDFe.asmx?WSDL'
    CampoGrande = 'https://nfse2-cgr.dsfweb.com.br/notafiscal/paginas/login/login.jsf'
}

if (-not $Public -and ($Service | Where-Object { $_ -ne 'CampoGrande' })) {
    $certificate = Get-Item -LiteralPath "Cert:\$Store\My\$Thumbprint" -ErrorAction SilentlyContinue
    if (-not $certificate -or -not $certificate.HasPrivateKey) {
        throw 'O certificado selecionado não foi encontrado neste repositório com uma chave privada associada.'
    }

    $now = Get-Date
    $clientAuth = $certificate.Extensions | Where-Object { $_.Oid.Value -eq '2.5.29.37' }
    if ($certificate.NotBefore -gt $now -or $certificate.NotAfter -le $now -or
        $clientAuth.EnhancedKeyUsages.Value -notcontains '1.3.6.1.5.5.7.3.2') {
        throw 'O certificado precisa estar válido e habilitado para autenticação de cliente.'
    }

    if ($certificate.PublicKey.Oid.Value -eq '1.2.840.113549.1.1.1') {
        try {
            $key = [System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($certificate)
        } catch {
            $cause = $_.Exception.GetBaseException()
            throw ('A conta atual não conseguiu abrir a chave privada RSA (0x{0:X8}).' -f $cause.HResult)
        }
        if (-not $key) { throw 'A chave privada RSA não está acessível para a conta atual.' }
        $key.Dispose()
    }
}

foreach ($name in $Service) {
    $certificateArguments = @()
    if (-not $Public -and $name -ne 'CampoGrande') {
        $certificateArguments = @('--cert', "$Store\MY\$Thumbprint")
    }
    $http = & curl.exe --disable --silent --show-error --connect-timeout 8 --max-time 20 @certificateArguments --output NUL --write-out '%{http_code}' $targets[$name]
    $curlExit = $LASTEXITCODE
    [pscustomobject]@{
        Service = $name
        CertificateConfigured = ($certificateArguments.Count -gt 0)
        HttpStatus = if ($curlExit -eq 0) { [int]$http } else { $null }
        CurlExit = $curlExit
    }
}
