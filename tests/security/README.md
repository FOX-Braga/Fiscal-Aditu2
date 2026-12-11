# Testes de segurança do Fiscal Audit

Os testes atacam apenas a aplicação **local** e usam dados fictícios. Estão em quatro camadas:

| Camada | Onde | O que prova | Precisa da API no ar? |
| --- | --- | --- | --- |
| Unitários e de integração (Java) | `apps/api/src/test/java/com/fiscalaudit/api/access/` | Regras de acesso, CSRF, IDOR, SQL injection, XSS, força bruta e log sem senha, exercitados contra o Spring Security real | Não |
| Painel (Vitest) | `apps/web/src/pages/Access.security.test.tsx` | Nome com `<script>` e similares aparece como texto, nunca vira HTML | Não |
| Ao vivo (PowerShell) | `tests/security/Invoke-LiveSecurityChecks.ps1` | A API e o painel **em execução** resistem aos ataques sem login | Sim |
| Postman | `tests/security/postman/` | Os mesmos ataques, com login de administrador e operador, pela sua própria ferramenta | Sim |

## 1. Testes Java

Execute a partir da raiz do repositório, no PowerShell:

```powershell
$env:JAVA_TOOL_OPTIONS = '-Xss512k -XX:+UseSerialGC -Xmx384m'
.\mvnw.cmd -pl apps/api -am test "-Dtest=SecurityAttackSurfaceTest,LocalLoginThrottleTest,LoginRealServerTest,IdentitySecurityTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

A configuração de memória é necessária neste computador de 4 GB. Para rodar a suíte inteira da API, troque `test "-Dtest=..."` por `verify`. Pare a API antes, porque o `verify` regrava o JAR que ela está usando.

| Classe | Testes | Ataques cobertos |
| --- | --- | --- |
| `SecurityAttackSurfaceTest` | 164 | Para 14 rotas de administrador: anônimo, usuário sem cadastro, operador e operador com papéis, claims e cabeçalhos forjados (`ROLE_ADMIN`, `realm_access`, `X-User-Id`, `X-Original-URL`, `?administrator=true`). Escrita sem CSRF ou com token falso. IDOR nas 6 rotas de empresa. Mass assignment. 8 cargas de SQL injection no login, nome, CNPJ, usuário, mês, papel e ID. 5 cargas de XSS, armazenado e refletido. Path traversal no certificado e no ID. Override de método e TRACE. Respostas iguais para usuário inexistente e senha errada. Redirecionamento aberto. Logout. Força bruta. Senha e carga do atacante ausentes do log. Campos gigantes, JSON quebrado e cabeçalhos de segurança. |
| `LocalLoginThrottleTest` | 6 | A 11ª tentativa do mesmo IP é bloqueada com `Retry-After: 60`. O bloqueio de um IP não afeta outro. O limite global é de 80 por minuto. Só o POST de login conta. O caminho do servlet vazio não desliga o limite. |
| `LoginRealServerTest` | 2 | Em Tomcat real: um cookie plantado antes do login não vale depois dele (fixação de sessão), e a força bruta é bloqueada pelo servidor. |
| `IdentitySecurityTest` | 18 | Fluxo OIDC, PKCE, CSRF, operador limitado às suas empresas. |

Os 4 testes "ignorados" do `SecurityAttackSurfaceTest` são esperados. O teste de CSRF não se aplica a rotas GET.

## 2. Testes do painel (XSS)

```powershell
cd apps\web
npx vitest run src/pages/Access.security.test.tsx
```

São 21 testes. Cinco cargas (`<script>`, `<img onerror>`, `<svg onload>`, `<iframe src=javascript:>`, `<a href=javascript:>`) são colocadas em quatro lugares: no nome da empresa (lista e dashboard), no nome do usuário (saudação e gestão de usuários) e no parâmetro `?login=` da URL. Os testes verificam que nenhum elemento é criado e que nenhum script executa. Também confirmam que o token CSRF nunca vai para a URL.

## 3. Verificação ao vivo (sem login)

Com a API (8083) e o painel (5174) rodando:

```powershell
.\tests\security\Invoke-LiveSecurityChecks.ps1
```

O script faz 54 verificações:
- rotas sem login, cookie inventado, cabeçalhos forjados e JWT `alg=none`;
- CSRF;
- atributos do cookie de sessão e cabeçalhos de segurança;
- 6 cargas de SQL injection no login, incluindo `pg_sleep` para detectar injeção cega por tempo;
- força bruta;
- Actuator, TRACE e CORS;
- 11 tentativas de ler `.env` e `win.ini` pelo servidor do Vite;
- portas internas presas a 127.0.0.1.

O conteúdo de arquivos sensíveis nunca é impresso. O script recusa qualquer endereço que não seja local. Use `-SkipBruteForce` para não consumir o limite de login.

> Depois da força bruta, o login local deste computador fica bloqueado por 1 minuto. Esse é o comportamento esperado.

## 4. Postman

### Importar

1. No Postman, clique em **Import** e arraste os dois arquivos de `tests/security/postman/`:
   - `FiscalAudit-Seguranca.postman_collection.json` (a coleção, com 58 requisições em 5 pastas);
   - `FiscalAudit-Local.postman_environment.json` (o ambiente).
2. No canto superior direito, selecione o ambiente **Fiscal Audit - local**.

### Preencher o ambiente

Preencha as variáveis só na coluna **Current value**. Esse valor fica no seu computador e não é sincronizado. Não exporte o ambiente preenchido nem o coloque no Git.

| Variável | O que colocar |
| --- | --- |
| `adminUsuario` / `adminSenha` | Login local de um administrador de teste |
| `operadorUsuario` / `operadorSenha` | Login local de um operador **sem acesso a todas as empresas**. É assim que o teste de IDOR encontra uma empresa alheia. |
| `adminSessaoNavegador` / `operadorSessaoNavegador` | Opcional. Use quando a pessoa entra só pelo Keycloak: deixe o usuário vazio e cole aqui o valor do cookie `FA_SESSION` (veja abaixo) |

Para pegar o cookie no navegador:
1. Entre no painel (`http://127.0.0.1:5174`) com o usuário desejado.
2. Pressione **F12** e abra **Application** (Chrome/Edge) ou **Armazenamento** (Firefox).
3. Em **Cookies**, escolha `http://127.0.0.1:5174`.
4. Copie o **Value** de `FA_SESSION`.

Com o cookie do navegador, a coleção não faz logout. Assim sua sessão no navegador continua válida, mas os testes de fixação de sessão e de logout dessa pessoa são pulados.

### Rodar

Clique com o botão direito na coleção, escolha **Run collection** e depois **Run**. Rode as pastas nesta ordem, que já é a ordem da coleção:

| Pasta | O que faz |
| --- | --- |
| 00 Pré-condição | Confirma que a API responde |
| 01 Anônimo | 19 ataques sem login: rotas, cookie inventado, cabeçalhos forjados, JWT falso, CSRF, TRACE, CORS e Actuator |
| 02 Administrador | Faz o login. Verifica que o cookie muda, CSRF ausente e forjado, SQL injection no CNPJ, usuário, mês e papel, XSS em nome, senha curta sem eco, JSON quebrado, path traversal e override de método. Faz o logout e verifica que o cookie antigo morre. |
| 03 Operador | Faz o login e tenta virar administrador: rotas de admin, conceder empresa a si mesmo, cabeçalhos e parâmetros forjados, cookie adulterado. Testa IDOR em empresa de outro cliente e XSS refletido. |
| 04 SQL injection e força bruta | 6 cargas de SQL injection no login, depois tentativas com usuário inexistente. A requisição se repete sozinha até o bloqueio, que precisa acontecer até a 11ª tentativa, com `Retry-After: 60`. |

- Rode a pasta 04 por último e espere 1 minuto antes de rodar a coleção de novo.
- Um teste verde significa que **o ataque falhou**, ou seja, a aplicação se defendeu.
- Cada resposta também é verificada contra vazamento de stack trace, SQL ou nome de tabela.
- Com a aplicação correta, nenhuma requisição grava dados: as escritas usam valores inválidos ou rotas que precisam ser negadas.
- Para "trocar valores no navegador" à mão, abra qualquer requisição da pasta 03 e altere o cookie, o ID da empresa, os cabeçalhos ou o corpo. O resultado precisa continuar sendo 401, 403, 404 ou 400.

### Pela linha de comando (opcional)

O Newman é o executor de linha de comando do Postman. **Ele não vem instalado neste projeto.** Se quiser usá-lo:

```powershell
npx newman run tests/security/postman/FiscalAudit-Seguranca.postman_collection.json -e <ambiente-preenchido-fora-do-repositorio>.json
```

## Limitações conhecidas

- **Proxy compartilhando o IP.** O limite de login conta tentativas por endereço IP. Atrás do proxy do Vite ou de um proxy reverso, todos os clientes chegam como 127.0.0.1. Por isso, 10 erros de qualquer pessoa bloqueiam todos por 1 minuto, e o teto global de 80 por minuto permite negação de serviço do login. Em produção, o proxy precisa repassar o IP real (`X-Forwarded-For` de proxy confiável).
- **Sem bloqueio por conta.** A janela é fixa, de 1 minuto. Um atacante ainda consegue cerca de 14.400 tentativas por dia por IP contra a mesma conta. O Keycloak tem proteção própria de força bruta, ligada com valores padrão.
- **Testes autenticados do Postman.** As pastas 00, 01 e 04 foram executadas contra a API local em 11/12/2026, com 82 de 82 asserções aprovadas. As pastas 02 e 03 dependem de credenciais de teste e ainda não foram executadas. Os mesmos ataques autenticados estão cobertos pelos testes Java.
