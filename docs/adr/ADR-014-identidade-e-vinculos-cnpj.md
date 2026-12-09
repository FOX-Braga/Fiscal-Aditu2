# ADR-014 — Identidade e acesso por CNPJ

**Status:** Aceita  
**Data:** 08/12/2026

O Keycloak autentica por OIDC Authorization Code com PKCE. O backend guarda a sessão e aplica CSRF. O identificador do usuário é o `sub` emitido pelo realm configurado. Para esta etapa, cada implantação atende a um escritório com realm e banco próprios. O administrador inicial é definido pelo identificador imutável da identidade.

O PostgreSQL mantém pessoas, empresas e vínculos em tabelas próprias. É permitido vincular vários CNPJs a um usuário e conceder a mesma empresa a mais de um operador. A remoção de um usuário no Fiscal Audit revoga o acesso ao aplicativo e apaga seus vínculos. Os CNPJs continuam cadastrados. O Keycloak mantém a identidade externa sob administração própria.

Todas as operações revalidam o cadastro do usuário. O filtro de CNPJs é aplicado no banco, e as operações administrativas exigem o administrador do escritório. O modo autenticado tem uma interface própria e não monta as telas de demonstração nem o adaptador local do SIEG. Futuras rotas fiscais devem aplicar a mesma autorização por empresa antes de ler ou escrever dados.

## Atualização em 08/12/2026: login sem OTP e tela própria

- **Segundo fator:** a pedido do desenvolvedor, o realm local não exige mais OTP (`CONFIGURE_TOTP` foi retirado das ações obrigatórias). A autenticação usa senha, com o bloqueio por força bruta do Keycloak ativo. Risco aceito: o roubo de uma senha basta para acessar dados fiscais das empresas vinculadas. Antes da produção, o escritório precisa decidir se reativa o segundo fator, como prevê a seção 15 do `CLAUDE.md` ("MFA quando configurado").
- **Tela de login:** um tema próprio do Keycloak (`infra/keycloak/themes/fiscal-audit`) substitui a página padrão. O tema foi escolhido em vez de um formulário dentro do React, que exigiria o fluxo *password grant* (desaconselhado no OAuth 2.1) ou guardar senhas na própria API. Com o tema, as credenciais continuam só no Keycloak, e o fluxo Authorization Code com PKCE não muda.
