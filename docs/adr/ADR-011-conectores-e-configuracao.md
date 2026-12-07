# ADR-011 — Conectores, modos de integração e localização de configuração e segredos

**Status:** Aceita
**Data:** 07/12/2026

## Contexto

As fontes previstas são SIEG, ADN, SEFIN, SEFAZ, municípios e Domínio, além do relatório nacional
importado como arquivo. Nenhum contrato foi validado com credenciais. Para cada empresa haverá
certificados e autorizações próprios. É preciso saber onde fica cada tipo de configuração e como
evitar que dados simulados se passem por reais.

## Decisão

### 1. Modos de integração

Cada conector opera em exatamente um modo, declarado por configuração:

| Modo | Significado | Pode chamar a rede externa? |
|---|---|---|
| `fake` | Adaptador simulado com fixtures sintéticas | Não |
| `sandbox` | Ambiente oficial de testes (ex.: ADN produção restrita, SEFAZ homologação) | Sim, só ambiente de testes |
| `production` | Ambiente real | Sim, somente se o contrato tiver status "autenticado e testado" |

Além do modo, existem chaves independentes de leitura e escrita (`*_READ_ENABLED`,
`*_WRITE_ENABLED`) e as travas globais `FA_EXTERNAL_CALLS_ENABLED` e `FA_EXTERNAL_WRITES_ENABLED`.
A escrita só ocorre com todas as chaves aplicáveis ligadas e aprovação humana registrada.

O status do contrato segue os quatro níveis do `CLAUDE.md` (simulada, documentada, autenticada e
testada, autorizada para produção) e é registrado em `contracts/external/`. A aplicação **falha na
inicialização** se:

- `FA_ENVIRONMENT=production` e algum conector ativo estiver em `fake` (proibido fallback silencioso);
- um conector estiver em `sandbox` ou `production` sem URL base preenchida;
- `FA_DEMO_MODE=true` e algum conector estiver em `production`.

### 2. Onde fica cada configuração

| Tipo | Local | Exemplo |
|---|---|---|
| Configuração do ambiente, sem segredo | `.env` local (não versionado), a partir do `.env.example` | modo, URLs base confirmadas, timeouts, limites |
| Segredos de serviço (API keys, OAuth client secret) | OpenBao, referenciados por caminho | `SIEG_SECRET_REF` |
| Certificados A1 e senhas, por empresa | OpenBao; o banco guarda apenas `secret_ref`, validade e titular | tabela `authorizations` |
| Configuração por empresa ou município | PostgreSQL, pela tela de Integrações | município, provedor, código IBGE |
| Senhas da infraestrutura local de desenvolvimento | `.env` local, geradas por script de bootstrap | senha do PostgreSQL de dev |

Nunca há segredo de fornecedor ou certificado no `.env`, no Git, em fixtures, em logs, em mensagens
de fila ou no chat. Até o OpenBao estar operacional (Fase 03), as credenciais obtidas ficam no
gerenciador de senhas do escritório, fora da pasta do projeto.

### 3. URLs base

As variáveis de URL base ficam **vazias** no `.env.example`. Só são preenchidas com um endereço
confirmado na documentação oficial vigente e registrado em `contracts/external/<fonte>/`. Conector
`sandbox`/`production` com URL vazia não inicia.

## Consequências

- O `.env.example` é versionado; o `.env` é ignorado pelo Git.
- A configuração por empresa (130+) não cabe em variáveis de ambiente: é dado de negócio no banco,
  com isolamento por tenant e empresa.
- Testes de contrato usam WireMock com fixtures versionadas; nunca chamam endpoints reais.
