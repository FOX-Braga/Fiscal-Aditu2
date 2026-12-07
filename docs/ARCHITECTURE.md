# Fiscal Audit — Arquitetura

**Status:** arquitetura-alvo aprovada para implementação. **Nada foi implementado ainda.**
Os diagramas descrevem o desenho; serão revisados para refletir o que for efetivamente construído.

Bases: `docs/reference/Fiscal_Audit_Implementacao.md` (Rev. 2.0), `CLAUDE.md` e ADRs em `docs/adr/`.

---

## 1. O problema e o fluxo automatizado

Hoje, o escritório gera manualmente o relatório do Ambiente Nacional, compara com as notas que o SIEG
capturou, identifica as ausentes e busca cada uma. O Fiscal Audit executa esse ciclo em segundo plano,
para cada empresa, competência e fonte, e só envolve o contador nas exceções.

```mermaid
flowchart LR
  subgraph Coletar
    R[Referência<br/>relatório nacional / ADN / SEFAZ]
    S[Destino<br/>inventário SIEG]
  end
  R --> C{Fontes completas<br/>e comparáveis?}
  S --> C
  C -->|Não| I[Auditoria inconclusiva<br/>reagendar e alertar]
  C -->|Sim| M[Comparar nota a nota<br/>por identidade fiscal]
  M --> OK[Conferidas]
  M --> A[Ausentes no SIEG]
  M --> X[Extras no SIEG<br/>investigar, nunca excluir]
  M --> D[Valor ou situação divergente<br/>revisão]
  A --> B[Buscar XML original<br/>em cascata de fontes]
  B -->|Não encontrado| P[Pendência humana]
  B --> V[Validar XML<br/>XSD, identidade, SHA-256]
  V -->|Inválido| Q[Quarentena]
  V --> G[(Guardar no cofre próprio)]
  G --> E[Entregar ao SIEG<br/>aprovação no piloto]
  E --> F[Consultar SIEG novamente]
  F -->|Presente e consistente| Z[Confirmada]
  F -->|Incerto| P
```

Decisão vigente (ADR-009): o XML recuperado é **guardado no cofre próprio e entregue ao SIEG**. A
divergência só é encerrada após confirmação por nova leitura no SIEG.

---

## 2. Contexto (C4 nível 1)

```mermaid
flowchart TB
  OP[Operador fiscal]:::person
  SU[Supervisor]:::person
  AD[Administrador]:::person
  AU[Auditor]:::person
  FA[Fiscal Audit<br/>auditoria, recuperação e confirmação]:::system
  SIEG[SIEG<br/>repositório operacional]:::ext
  ADN[ADN NFS-e<br/>distribuição nacional]:::ext
  SEFIN[SEFIN Nacional<br/>consulta NFS-e por chave]:::ext
  SEFAZ[SEFAZ / Ambiente Nacional NF-e<br/>distribuição DF-e]:::ext
  MUN[Prefeituras<br/>web services e portais]:::ext
  DOM[Domínio / Onvio<br/>escrita fiscal]:::ext
  KC[Keycloak<br/>identidade]:::ext

  OP & SU & AD & AU -->|HTTPS| FA
  FA -->|login OIDC| KC
  FA -->|lê inventário, baixa, envia, confirma| SIEG
  FA -->|lê documentos e eventos| ADN
  FA -->|consulta por chave| SEFIN
  FA -->|lê documentos| SEFAZ
  FA -->|recupera XML autorizado| MUN
  FA -.->|conferência, somente leitura| DOM
  SIEG -->|fluxo existente| DOM

  classDef person fill:#e8eef3,stroke:#36556b,color:#1b2a35
  classDef system fill:#1f5f6b,stroke:#123c44,color:#ffffff
  classDef ext fill:#f4f4f2,stroke:#7a7a72,color:#2b2b28
```

O Fiscal Audit não emite, cancela nem altera notas, e não escreve nos bancos de fornecedores.

---

## 3. Containers (C4 nível 2)

```mermaid
flowchart TB
  U[Navegador] -->|HTTPS 443| PX[Proxy reverso Nginx<br/>TLS, estáticos React]
  PX --> API[api<br/>Spring Boot: REST /api/v1, BFF OIDC]
  PX --> KC[Keycloak]
  API --> DB[(PostgreSQL<br/>estado, outbox, RLS)]
  SCH[fiscal-worker · perfil scheduler<br/>Quartz] --> DB
  DB --> OB[Publicador outbox] --> MQ[(RabbitMQ<br/>filas persistentes, DLQ)]
  MQ --> WK[fiscal-worker · perfil worker<br/>coleta, conciliação, recuperação, entrega]
  MQ --> RPA[rpa-worker<br/>Python + Playwright, opcional]
  WK --> DB
  WK --> S3[(Armazenamento S3<br/>XML original e evidências)]
  WK --> BAO[OpenBao<br/>certificados e chaves]
  WK -->|HTTPS / mTLS autorizado| EXT[SIEG · ADN · SEFIN · SEFAZ · Municípios · Domínio]
  RPA -->|resultado por mensagem| MQ
  RPA -->|portal autorizado| PORT[Portais]
```

| Container | Artefato | Responsabilidade | Exposição |
|---|---|---|---|
| proxy | Nginx | TLS, roteamento, arquivos do React | Única porta publicada |
| web | build estático React | Interface única em português | Via proxy |
| api | `apps/api` (JAR) | REST, autorização por recurso, comandos assíncronos (202 + jobId) | Via proxy |
| fiscal-worker | `workers/fiscal-worker` (JAR), perfil `worker` | Executa jobs; único processo que usa conectores e certificados | Rede interna |
| scheduler | mesmo JAR, perfil `scheduler` | Disparos Quartz persistentes | Rede interna |
| migrate | mesmo JAR da API, perfil `migrate` | Flyway, job único antes dos demais | Rede interna |
| rpa-worker | imagem Python | Contingência em portais autorizados, sem bypass | Rede interna |
| postgres, rabbitmq, objectstore, openbao | containers | Persistência, filas, objetos, segredos | Nunca expostos |
| keycloak | container | OIDC, MFA | Via proxy |
| observability | perfil opcional | OpenTelemetry, Prometheus, Grafana, Loki | Loopback em dev |

---

## 4. Componentes (C4 nível 3)

Estrutura completa e regras de dependência em **ADR-010**.

```mermaid
flowchart LR
  subgraph apps/api
    REST[Controllers /api/v1]
  end
  subgraph workers/fiscal-worker
    LIS[Consumidores de fila]
    QZ[Jobs Quartz]
  end
  subgraph modules
    ID[identity] --- CO[companies]
    IN[ingestion] --> FD[fiscal-documents]
    RE[reconciliation] --> DI[discrepancies]
    RC[recovery] --> FD
    DE[delivery] --> FD
    JB[jobs] --- SC[scheduling]
    AUD[audit]
  end
  subgraph connectors
    C1[sieg]
    C2[adn]
    C3[sefin]
    C4[sefaz]
    C5[municipal]
    C6[dominio]
  end
  REST --> modules
  LIS --> modules
  QZ --> SC
  connectors -.implementam portas.-> IN & RC & DE
```

Portas definidas pela aplicação (nossas, não endpoints externos):

```java
interface FiscalSource {              // fontes de referência e de recuperação
  Page<DocumentMetadata> list(Scope scope, Cursor cursor);
  Optional<OriginalXml> find(FiscalIdentity id, Scope scope);
  Page<FiscalEvent> events(Scope scope, Cursor cursor);
}
interface DeliveryPort {              // destino (SIEG)
  SubmissionResult submit(ValidatedXml xml, DeliveryKey key);   // timeout => UNKNOWN, nunca FAILED
  ConfirmationResult confirm(FiscalIdentity id, Scope scope);
}
```

---

## 5. Papel de cada fonte

| Fonte | Conector | Inventário de referência | Inventário de destino | Recuperação de XML | Entrega | Confirmação | Status do contrato |
|---|---|---|---|---|---|---|---|
| Relatório nacional (arquivo) | `ingestion` (upload/RPA) | Sim | — | Não (não contém XML) | — | — | Amostra real pendente |
| ADN NFS-e | `adn` | Sim (distribuição por NSU) | — | Sim (1ª fonte) | — | — | Documentado, não autenticado |
| SEFIN Nacional | `sefin` | — | — | Sim (consulta por chave) | — | — | Documentado, não autenticado |
| SEFAZ (NF-e/CT-e) | `sefaz` | Sim, se o escopo incluir NF-e/CT-e | — | Sim | — | — | Documentado, não autenticado; escopo pendente |
| Prefeituras | `municipal` | Sim, para municípios fora do padrão nacional | — | Sim | — | — | Depende da carteira |
| SIEG | `sieg` | — | Sim | Sim (para examinar extras) | Sim | Sim | Indícios não oficiais; contrato pendente |
| Domínio / Onvio | `dominio` | — | — | — | Não no MVP | Conferência opcional | Documentado parcialmente |

Detalhes de autenticação, o que obter e status de cada fornecedor: `docs/integrations/README.md`.

A cascata de recuperação segue esta ordem: acervo já coletado → ADN/SEFAZ (distribuição) → SEFIN
(por chave) → prefeitura/ERP → RPA autorizado → pendência humana. A busca para na primeira fonte que
devolver um original válido.

---

## 6. Armazenamento duplo e entrega (ADR-009)

```mermaid
sequenceDiagram
  participant W as fiscal-worker
  participant F as Fonte autorizada
  participant S3 as Cofre S3
  participant DB as PostgreSQL
  participant SV as Supervisor
  participant SG as SIEG
  W->>F: Buscar XML original
  F-->>W: XML
  W->>W: Validar (sem DTD, XSD, identidade, CNPJ, SHA-256)
  W->>S3: Gravar objeto (chave = hash)
  W->>S3: Reler e conferir hash
  W->>DB: Commit: versão do documento + referência + evento outbox
  SV->>DB: Aprovar entrega (via API)
  W->>SG: Consultar identidade (já existe?)
  alt ausente
    W->>SG: Enviar XML original
    SG-->>W: Aceite, erro ou timeout (UNKNOWN)
  end
  W->>SG: Nova consulta por identidade
  SG-->>W: Presente / ausente
  W->>DB: CONFIRMED com evidência, ou MANUAL_REVIEW
```

Objetos órfãos (gravados no S3 sem commit no banco) são reconciliados por job de manutenção.

---

## 7. Processamento assíncrono

```mermaid
flowchart TB
  A[Quartz ou comando do usuário] --> B[Transação: job + outbox]
  B --> C[Publicador com publisher confirms]
  C --> Q[(Fila por função)]
  Q --> W[Consumidor: inbox consumer+eventId]
  W -->|Sucesso| P[Persistir e ACK]
  W -->|Transitório| R[Retry com backoff exponencial + jitter<br/>orçamento limitado, respeita Retry-After]
  R --> Q
  W -->|Permanente ou esgotado| DLQ[(DLQ)] --> H[Intervenção / redrive autorizado]
```

Filas: `sync.adn.requested`, `sync.sefaz.requested`, `sync.sieg.requested`, `audit.execute.requested`,
`recovery.execute.requested`, `recovery.rpa.requested`, `document.validate.requested`,
`sieg.import.requested`, `sieg.verify.requested`, `notification.send.requested`.

Envelope: `eventId`, `schemaVersion`, `tenantId`, `companyId`, `aggregateId`, `correlationId`,
`occurredAt`, `attempt`. O payload carrega referências, nunca XML, senha ou certificado.

Limites de concorrência e taxa por fornecedor, por credencial e por empresa. Exemplo de restrição
já documentada: a distribuição DF-e da NF-e rejeita consultas por chave/NSU acima do limite por hora
(rejeição 656), por isso o limite precisa ser configurável e respeitado.

---

## 8. Implantação

```mermaid
flowchart TB
  subgraph edge[rede edge]
    PX[proxy :443]
  end
  subgraph app[rede app]
    API[api] --- KC[keycloak]
    WK[fiscal-worker] --- SCH[scheduler] --- RPA[rpa-worker]
  end
  subgraph data[rede data]
    DB[(postgres)] --- MQ[(rabbitmq)] --- S3[(objectstore)] --- BAO[(openbao)]
  end
  PX --> API & KC
  API --> DB & MQ
  WK --> DB & MQ & S3 & BAO
  WK -->|egress com allowlist| INTERNET[Fornecedores]
  DB & S3 & BAO --> BK[Backup criptografado fora da máquina]
```

Desenvolvimento: Docker Desktop com WSL 2, portas de debug apenas em `127.0.0.1`. Piloto: servidor
controlado pelo escritório, preferencialmente Linux sempre ligado. Nunca usar `docker compose down -v`
em ambiente real.

---

## 9. Configuração, ambientes e segredos (ADR-011)

| Ambiente | `FA_ENVIRONMENT` | Conectores permitidos | Escrita externa |
|---|---|---|---|
| Desenvolvimento | `development` | `fake`; `sandbox` sob demanda | Proibida |
| Testes automatizados | `test` | `fake` + WireMock | Proibida |
| Demonstração | `demo` | Somente `fake`; faixa "DADOS FICTÍCIOS" | Proibida |
| Homologação | `staging` | `sandbox`; `production` somente leitura, com autorização | Somente após POC |
| Produção | `production` | `production`; `fake` faz a inicialização falhar | Com aprovação |

Arquivos: `.env.example` (versionado, sem segredos) → `.env` (local, ignorado pelo Git). Segredos de
fornecedores e certificados ficam no OpenBao; configuração por empresa fica no banco.

---

## 10. Decisões em aberto

| Tema | Impacto | Onde será resolvido |
|---|---|---|
| Modelos fiscais (só NFS-e ou também NF-e/CT-e) e papel (emitidas/recebidas) | Ativa ou não o conector `sefaz`; filtros de snapshot | Resposta do escritório (pergunta 4) |
| Origem e formato do relatório nacional | Parser de importação e possível RPA | Resposta do escritório (pergunta 2) |
| Onde as notas são buscadas hoje | Ordem da cascata de recuperação | Resposta do escritório (pergunta 3) |
| Certificado por empresa ou do escritório com procuração | Quantidade de certificados no cofre; o manual ADN v1.1 menciona suporte a procurações | Validação no contrato ADN |
| Operação de envio da SIEG para NFS-e | Entrega automática ou assistida | Contrato SIEG autenticado |
| Uso do Domínio além de conferência | Escopo do conector `dominio` | Após MVP |
| Pasta do projeto com espaço no caminho | Scripts, Maven e volumes Docker | Fase 00 |
