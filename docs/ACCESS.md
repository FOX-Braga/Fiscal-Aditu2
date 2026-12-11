# Login e administração de CNPJs

O modo autenticado abre em `http://127.0.0.1:5174/`. As telas são estas:

- **Painel** (página inicial): mostra a visão geral da carteira. Tem pesquisa de empresas por nome ou CNPJ, indicadores e avisos. Os avisos cobrem notas que faltam no SIEG, notas para auditar, auditorias inconclusivas, com falha ou em execução, empresas nunca auditadas e, para administradores, o cofre e a validade dos certificados. O Painel também lista as últimas auditorias e, para administradores, os usuários e quantas empresas cada um enxerga.
- **Auditorias**: traz o gráfico da carteira e a última auditoria de cada empresa, com pesquisa e filtros (com pendências, sem resultado final, tudo confere, nunca auditadas).
- **Empresas**: lista os cartões das empresas com pesquisa. Cada cartão abre a empresa para auditar.
- **Usuários e acessos** (somente administradores): permite cadastrar logins locais e CNPJs e conceder ou revogar o acesso por empresa, com pesquisa.
- **Integrações**: concentra os certificados do escritório.
- **Automações** (somente administradores): a carteira inteira é auditada de tempos em tempos, por exemplo a cada 7 dias, no horário escolhido. Também é possível disparar uma rodada na hora. O Painel do administrador mostra as empresas da última rodada com notas que não batem. Veja o ADR-015.

Os dados do Painel vêm de `GET /api/v1/access/overview`, uma única chamada com a última execução de cada empresa autorizada e as execuções mais recentes. Antes, o painel fazia uma chamada por empresa. A navegação vira menu lateral recolhível abaixo de 1024 px. As contas já existentes no Keycloak entram pelo link **Entrar com conta do escritório**.

O Fiscal Audit guarda somente o hash PBKDF2 das senhas locais. A autenticação local usa a mesma sessão HTTP do aplicativo, proteção CSRF e limite de tentativas. A remoção de um usuário do Fiscal Audit revoga os vínculos e elimina sua credencial local. A conta do Keycloak, quando existir, é administrada no provedor.

## Ambiente local

1. Gere valores fortes e diferentes para `KEYCLOAK_ADMIN_PASSWORD`, `FA_OIDC_CLIENT_SECRET` e `FA_ACCESS_DB_PASSWORD` no `.env` local. Execute `docker compose --profile identity up -d postgres keycloak`.
2. No PostgreSQL local, crie o banco `fiscal_access` com o papel exclusivo `fa_access` como proprietário e a senha correspondente. A API executa a migração Flyway ao iniciar com o perfil `identity`.
3. Abra `http://127.0.0.1:8180/admin/`. No realm `fiscal-audit`, abra o usuário importado `administrador-fiscal` e defina uma credencial temporária. No primeiro login, ele deverá trocar a senha. O OTP (segundo fator por aplicativo) está desativado por decisão do desenvolvedor em 08/12/2026. Caso escolha outro administrador, defina o ID do usuário em `FA_ACCESS_ADMIN_SUBJECT`. Para operadores, crie as identidades no Keycloak e vincule-as pelo painel.
4. Com o JAR da API já compilado, execute `& .\scripts\powershell\Start-AccessApi.ps1` na raiz do repositório. O script inicia a API em 8083 com o perfil `identity` e lê somente as configurações necessárias do `.env`. O HTTP com cookie sem flag Secure é limitado ao loopback neste script.
5. Em outro terminal, a partir de `apps/web`, execute `npm run dev:identity`. Abra a interface autenticada na porta 5174. O perfil aplica as migrações do banco de acesso na inicialização.

## Auditoria por empresa

Em **Empresas**, abra a empresa e localize **Certificado digital A1**. Um administrador pode enviar ou substituir um `.pfx` ou `.p12` de até 128 KB e informar sua senha. A API verifica a chave privada e a validade, guarda o arquivo e a senha no KV v2 do OpenBao e exibe somente o titular, a validade e a impressão digital. O worker carrega o A1 em memória para autenticar a consulta ao ADN em Windows ou Linux.

Configure um token dedicado em `FA_BAO_CERT_TOKEN` com a seguinte política do OpenBao:

```hcl
path "kv/data/fiscal-audit/certificates/*" {
  capabilities = ["create", "read", "update"]
}
```

Para habilitar as auditorias, empacote a API e o worker. No Windows, inicie a API com `Start-AccessApi.ps1 -EnableAudits -EnableCertificateUploads`. O terminal pede o token do cofre de certificados e o token de leitura da credencial SIEG. O modo local anterior, com thumbprint do Windows, continua disponível com `-EnableAudits`.

Na VPS, configure `FA_ACCESS_AUDIT_WORKER_JAR` com o caminho absoluto do JAR do worker, `FA_BAO_TOKEN` com leitura de `kv/data/SIEG`, `FA_BAO_CERT_TOKEN` com a política de certificados e `OPENBAO_ADDR` com o endereço do cofre. Use HTTPS para o painel e para o OpenBao quando a conexão ao cofre sair do loopback. Injete os tokens no ambiente do serviço e mantenha o OpenBao persistente. O worker recebe o CNPJ do cadastro e a competência, consulta ADN e SIEG em modo somente leitura e salva o relatório no diretório `FA_ACCESS_AUDIT_REPORTS` ou em `FiscalAudit/execucoes` no perfil do usuário do serviço.

O Keycloak de desenvolvimento importa o realm apenas na primeira inicialização. Se mudar o segredo do cliente depois da importação, ajuste o segredo no console ou sincronize o valor local.

## Tela de login própria

A tela de login usa o tema `fiscal-audit` (`infra/keycloak/themes/fiscal-audit`), com as cores, a tipografia IBM Plex Sans e a marca do painel. O Keycloak continua validando as senhas, aplicando o bloqueio por tentativas e emitindo a sessão OIDC. O tema muda só a apresentação e os textos em português. O Compose monta a pasta no contêiner, e o realm define `loginTheme=fiscal-audit`, idioma `pt-BR` e login por e-mail. Em `start-dev`, o Keycloak não guarda o tema em cache. Depois de alterar CSS ou textos, basta recarregar a página. Os tokens de cor do `fiscal-audit.css` precisam ficar iguais aos de `apps/web/src/styles/index.css`.

## Implantação

Use realm e banco dedicados por escritório, Keycloak em modo de produção, MFA conforme política do escritório e HTTPS. Gere o build com `npm run build:identity` e roteie `/api/v1/access`, `/oauth2/authorization/keycloak` e `/login/oauth2/code/keycloak` para a API pelo mesmo domínio. Cadastre no Keycloak as URIs exatas de callback e pós-logout desse domínio, mantendo PKCE S256. Preserve o cookie seguro padrão.

## Testes

- `IdentitySecurityTest`: 13 testes com MockMvc, o perfil `identity` e um registro OIDC fictício (`idp.test`), sem acessar o Keycloak. Os testes verificam:
  - resposta 401 sem sessão;
  - redirecionamento ao provedor com PKCE S256, `state` e escopo `openid`;
  - token CSRF entregue na sessão;
  - usuário não cadastrado tratado como inativo;
  - `sub` que não é UUID rejeitado;
  - operador limitado às empresas vinculadas;
  - operações de administrador negadas ao operador;
  - POST sem CSRF negado;
  - CNPJ normalizado e validado;
  - administrador impedido de remover a si mesmo;
  - rotas não mapeadas negadas;
  - sondas de saúde abertas.
- `AccessStorePostgresTest`: executa a migração e o repositório contra um PostgreSQL real somente quando `FA_ACCESS_TEST_DB_URL`, `FA_ACCESS_TEST_DB_USER` e `FA_ACCESS_TEST_DB_PASSWORD` estão definidos. Use um banco descartável, nunca `fiscal_access`.
- `apps/web/src/pages/Access.test.tsx`: testes do painel de acesso, com o backend simulado por `fetch`. Os testes verificam:
  - mensagem de falha de login;
  - mensagem para usuário inativo;
  - logout por POST com `_csrf`;
  - envio do cabeçalho `X-CSRF-TOKEN`;
  - exibição de erro retornado pela API.
- O login interativo completo (senha temporária e troca de senha no Keycloak) é um passo manual do administrador e não é automatizado.
- Testes de segurança (SQL injection, XSS, CSRF, IDOR, escalonamento de privilégio, força bruta, fixação de sessão, vazamento em log), verificação ao vivo e coleção do Postman: veja [tests/security/README.md](../tests/security/README.md).
