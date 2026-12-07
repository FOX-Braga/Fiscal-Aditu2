# ADR-010 — Estrutura do monorepositório, módulos e processos

**Status:** Aceita
**Data:** 07/12/2026
**Resolve:** divergência D05 (`docs/reference/README.md`)

## Contexto

O `CLAUDE.md` propõe `modules/` com 15 módulos, `connectors/` na raiz, `workers/fiscal-worker` e
`workers/rpa-worker`. A Implementação Rev. 2.0 propõe um único JAR com perfis (`api`, `worker`,
`scheduler`), conectores como módulo interno e `workers/rpa`. As duas propostas compartilham o
princípio central: monólito modular, código compartilhado e processos separados.

## Decisão

```
fiscal-audit/
├── apps/
│   ├── api/              # executável Spring Boot: REST, autenticação BFF, consultas e comandos
│   └── web/              # React + TypeScript (Vite)
├── workers/
│   ├── fiscal-worker/    # executável Spring Boot sem camada web: perfis worker e scheduler
│   └── rpa-worker/       # Python 3.12 + Playwright, opcional, sem acesso ao banco
├── modules/              # domínio e aplicação (hexagonal), compartilhados pelos executáveis
│   ├── shared-kernel/    # IDs, Money, Clock, erros, Scope; mantido pequeno
│   ├── identity/         # contexto tenant/empresa, RBAC
│   ├── companies/        # escritórios, empresas, estabelecimentos, autorizações
│   ├── certificates/     # metadados e validade de certificados; o material fica no OpenBao
│   ├── integrations/     # cadastro de fontes, modos, saúde e limites por fornecedor
│   ├── ingestion/        # snapshots, cursores, importação de relatórios
│   ├── fiscal-documents/ # documentos, versões, eventos, cofre XML
│   ├── reconciliation/   # motor determinístico de comparação
│   ├── discrepancies/    # ciclo de vida das divergências
│   ├── recovery/         # cascata de recuperação e validação XML
│   ├── delivery/         # aprovação, envio, idempotência e confirmação
│   ├── jobs/             # jobs, outbox, inbox, retries, DLQ
│   ├── scheduling/       # planos Quartz por empresa, fonte e competência
│   ├── notifications/    # alertas deduplicados
│   ├── reporting/        # indicadores e exportações
│   └── audit/            # trilha de auditoria e evidências
├── connectors/           # adaptadores externos; cada um implementa portas definidas em modules/
│   ├── sieg/
│   ├── adn/
│   ├── sefin/
│   ├── sefaz/
│   ├── municipal/
│   └── dominio/
├── contracts/
│   ├── openapi/          # API própria /api/v1
│   ├── events/           # schemas versionados das mensagens
│   ├── schemas/          # XSD oficiais versionados
│   ├── external/         # matriz por fornecedor e operação (<fonte>/<operacao>.md)
│   └── fixtures/         # dados sintéticos e respostas anonimizadas
├── infra/ scripts/ tests/ docs/ .github/
```

Regras:

1. **Dois executáveis Java no mesmo reactor Maven.** `apps/api` e `workers/fiscal-worker` são
   lançadores finos, cada um com suas dependências. A API **não depende de `connectors/`** e, portanto,
   nunca carrega certificados nem chama fornecedores. O worker não expõe HTTP público (apenas
   actuator em rede interna).
2. O scheduler é um perfil do `fiscal-worker` com instância única inicial. Para múltiplas instâncias,
   usar clustering JDBC do Quartz, validado por teste.
3. As migrations Flyway rodam em job único (perfil `migrate`) antes dos processos, com papel de banco
   distinto do papel da aplicação.
4. Cada módulo segue `domain` / `application` (casos de uso e portas) / `infrastructure`. O domínio
   não depende de Spring, JPA, HTTP ou AMQP.
5. Um módulo não importa entidades JPA de outro; a comunicação é por serviços de aplicação, DTOs ou
   eventos.
6. Um conector depende apenas das portas que implementa e do `shared-kernel`. Bibliotecas
   específicas (SOAP da SEFAZ, mTLS, OAuth do Domínio) ficam isoladas no conector.
7. Nenhum diretório é criado vazio: cada módulo nasce com código, testes e um README mínimo na fase
   em que é necessário.

## Divergência registrada

A Rev. 2.0 previa um único JAR. Esta ADR adota dois lançadores sobre os mesmos módulos, como no
`CLAUDE.md`, pelo ganho de segurança: o processo exposto ao usuário nunca contém o código que manipula
certificados e credenciais de fornecedores. O custo operacional é uma imagem a mais no Compose.

## Consequências

- Maven multi-module com BOM de versões; ArchUnit (ou equivalente) verifica as regras 1, 4, 5 e 6.
- O worker RPA entrega resultados por mensagem ou API interna autenticada; não escreve no banco.
