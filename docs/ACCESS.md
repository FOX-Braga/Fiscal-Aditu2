# Login e administração de CNPJs

O painel autenticado local funciona em `http://127.0.0.1:5174/acesso`, separado da demonstração. O Keycloak controla as credenciais. No Fiscal Audit, o administrador cadastra o CNPJ, adiciona o usuário pelo ID do Keycloak e concede ou revoga acesso empresa por empresa. A remoção apaga o cadastro e os vínculos no Fiscal Audit. O administrador de identidades pode desativar também a conta no Keycloak, quando aplicável.

## Ambiente local

1. Gere valores fortes e diferentes para `KEYCLOAK_ADMIN_PASSWORD`, `FA_OIDC_CLIENT_SECRET` e `FA_ACCESS_DB_PASSWORD` no `.env` local. Execute `docker compose --profile identity up -d postgres keycloak`.
2. No PostgreSQL local, crie o banco `fiscal_access` com o papel exclusivo `fa_access` como proprietário e a senha correspondente. A API executa a migração Flyway ao iniciar com o perfil `identity`.
3. Abra `http://127.0.0.1:8180/admin/`. No realm `fiscal-audit`, abra o usuário importado `administrador-fiscal` e defina uma credencial temporária. No primeiro login, ele deverá trocar a senha. O OTP (segundo fator por aplicativo) está desativado por decisão do desenvolvedor em 08/12/2026. Caso escolha outro administrador, defina o ID do usuário em `FA_ACCESS_ADMIN_SUBJECT`. Para operadores, crie as identidades no Keycloak e vincule-as pelo painel.
4. Com o JAR da API já compilado, execute `& .\scripts\powershell\Start-AccessApi.ps1` na raiz do repositório. O script inicia a API em 8083 com o perfil `identity` e lê somente as configurações necessárias do `.env`. O HTTP com cookie sem flag Secure é limitado ao loopback neste script.
5. Em outro terminal, a partir de `apps/web`, execute `npm run dev:identity`. Abra a interface autenticada na porta 5174.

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
