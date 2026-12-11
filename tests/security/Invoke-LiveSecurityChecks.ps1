#Requires -Version 5.1
<#
.SYNOPSIS
    Testes de segurança ao vivo contra o Fiscal Audit LOCAL (API em 127.0.0.1:8083 e painel em 127.0.0.1:5174).

.DESCRIPTION
    Executa somente ataques sem login, contra endereços de loopback. Nada é gravado no banco.
    - Acesso anônimo e cookie de sessão forjado nas rotas da API.
    - CSRF: escrita sem token.
    - SQL injection e força bruta no login local (usuário inexistente; nenhuma conta é bloqueada).
    - Cabeçalhos de segurança e atributos do cookie de sessão.
    - Actuator e método TRACE.
    - CORS com origem de atacante.
    - Vazamento de arquivos (.env) pelo servidor de desenvolvimento do painel.
    - Portas internas (PostgreSQL, OpenBao, Keycloak) presas ao loopback.

    O conteúdo de arquivos sensíveis nunca é impresso: o script mostra só o código HTTP e se a
    resposta parece conter segredos.

    Efeito colateral: a força bruta consome o limite de 10 tentativas por minuto do endereço
    127.0.0.1. Durante 1 minuto após o teste, o login local por esse endereço responde "limite".

.EXAMPLE
    .\tests\security\Invoke-LiveSecurityChecks.ps1
.EXAMPLE
    .\tests\security\Invoke-LiveSecurityChecks.ps1 -SkipBruteForce
#>
[CmdletBinding()]
param(
    [string]$Api = 'http://127.0.0.1:8083',
    [string]$Web = 'http://127.0.0.1:5174',
    [switch]$SkipBruteForce
)

$ErrorActionPreference = 'Stop'
foreach ($target in @($Api, $Web)) {
    $uri = [Uri]$target
    if ($uri.Host -notin @('127.0.0.1', 'localhost', '[::1]')) {
        throw "Este script só ataca endereços locais. Recusado: $target"
    }
}

Add-Type -AssemblyName System.Net.Http
$handler = New-Object System.Net.Http.HttpClientHandler
$handler.AllowAutoRedirect = $false
$handler.UseCookies = $false
$client = New-Object System.Net.Http.HttpClient($handler)
$client.Timeout = [TimeSpan]::FromSeconds(120)  # máquina com pouca memória: a API pode estar paginada em disco

$results = New-Object System.Collections.Generic.List[object]

function Send-Request {
    param([string]$Method, [string]$Url, [hashtable]$Headers = @{}, [string]$Form, [string]$Json)
    $request = New-Object System.Net.Http.HttpRequestMessage([System.Net.Http.HttpMethod]::new($Method), $Url)
    foreach ($name in $Headers.Keys) { [void]$request.Headers.TryAddWithoutValidation($name, $Headers[$name]) }
    if ($Form) { $request.Content = New-Object System.Net.Http.StringContent($Form, [Text.Encoding]::UTF8, 'application/x-www-form-urlencoded') }
    if ($Json) { $request.Content = New-Object System.Net.Http.StringContent($Json, [Text.Encoding]::UTF8, 'application/json') }
    try {
        $response = $client.SendAsync($request).GetAwaiter().GetResult()
        $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
    } catch {
        # Conexão recusada, encerrada ou tempo esgotado: registrado como status 0, sem interromper os demais testes.
        $reason = if ($_.Exception.InnerException) { $_.Exception.InnerException.Message } else { $_.Exception.Message }
        return [pscustomobject]@{ Status = 0; Headers = @{}; Body = ''; Error = $reason }
    }
    $all = @{}
    foreach ($h in $response.Headers) { $all[$h.Key] = ($h.Value -join ', ') }
    foreach ($h in $response.Content.Headers) { $all[$h.Key] = ($h.Value -join ', ') }
    [pscustomobject]@{ Status = [int]$response.StatusCode; Headers = $all; Body = $body; Error = $null }
}

function Add-Check {
    param([string]$Area, [string]$Check, [string]$Expected, [string]$Got, [bool]$Pass)
    $results.Add([pscustomobject]@{ Area = $Area; Teste = $Check; Esperado = $Expected; Obtido = $Got; Resultado = $(if ($Pass) { 'OK' } else { 'FALHOU' }) })
}

function Get-LoginForm {
    $form = Send-Request GET "$Api/api/v1/access/login"
    $cookie = ($form.Headers['Set-Cookie'] -split ',\s*(?=[A-Za-z_]+=)' | Where-Object { $_ -like 'FA_SESSION=*' } | Select-Object -First 1)
    $token = ([regex]::Match($form.Body, '"csrfToken":"([^"]+)"')).Groups[1].Value
    [pscustomobject]@{ Cookie = ($cookie -split ';')[0]; Token = $token; Raw = $form }
}

Write-Host "Fiscal Audit — testes de segurança ao vivo ($Api, $Web)" -ForegroundColor Cyan

# --- Disponibilidade -------------------------------------------------------------------------
$health = Send-Request GET "$Api/actuator/health"
Add-Check 'Base' 'API responde a sonda de saúde' '200 UP' "$($health.Status)" ($health.Status -eq 200 -and $health.Body -match '"UP"')
if ($health.Status -ne 200) { $results | Format-Table -AutoSize; throw 'API fora do ar: inicie-a antes dos testes.' }

# --- Acesso anônimo e sessão forjada -------------------------------------------------------
$routes = @('/api/v1/access/session', '/api/v1/access/companies', '/api/v1/access/overview', '/api/v1/access/admin',
            '/api/v1/access/admin/automation', '/api/v1/access/admin/certificates',
            '/api/v1/access/companies/65443e9b-1de7-44f9-9e3f-64af5d60edd1/audits')
foreach ($route in $routes) {
    $r = Send-Request GET "$Api$route"
    Add-Check 'Acesso' "GET $route sem login" '401' "$($r.Status)" ($r.Status -eq 401)
}
$forged = Send-Request GET "$Api/api/v1/access/admin" @{ Cookie = 'FA_SESSION=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA' }
Add-Check 'Acesso' 'Cookie de sessão inventado' '401' "$($forged.Status)" ($forged.Status -eq 401)
$headers = Send-Request GET "$Api/api/v1/access/admin" @{ 'X-User-Id' = '5db0ef08-597a-4063-9a58-1c4dc44b023c'; 'X-Forwarded-User' = 'admin'; 'X-Original-URL' = '/actuator/health'; Authorization = 'Bearer eyJhbGciOiJub25lIn0.eyJzdWIiOiJhZG1pbiJ9.' }
Add-Check 'Acesso' 'Cabeçalhos forjados (X-User-Id, X-Original-URL, JWT alg=none)' '401' "$($headers.Status)" ($headers.Status -eq 401)
$outside = Send-Request GET "$Api/api/v1/companies"
Add-Check 'Acesso' 'Rota fora do módulo de acesso' '401 ou 403' "$($outside.Status)" ($outside.Status -in 401, 403)

# --- CSRF ----------------------------------------------------------------------------------
$csrf = Send-Request POST "$Api/api/v1/access/admin/companies" -Json '{"cnpj":"11222333000181","name":"CSRF"}'
Add-Check 'CSRF' 'POST administrativo sem token CSRF' '401 ou 403' "$($csrf.Status)" ($csrf.Status -in 401, 403)
$noToken = Send-Request POST "$Api/api/v1/access/login" -Form 'username=x&password=y'
Add-Check 'CSRF' 'Login sem token CSRF' '401 ou 403' "$($noToken.Status)" ($noToken.Status -in 401, 403)

# --- Cookie e cabeçalhos ---------------------------------------------------------------------
$login = Get-LoginForm
$setCookie = $login.Raw.Headers['Set-Cookie']
Add-Check 'Sessão' 'Cookie de sessão com HttpOnly' 'HttpOnly' $(if ($setCookie -match 'HttpOnly') { 'HttpOnly' } else { 'ausente' }) ($setCookie -match 'HttpOnly')
Add-Check 'Sessão' 'Cookie de sessão com SameSite' 'SameSite=Lax/Strict' $(if ($setCookie -match 'SameSite=(\w+)') { "SameSite=$($Matches[1])" } else { 'ausente' }) ($setCookie -match 'SameSite=(Lax|Strict)')
$h = $login.Raw.Headers
Add-Check 'Cabeçalhos' 'X-Content-Type-Options' 'nosniff' "$($h['X-Content-Type-Options'])" ($h['X-Content-Type-Options'] -eq 'nosniff')
Add-Check 'Cabeçalhos' 'X-Frame-Options (clickjacking)' 'DENY' "$($h['X-Frame-Options'])" ($h['X-Frame-Options'] -eq 'DENY')
Add-Check 'Cabeçalhos' 'Cache-Control' 'no-store' "$($h['Cache-Control'])" ($h['Cache-Control'] -match 'no-store')
Add-Check 'Cabeçalhos' 'Versão do servidor oculta' 'sem Server/X-Powered-By' "$($h['Server'])$($h['X-Powered-By'])" (-not $h['X-Powered-By'] -and $h['Server'] -notmatch '\d')

# --- SQL injection e força bruta no login ----------------------------------------------------
if (-not $SkipBruteForce) {
    # Uma execução anterior pode ter consumido o limite deste minuto: espera a janela recomeçar.
    $probe = Send-Request POST "$Api/api/v1/access/login" @{ Cookie = $login.Cookie } -Form ('username=sonda-janela&password=x&_csrf=' + [Uri]::EscapeDataString($login.Token))
    if ("$($probe.Headers['Location'])" -match 'login=limite') {
        Write-Host 'Limite de login ainda ativo de uma execução anterior: aguardando 65 s pela nova janela...' -ForegroundColor Yellow
        Start-Sleep -Seconds 65
        $login = Get-LoginForm
    }
    $payloads = @("' OR '1'='1", "' OR 1=1--", "admin'--", "'; DROP TABLE fiscal_access.company; --",
                  "' UNION SELECT user_id, username, password_hash FROM fiscal_access.local_credential--",
                  "1; SELECT pg_sleep(5)--", "teste-forca-bruta-inexistente", "teste-forca-bruta-inexistente",
                  "teste-forca-bruta-inexistente", "teste-forca-bruta-inexistente", "teste-forca-bruta-inexistente",
                  "teste-forca-bruta-inexistente")
    $outcomes = @()
    $i = 0
    foreach ($payload in $payloads) {
        $i++
        $form = 'username=' + [Uri]::EscapeDataString($payload) + '&password=' + [Uri]::EscapeDataString("$payload-$i") + '&_csrf=' + [Uri]::EscapeDataString($login.Token)
        $watch = [Diagnostics.Stopwatch]::StartNew()
        $r = Send-Request POST "$Api/api/v1/access/login" @{ Cookie = $login.Cookie } -Form $form
        $watch.Stop()
        $location = "$($r.Headers['Location'])"
        $outcomes += [pscustomobject]@{ N = $i; Payload = $payload; Status = $r.Status; Location = $location; Ms = $watch.ElapsedMilliseconds; RetryAfter = $r.Headers['Retry-After'] }
    }
    $sqli = $outcomes | Where-Object { $_.N -le 6 }
    foreach ($o in $sqli) {
        $ok = $o.Status -eq 302 -and ($o.Location -match 'login=erro$') -and $o.Ms -lt 5000
        Add-Check 'SQL injection' "Login com $($o.Payload)" '302 ?login=erro, sem atraso' "$($o.Status) $($o.Location -replace '^.*\?', '?') $($o.Ms) ms" $ok
    }
    $firstBlock = ($outcomes | Where-Object { $_.Location -match 'login=limite' } | Select-Object -First 1)
    $okBlock = $null -ne $firstBlock -and $firstBlock.N -le 11 -and $firstBlock.RetryAfter -eq '60'
    $got = if ($firstBlock) { "bloqueada na tentativa $($firstBlock.N), Retry-After $($firstBlock.RetryAfter)" } else { 'nunca bloqueada' }
    Add-Check 'Força bruta' 'Tentativas seguidas do mesmo endereço' 'bloqueio até a 11ª' $got $okBlock
    $after = $outcomes | Where-Object { $firstBlock -and $_.N -gt $firstBlock.N }
    Add-Check 'Força bruta' 'Tentativas após o bloqueio continuam bloqueadas' 'todas ?login=limite' ("{0} de {1}" -f @($after | Where-Object { $_.Location -match 'limite' }).Count, @($after).Count) (@($after | Where-Object { $_.Location -notmatch 'limite' }).Count -eq 0)
    $unknown = $outcomes | Where-Object { $_.Payload -eq 'teste-forca-bruta-inexistente' -and $_.Location -match 'erro' } | Select-Object -First 1
    if ($unknown) { Add-Check 'Força bruta' 'Usuário inexistente responde igual a senha errada' '?login=erro' ($unknown.Location -replace '^.*\?', '?') ($unknown.Location -match '\?login=erro$') }
}

# --- Actuator e métodos ----------------------------------------------------------------------
foreach ($route in @('/actuator', '/actuator/env', '/actuator/heapdump', '/actuator/configprops', '/actuator/beans', '/actuator/mappings', '/actuator/loggers')) {
    $r = Send-Request GET "$Api$route"
    Add-Check 'Actuator' "GET $route" 'nunca 200' "$($r.Status)" ($r.Status -ne 200 -and $r.Status -ne 0)
}
$trace = Send-Request TRACE "$Api/api/v1/access/session"
Add-Check 'Métodos' 'TRACE' '4xx' "$($trace.Status)" ($trace.Status -ge 400 -and $trace.Status -lt 500)

# --- CORS ------------------------------------------------------------------------------------
$cors = Send-Request OPTIONS "$Api/api/v1/access/session" @{ Origin = 'https://atacante.example'; 'Access-Control-Request-Method' = 'GET' }
Add-Check 'CORS' 'Pré-voo de origem estranha' 'sem Access-Control-Allow-Origin' "$($cors.Headers['Access-Control-Allow-Origin'])" (-not $cors.Headers['Access-Control-Allow-Origin'])
$corsWeb = Send-Request GET "$Web/api/v1/access/session" @{ Origin = 'https://atacante.example' }
Add-Check 'CORS' 'Painel (proxy) com origem estranha' 'resposta sem Access-Control-Allow-Origin' "$($corsWeb.Status) $($corsWeb.Headers['Access-Control-Allow-Origin'])" ($corsWeb.Status -ne 0 -and -not $corsWeb.Headers['Access-Control-Allow-Origin'])

# --- Servidor de desenvolvimento do painel ----------------------------------------------------
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path -replace '\\', '/'
$leaks = @('/.env', '/.env?raw', '/.env?import&raw', "/@fs/$root/.env", "/@fs/$root/.env?raw", "/@fs/$root/.env?import&raw??",
           '/@fs/C:/Windows/win.ini', '/..%2f..%2f.env', '/%2e%2e/%2e%2e/.env', '/@id/../../.env', '/node_modules/../../../.env')
foreach ($path in $leaks) {
    $r = Send-Request GET ($Web + $path)
    # 200 só é aceitável quando é a página do painel (fallback da SPA); qualquer outro corpo é tratado como vazamento.
    $isPanel = $r.Body.TrimStart() -match '^<!doctype html'
    $secret = $r.Body -match '(?im)^\s*[A-Z0-9_]*(PASSWORD|SECRET|TOKEN)[A-Z0-9_]*\s*=' -or $r.Body -match '\[fonts\]|for 16-bit app support' -or ($r.Status -eq 200 -and -not $isPanel)
    $label = if ($r.Status -eq 0) { "sem resposta: $($r.Error)" } elseif ($secret) { "$($r.Status) COM CONTEÚDO SENSÍVEL" } elseif ($r.Status -eq 200) { '200 página do painel' } else { "$($r.Status) bloqueado" }
    Add-Check 'Painel (Vite)' "GET $($path -replace [regex]::Escape($root), '<raiz>')" 'resposta sem conteúdo sensível' $label ($r.Status -ne 0 -and -not $secret)
}

# --- Portas internas -----------------------------------------------------------------------
foreach ($port in 55432, 8200, 8180, 8083, 5174) {
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue)
    $exposed = @($listeners | Where-Object { $_.LocalAddress -notin '127.0.0.1', '::1' })
    $where = if ($listeners.Count -eq 0) { 'fechada' } else { ($listeners.LocalAddress | Sort-Object -Unique) -join ', ' }
    Add-Check 'Rede' "Porta $port" 'aberta só em 127.0.0.1' $where ($listeners.Count -gt 0 -and $exposed.Count -eq 0)
}

$client.Dispose()
$results | Format-Table -AutoSize -Wrap
$failed = @($results | Where-Object { $_.Resultado -eq 'FALHOU' }).Count
Write-Host ("{0} verificações, {1} OK, {2} com falha." -f $results.Count, ($results.Count - $failed), $failed) -ForegroundColor $(if ($failed) { 'Red' } else { 'Green' })
if ($failed) { exit 1 }
