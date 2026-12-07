# Fiscal Audit — arquitetura e implementação

**Especificação de produto e engenharia | Revisão 2.0 | 07/12/2026**

Escritório contábil • 130 empresas • SIEG, Domínio e Onvio

Documento de referência para apresentação e desenvolvimento assistido pelo Codex. Base: Fiscal Audit — Dossiê de Continuidade, revisão 1.0, 35 páginas. Esta revisão define uma proposta de arquitetura implementável; não certifica integrações, instalação de serviços ou resultados de testes ainda não executados.

## 01. Visão executiva

O Fiscal Audit é uma camada independente de auditoria de documentos fiscais. O escritório mantém o SIEG como repositório operacional e preserva o fluxo existente com Domínio e Onvio. O novo produto compara o inventário nacional ao inventário SIEG para detectar ausências e diferenças de valores, identidade e situação; busca XMLs originais em fontes autorizadas e confirma sua incorporação após o envio.

Hoje, a carteira de 130 clientes e a existência de divergências foram informadas pelo escritório. O volume, a causa, os municípios, a equivalência do relatório nacional ao ADN e os modelos afetados ainda devem ser demonstrados. A NFS-e é o primeiro modelo proposto, não uma confirmação de cobertura integral. O sistema não promete encontrar todas as notas de todas as fontes.

### Valor para o escritório
- Centralizar as exceções fiscais em uma fila de trabalho, sem abandonar ferramentas já contratadas.
- Reduzir conferência repetitiva, mantendo evidência de cada documento e tentativa.
- Impedir falso fechamento quando uma fonte estiver indisponível ou incompleta.
- Permitir rastrear o que faltou, o que foi recuperado, o que entrou no SIEG e o que exige intervenção.

### Escopo
| Incluído no MVP | Fora do MVP |
|---|---|
| NFS-e, inventários e comparação por identidade | Substituir SIEG, Domínio ou Onvio |
| Busca e validação de XML original | Emitir, cancelar ou alterar notas |
| Envio autorizado e confirmação | Apurar tributos ou transmitir declarações |
| Painel, tarefas, auditoria e relatórios | Escrita direta em bancos de terceiros |
| Importação assistida se API indisponível | Cobertura irrestrita de todas as prefeituras |

## 02. Decisão arquitetural: um produto, vários processos

O usuário terá uma única aplicação web e um único endereço. Não haverá cinco programas que o contador precise abrir. O código ficará em um monorepositório Git, com módulos e aplicativos separados. A implantação será uma composição de processos isolados, coordenados pelo Docker Compose no piloto. Não é um executável desktop único, nem uma arquitetura de microserviços de negócio independentes.

| Unidade | Artefato / processo | Responsabilidade |
|---|---|---|
| web | React compilado, servido pelo proxy | Interface única |
| api | JAR Java, perfil api | REST, autorização, consultas, comandos |
| worker | Mesmo JAR, perfil worker | Coleta, conciliação, recuperação, entrega |
| scheduler | Perfil scheduler do mesmo JAR | Quartz, disparos persistentes |
| rpa | Imagem Python independente, opcional | Portais autorizados, sem bypass |
| postgres | Container persistente | Dados e estado de negócio |
| rabbitmq | Container persistente | Filas e entrega assíncrona |
| objectstore | S3 compatível | XML original e evidências |
| openbao | Serviço privado | Segredos e certificados |
| keycloak | Serviço privado via proxy | OIDC, MFA, identidade |
| observability | Perfil opcional no dev | Métricas, logs e alertas |

A API, scheduler e worker compartilham módulos Java e a mesma base de dados; não compartilham memória de processo. A API não espera a chamada externa concluir: devolve um identificador de tarefa. Os workers escalam separadamente e não expõem portas públicas. A separação protege o painel de falhas em portais e permite reiniciar um componente sem interromper todo o produto. O scheduler pode ter uma instância inicialmente; se houver múltiplas, habilitar clustering JDBC e validar exclusão de disparos.

```mermaid
flowchart TB
 U[Contador / navegador] --> P[Proxy HTTPS + React]
 P --> A[API Java]
 P --> K[Keycloak]
 A --> DB[(PostgreSQL)]
 S[Quartz scheduler] --> DB
 DB --> O[Outbox dispatcher]
 O --> Q[(RabbitMQ)]
 Q --> W[Worker Java]
 Q --> R[Worker RPA opcional]
 W --> DB
 R --> W
 W --> B[(Cofre XML S3)]
 W --> V[OpenBao]
 W --> N[ADN / SEFIN]
 W --> G[SIEG]
 R --> M[Portais autorizados]
```

Figura 1. Componentes e conexões lógicas. O RPA entrega resultados por mensagens ou API interna autenticada; não escreve diretamente nas tabelas fiscais. A figura não implica acesso externo já autorizado.

## 03. Topologia física e disponibilidade

No desenvolvimento Windows, Docker Desktop usa WSL 2. Os fontes podem ser editados no IntelliJ e VS Code. O projeto deve ficar em uma pasta dedicada, nunca em System32. Para o piloto, executar em uma máquina controlada pelo escritório, preferencialmente servidor Linux sempre ligado, com Docker e volumes persistentes. O computador do desenvolvedor não deve ser o servidor fiscal permanente. Acesso via navegador em Windows ou macOS, sem instalar Java ou Python nas estações dos contadores.

```mermaid
flowchart TB
 C[PCs do escritório] -->|HTTPS| H[Servidor Fiscal Audit]
 H --> P[Proxy:443]
 P --> A[API + Web + login]
 A --> L[Rede privada Docker]
 L --> D[(Banco / volumes)]
 L --> Q[(Fila)]
 L --> W[Workers + scheduler]
 L --> V[Cofre + objetos]
 W -->|HTTPS autorizado| E[Fontes fiscais externas]
 D --> B[Backup criptografado externo]
 V --> B
```

### Regras de instalação
- Somente proxy exposto na rede do escritório; acesso remoto, se necessário, por solução corporativa aprovada. Em dev, portas de debug apenas em loopback.
- Redes Docker separadas para borda, serviços e persistência. Banco, fila e cofre não acessíveis externamente.
- Volumes para banco, fila, cofre e objetos; nunca usar compose down -v em ambiente real. Imagens fixadas por versão e, em produção, por digest quando viável.
- Healthchecks, políticas de restart, desligamento gracioso, limites de CPU/memória e observabilidade. A fila deve sobreviver ao reinício. Backups fora da máquina principal.
- Dimensionamento inicial a medir no piloto: hipótese 4–8 vCPU, 16 GB RAM e SSD, não requisito comprovado. Registrar volume de XML, taxa de chamadas e latência antes de dimensionar 130 empresas.

## 04. Estrutura de código e responsabilidades

A proposta usa Maven multi-module para o backend, npm com lockfile para o frontend e ambiente Python isolado. Um build Java gera um JAR executável; perfis selecionam os processos. O domínio não depende de HTTP, JPA ou RabbitMQ. Adaptadores implementam portas definidas pela aplicação. Evitar dependência circular e chamadas SQL entre módulos sem contrato.

```
fiscal-audit/
  AGENTS.md                    # regras permanentes para Codex
  README.md                    # instalação e comandos
  .env.example                 # nomes, nunca segredos reais
  compose.yaml                 # execução integrada
  pom.xml                      # agregador Maven
  mvnw / mvnw.cmd / .mvn/      # wrapper
  apps/
    api/                       # Spring Boot, perfis e wiring
    web/                       # React / TypeScript
  modules/
    shared-kernel/             # IDs, relógio, valores e erros
    identity/                  # contexto tenant e RBAC
    companies/                 # empresas e autorizações
    connectors/                # portas e adaptadores externos
    ingestion/                 # documentos, cursores, snapshots
    reconciliation/            # motor de comparação
    recovery/                  # cascata de recuperação
    delivery/                  # envio, aprovação, confirmação
    audit/                     # evidências e histórico
    jobs/                      # fila, outbox, agenda, retries
    reporting/                 # indicadores e exportações
  workers/rpa/                 # Python, Playwright, testes
  contracts/
    internal/openapi.yaml      # API própria
    external/                  # fontes e contratos verificados
    messages/                  # schemas versionados de fila
    xsd/                       # schemas oficiais versionados
  infra/                       # proxy, monitoramento, backups
  tests/                       # e2e, carga, segurança, fixtures
  docs/adr/                    # decisões arquiteturais
  docs/runbooks/               # incidentes e operação
  scripts/                     # bootstrap, smoke, backup, restore
  .github/workflows/           # CI e gates
```

Dentro de cada módulo Java: domain (entidades e regras), application (casos de uso e portas), infrastructure (adaptadores) e interfaces quando aplicável. Usar IDs UUID, Instant em UTC, ZoneId da empresa para competência, BigDecimal para dinheiro. Não importar entidades JPA de um módulo como modelo público de outro; expor DTOs e serviços de aplicação.

## 05. Stack e decisões registradas

| Área | Escolha |
|---|---|
| Java | Java 21, Spring Boot compatível, Maven, Spring Security |
| Persistência | PostgreSQL, Flyway, JPA/Hibernate, RLS como defesa adicional |
| HTTP e XML | RestClient, Resilience4j, Jackson, JAXB, Santuario, XSD |
| Arquivos | Apache POI, PDFBox, armazenamento S3 compatível (MinIO proposto) |
| UI | React, TypeScript, Vite, Tailwind, Radix, TanStack Query/Table, Zod, ECharts |
| RPA | Python 3.12, Playwright, HTTPX, Pydantic, lxml, Ruff |
| Processos | RabbitMQ, Quartz, outbox, idempotência |
| Identidade | Keycloak, OIDC, MFA, autorização server-side |
| Operação | Docker Compose, proxy Nginx, OpenTelemetry, Prometheus, Grafana, Loki |

ADR-001: monólito modular + processos separados; evitar microserviços prematuros. ADR-002: PostgreSQL como fonte de verdade dos estados; broker não substitui banco. ADR-003: objetos imutáveis com hash SHA-256; XML não é reconstruído. ADR-004: integração externa atrás de portas; modo simulado não pode ser confundido com produção. ADR-005: acesso web e implantação centralizada. ADR-006: escrita inicialmente desabilitada; aprovação humana no piloto. ADR-007: REST prefixado /api/v1 (padronização da divergência entre /v1 e /api/v1 no dossiê). ADR-008: RPO alvo preliminar 15 min e RTO 4 h, prevalecendo atualização do dossiê sobre RPO antigo de 24 h; validar custo e viabilidade.

Não fixar números de versões de bibliotecas sem validar compatibilidade e suporte. Registrar lockfiles, wrapper, SBOM e imagens em CI. Redis não é obrigatório. MinIO e OpenBao devem ter licença, operação e recuperação avaliadas antes da instalação produtiva.

## 06. Atores, permissões e casos de uso

```mermaid
flowchart LR
 OP[Operador fiscal] --> U1[Consultar empresas e executar auditoria]
 OP --> U2[Anexar relatório e tratar pendência]
 SU[Supervisor] --> U3[Aprovar envio e exportar]
 AD[Administrador] --> U4[Configurar usuários e integrações]
 AU[Auditor] --> U5[Consultar evidências]
 SYS[Scheduler / worker] --> U6[Coletar, comparar e recuperar]
 U3 --> U7[Confirmar entrega]
```

| Ação | Operador | Supervisor | Admin | Auditor | Worker |
|---|---|---|---|---|---|
| Ler empresa atribuída | Sim | Sim | Conforme atribuição | Sim | Escopo técnico |
| Executar auditoria | Sim | Sim | Não por padrão | Não | Agenda |
| Anexar relatório | Sim | Sim | Não por padrão | Não | Importador |
| Aprovar importação | Não | Sim | Não por padrão | Não | Não |
| Configurar integração | Não | Não | Sim | Não | Não |
| Ver evidências | Sim | Sim | Conforme atribuição | Sim | Escopo técnico |
| Consultar segredo em texto | Não | Não | Não | Não | Uso restrito |

O administrador gerencia configuração, não recebe acesso universal aos XMLs. O tenant é o escritório; company é o CNPJ/estabelecimento autorizado. Usuários podem ter papéis distintos por empresa. Toda busca, exportação e download verifica tenant, empresa e permissão. O serviço usa identidade técnica própria e nunca reaproveita sessão humana para operar fora do escopo autorizado.

## 07. Jornada do usuário e fluxos de operação

```mermaid
flowchart TB
 A[Login e MFA] --> B[Visão geral]
 B --> C[Escolher empresa e competência]
 C --> D[Executar auditoria]
 D --> E{Fontes completas?}
 E -->|Não| F[Inconclusivo / revisar]
 E -->|Sim| G[Lista de divergências]
 G --> H[Detalhar evidência]
 H --> I[Recuperar XML]
 I --> J{XML válido?}
 J -->|Não| K[Pendência manual]
 J -->|Sim| L[Aprovação do supervisor]
 L --> M[Enviar ao SIEG]
 M --> N[Consultar novamente]
 N --> O{Confirmado?}
 O -->|Sim| P[Encerrar divergência]
 O -->|Não| Q[Aguardar / revisar]
```

UC-01 — Cadastrar empresa: administrador seleciona tenant, CNPJ, município, timezone e autorização. Sistema valida identidade, não ativa coleta sem permissão. Saída: empresa ativa com fontes configuradas ou pendência.

UC-02 — Auditoria: operador escolhe competência, modelo e papel fiscal; API cria job. Enquanto coleta, a UI mostra progresso sem bloquear. Se ambos os snapshots estão completos e compatíveis, motor gera diferenças. Se não, status inconclusivo e ação de reprocessar.

UC-03 — Recuperar: operador abre ausência confirmada, visualiza evidências e solicita busca. Worker tenta fontes na ordem definida, valida original, registra tentativas e apresenta XML validado ou pendência.

UC-04 — Entregar: supervisor revisa identidade e XML, aprova; worker verifica duplicidade, envia e consulta de novo. A autorização e política de escrita devem estar vigentes no instante da operação. Se confirmação falhar, não encerrar.

UC-05 — Rotina diária: scheduler coleta e compara em segundo plano, respeitando limites por fonte. O usuário recebe resumo e pendências; pode pausar por empresa ou fonte conforme papel. O navegador pode ficar fechado.

## 08. Exemplo de apresentação: competência fictícia

Empresa Demonstração A; identificadores N001 a N005 são fictícios, não chaves fiscais reais. Fontes completas, mesmo período novembro/2026, mesmo papel e modelo. Valores abaixo são exemplos de visualização.

| Identidade | Referência | SIEG | Resultado inicial |
|---|---|---|---|
| N001 | R$ 100,00 ativa | R$ 100,00 ativa | Conferida |
| N002 | R$ 250,00 ativa | Ausente | Ausente no SIEG |
| N003 | R$ 90,00 ativa | R$ 95,00 ativa | Divergência de valor |
| N004 | R$ 300,00 cancelada | R$ 300,00 ativa | Divergência de evento |
| N005 | Ausente | R$ 70,00 ativa | Extra no SIEG; investigar |

Resultado: referência 4 documentos, SIEG 4 documentos, interseção 3. Apesar de contagens iguais, existem quatro divergências distintas (N002–N005). O sistema nunca compara apenas totais. N002 pode ser recuperada; N003 e N004 exigem investigação de valores e eventos; N005 não é excluída automaticamente.

Após encontrar N002 no acervo ADN e validar sua identidade, o supervisor aprova. O envio retorna aceite; estado ainda aguardando confirmação. Uma nova consulta ao SIEG encontra N002 com os campos esperados: então a ausência é encerrada. A auditoria seguinte terá 5 itens no SIEG, 4 na referência e ainda três divergências abertas. Este é um cenário de demonstração, não resultado real.

## 09. Integrações externas e contratos

| Fonte | Operações exigidas | Situação |
|---|---|---|
| SIEG | Listar, contar, baixar, enviar XML, consultar novamente | Documentação indicada; teste autenticado pendente |
| ADN | Distribuição por NSU, eventos, autorização | Contrato e cobertura pendentes |
| SEFIN | Consulta individual e eventos quando autorizados | Contrato pendente |
| Relatório nacional | CSV/XLSX ou exportação autorizada | Amostra real pendente |
| Município/ERP | Recuperar original | Depende da carteira |
| Domínio/Onvio | Fluxo existente, eventual conferência | Fora da escrita do MVP |

Referências de descoberta (revalidar antes de implementar): https://integracoes.sieg.com/ ; https://adn.nfse.gov.br/contribuintes/docs/index.html ; https://adn.producaorestrita.nfse.gov.br/contribuintes/docs/index.html ; https://sefin.nfse.gov.br/SefinNacional/docs/index ; https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/documentacao-atual/ . O diálogo anterior indicou rotas SIEG de download e envio, mas esta revisão não realiza nova verificação online nem confirma o contrato contratado. A rota ADN GET /DFe/{NSU} é candidata; não a codificar antes de confirmar documentação vigente, base URL, autenticação e formato.

### Matriz obrigatória por operação
Registrar arquivo contracts/external/<fonte>/<operacao>.md com URL oficial, data e versão, método, base URL por ambiente, headers, autenticação, permissões, request/response, exemplos anonimizados, paginação, limites, timeout, códigos de erro, condição de completude, política de retry e evidência de teste. Registrar diferenças de modelos e papel fiscal. Segredos nunca em fixtures, documentação ou logs.

### Portas internas propostas
```
interface FiscalSource {
  Page<DocumentMetadata> list(Scope scope, Cursor cursor);
  Optional<OriginalXml> find(FiscalIdentity id, Scope scope);
  Page<FiscalEvent> events(Scope scope, Cursor cursor);
}
interface DeliveryPort {
  SubmissionResult submit(ValidatedXml xml, DeliveryKey key);
  ConfirmationResult confirm(FiscalIdentity id, Scope scope);
}
```
Essas interfaces são nossas, não endpoints externos. Implementações fake no dev/test e reais apenas após contrato e autorização. Timeout de envio retorna UNKNOWN, não FAILED definitivo. Guardar resposta sanitizada, correlationId e estado original.

## 10. Coleta, snapshots e cursores

O escopo de uma auditoria é tenant + company + competência + modelo + papel fiscal + filtros versionados. Cada fonte gera snapshot imutável com instante de observação, cobertura, contagem, checksum, páginas, rejeições e flag de completude. Só declarar comparabilidade quando filtros e semântica forem equivalentes. ADN e relatório nacional são fontes distintas até evidência de equivalência.

```mermaid
flowchart TB
 A[Job de sincronização] --> B[Lock por empresa / fonte / ator]
 B --> C[Ler cursor confirmado]
 C --> D[Consultar lote autorizado]
 D --> E[Validar resposta e guardar XML]
 E --> F[Transação: metadados + eventos + cursor]
 F --> G{Fim documentado?}
 G -->|Não| D
 G -->|Sim| H[Snapshot completo]
 D -->|Erro| I[Incompleto / retry]
 E -->|Inválido| I
```

Não avançar NSU antes de persistir os objetos e metadados necessários. Como object storage e banco não compartilham transação, gravar objeto com chave por hash, verificar integridade, depois commit de referência e cursor; objetos órfãos são reconciliados por job de manutenção com período de segurança. Ao reexecutar, deduplicar por identidade, versão e hash. Usar lock com lease, fencing token e verificação de versão antes do commit para impedir avanço por worker obsoleto.

Importação de relatório: upload em quarentena, validar tipo e tamanho, identificar colunas e empresa/período, prévia com erros, aprovação, parser versionado e hash. CSV/XLSX são preferidos; PDF é referência e exige revisão de identificadores. Não gerar XML a partir de PDF. Se relatório incompleto, bloquear fechamento.

## 11. Motor de conciliação determinístico

```mermaid
flowchart TB
 A[Snapshot A: referência] --> C[Barreira de comparabilidade]
 B[Snapshot B: SIEG] --> C
 C -->|Incompatível| X[Auditoria inconclusiva]
 C -->|Compatível| N[Normalizar identidade e campos]
 N --> D[Diferenças e interseção]
 D --> E[A menos B: ausente]
 D --> F[B menos A: investigar]
 D --> G[Interseção: comparar valores / status]
 D --> H[Ambíguos: revisão]
```

Pseudoalgoritmo: verificar escopos, completude e versão de regras; indexar documentos por identidade canônica; sinalizar duplicidade conflitante; calcular união e diferença de conjuntos; para interseção comparar campos com regras explícitas e BigDecimal; persistir resultados, evidências e contadores em uma transação. Em escala maior, usar joins indexados por snapshot e identidade com processamento em lotes; medir antes de otimizar.

Chave de acesso válida tem prioridade. Para NFS-e municipal sem chave nacional, identidade composta só com regra documentada (município, prestador, número e série quando aplicável). Não unir por valor/data isolados. Preservar zeros à esquerda, competência distinta de emissão, eventos cancelados e timezone. Comparar valores numericamente sem tolerância arbitrária. O resultado é reproduzível por snapshots e versão de regras. Uma divergência possui identidade estável e pode ser observada em várias auditorias; histórico não é apagado.

## 12. Recuperação, entrega e confirmação

```mermaid
flowchart TB
 A[Ausência confirmada] --> B[Acervo XML já coletado]
 B -->|Não encontrado| C[Consulta oficial individual]
 C -->|Não encontrado| D[Prefeitura / ERP / arquivos autorizados]
 B -->|Encontrado| V[Validação original]
 C -->|Encontrado| V
 D -->|Encontrado| V
 D -->|Sem acesso ou sem XML| P[Pendência humana]
 V -->|Inválido| P
 V -->|Válido| S[Aprovação no piloto]
 S --> L[Consulta prévia ao SIEG]
 L -->|Ausente| E[Envio autorizado]
 L -->|Já existe| K[Validar e confirmar]
 E --> K
 K -->|Encontrado e consistente| F[Confirmada]
 K -->|Incerto| R[Aguardar / revisar]
```

Validar XML original: tamanho, parser sem DTD/entidades externas, XSD oficial correspondente, identidade, CNPJ/papel, situação, integridade SHA-256, assinatura quando prevista e autorização atual. Não modificar XML para torná-lo válido. Quarentenar arquivos inválidos e registrar motivo. Se API de envio não suportar o formato, gerar pacote de originais autorizados para importação assistida, registrar operador e verificar posteriormente.

### Sequência de recuperação (exemplo)
```mermaid
sequenceDiagram
 participant O as Operador
 participant A as API
 participant W as Worker
 participant V as Supervisor
 participant N as ADN
 participant S as SIEG
 O->>A: Solicitar recuperação
 A-->>O: 202 + jobId
 W->>N: Consultar original autorizado
 N-->>W: XML / indisponível
 W->>W: Validar e armazenar
 V->>A: Aprovar envio
 W->>S: Consultar identidade
 W->>S: Enviar XML se ausente
 S-->>W: Aceite ou resposta incerta
 W->>S: Nova consulta por identidade
 S-->>W: Evidência de presença ou ausência
 W->>A: Estado persistido para painel
```
Na sequência, a aprovação pertence exclusivamente ao perfil Supervisor; o operador não possui essa permissão. A mensagem final representa atualização do estado consultado pela API, não callback público. Um timeout após o envio exige consulta antes de reenviar. Se não houver confirmação confiável, manter pendência e escalar; nunca presumir sucesso.

## 13. Estados, jobs e idempotência

Separar status da auditoria, da divergência, da recuperação e da entrega. Não misturar erro de transporte com ausência fiscal. Sugestão de enums canônicos (em inglês no código; rótulos em português na UI):

| Agregado | Estados |
|---|---|
| AuditRun | QUEUED, COLLECTING, RECONCILING, COMPLETED, INCONCLUSIVE, FAILED |
| Discrepancy | OPEN, IN_REVIEW, RESOLVED, REOPENED |
| RecoveryJob | PENDING, RECOVERING, XML_VALIDATED, RETRY_WAIT, MANUAL_REVIEW |
| Delivery | WAITING_APPROVAL, READY, SENDING, WAITING_CONFIRMATION, CONFIRMED, MANUAL_REVIEW |
| Job | QUEUED, RUNNING, RETRY_WAIT, SUCCEEDED, FAILED, DEAD_LETTER |

```mermaid
stateDiagram-v2
 [*] --> WAITING_APPROVAL
 WAITING_APPROVAL --> READY: supervisor aprova
 READY --> SENDING: validação e consulta prévia
 READY --> WAITING_CONFIRMATION: já existe
 SENDING --> WAITING_CONFIRMATION: aceite ou timeout
 WAITING_CONFIRMATION --> CONFIRMED: nova leitura positiva
 WAITING_CONFIRMATION --> MANUAL_REVIEW: prazo / conflito
 MANUAL_REVIEW --> READY: decisão autorizada
 CONFIRMED --> [*]
```

Chave de idempotência de entrega: tenant + company + identidade + destino + tipo de operação. Vincular hash da versão aprovada; se versão divergir, exigir nova decisão e não sobrescrever registro anterior. Mensagens possuem eventId e consumidor mantém inbox único (consumer,eventId). Outbox grava eventos na mesma transação dos estados; publicador usa publisher confirms. ACK só após persistência durável. Reentrega é esperada e não pode duplicar efeito. Operação externa não garante exactly-once; a mitigação é consulta prévia e confirmação posterior.

## 14. Modelo de dados relacional

```mermaid
erDiagram
 TENANTS ||--o{ COMPANIES : possui
 TENANTS ||--o{ MEMBERSHIPS : autoriza
 COMPANIES ||--o{ AUTHORIZATIONS : permite
 COMPANIES ||--o{ SNAPSHOTS : coleta
 SNAPSHOTS ||--o{ SNAPSHOT_ITEMS : inclui
 COMPANIES ||--o{ DOCUMENTS : possui
 DOCUMENTS ||--o{ DOCUMENT_VERSIONS : versiona
 DOCUMENTS ||--o{ FISCAL_EVENTS : registra
 DOCUMENT_VERSIONS }o--|| XML_OBJECTS : referencia
 COMPANIES ||--o{ AUDIT_RUNS : executa
 AUDIT_RUNS ||--o{ AUDIT_RESULTS : produz
 AUDIT_RESULTS }o--o| DISCREPANCIES : observa
 DISCREPANCIES ||--o{ RECOVERY_ATTEMPTS : tenta
 DISCREPANCIES ||--o{ DELIVERIES : encaminha
 DELIVERIES ||--o{ CONFIRMATIONS : verifica
```

| Tabela | Campos essenciais / restrições |
|---|---|
| tenants, companies | UUID, tenant_id, CNPJ normalizado, timezone; unique tenant+CNPJ |
| memberships, roles | user_sub OIDC, tenant, company, role, vigência |
| authorizations, integrations | escopo, fonte, secret_ref, validade, revogação, modo |
| sync_cursors, sync_jobs | fonte, ator, ambiente, cursor, versão, lease/fence |
| snapshots, snapshot_items | filtros, complete, hash, instante; identidade e versão |
| documents, document_versions | modelo, identidade, valor numeric, status, origem, hash |
| fiscal_events, xml_objects | tipo/data/origem; object_key, tamanho, hash, retenção |
| audit_runs, audit_results | snapshots A/B, regras, estado, contagens, evidências |
| discrepancies | fingerprint, tipo, status, first_seen, last_seen, version |
| recovery_attempts, deliveries | fonte, tentativa, erro, aprovação, receipt, delivery_key |
| confirmations | delivery_id, consulta, instante, evidência, resultado |
| outbox_events, inbox_events | event_id, payload versionado, estado, attempts |
| audit_logs, notifications | actor, ação, target, correlation_id, status, timestamp |

Usar chaves estrangeiras compostas com tenant_id/company_id para impedir referências cruzadas. Índices (tenant,company,period), (snapshot,identity), (tenant,company,status), (next_attempt_at,status). UNIQUE na identidade fiscal canônica por empresa/modelo e nas chaves de entrega. Guardar dinheiro em NUMERIC com precisão/escala justificadas pelo schema; não usar float. Aplicar RLS a todas as tabelas de escopo e testar com usuário de aplicação sem bypass; migrations usam papel distinto. Para dados globais do tenant, não inventar company_id nulo permissivo: política explícita.

## 15. API interna e eventos

Rotas abaixo pertencem ao Fiscal Audit. Prefixo único /api/v1. Contrato OpenAPI versionado, DTOs, autenticação OIDC, paginação limit/cursor, validação de escopo e RFC problem details. Não devolver XML nem certificado em respostas comuns.

| Método e rota | Resultado |
|---|---|
| GET /companies | Empresas autorizadas, paginação |
| POST /companies | Cadastro; 201 |
| POST /companies/{id}/reports | Upload autorizado; 202 |
| POST /companies/{id}/sync | Coleta; 202 |
| POST /audits | Auditoria; 202 + jobId |
| GET /audits/{id} | Resultado e completude |
| GET /discrepancies | Filtros e paginação |
| GET /discrepancies/{id} | Evidências e histórico |
| POST /discrepancies/{id}/recover | Recuperação; 202 |
| POST /deliveries/{id}/approve | Aprovação; 202 |
| GET /jobs/{id} | Progresso e erro sanitizado |
| GET /dashboard | Indicadores por escopo |
| GET /reports | Exportação autorizada |
| GET /integrations | Saúde e permissões; sem segredo |

```
POST /api/v1/audits
Idempotency-Key: demo-audit-001
Content-Type: application/json
{"companyId":"<uuid>","period":"2026-11",
 "model":"NFSE","role":"RECEIVED"}

HTTP 202 Accepted
{"jobId":"<uuid>","auditId":"<uuid>","status":"QUEUED"}
```
Exemplo fictício; usar UUIDs reais em testes. A identidade do tenant vem do contexto autorizado, não do corpo. Chave idempotente vinculada ao usuário/tenant, ação e hash do corpo; reutilização com conteúdo diferente retorna 409. Erros: 401 sem autenticação, 403 sem permissão, 404 recurso não visível, 409 conflito, 422 validação, 429 limite, 503 indisponibilidade. CorrelationId, sem conteúdo sensível.

Mensagens: sync.adn.requested, sync.sieg.requested, audit.execute.requested, recovery.execute.requested, recovery.rpa.requested, document.validate.requested, sieg.import.requested, sieg.verify.requested, notification.send.requested. Envelope: eventId, schemaVersion, tenantId, companyId, aggregateId, correlationId, occurredAt, attempt. Payload com referências, nunca XML, senha ou certificado. DLQ por fila; redrive autorizado preserva vínculo ao intento original.

## 16. Interface e experiência de uso

Interface corporativa em português. Desktop responsivo, navegação lateral fixa, tipografia legível, tabelas com filtros, poucas cores e estados textuais. Preferir fundo claro neutro, grafite, azul petróleo como ação, âmbar para atenção e verde para confirmação. Proposta visual, não identidade final aprovada. Sem cards decorativos, gradientes genéricos ou animações que atrasem tarefas. Navegação por teclado, foco visível e contraste adequado.

```wireframe
FISCAL AUDIT                 Competência: Nov/2026    [Auditar]
----------------------------------------------------------------
Visão geral     |  Empresas  |  Inconclusivas  |  Ausências abertas
Empresas       |    130*    |       3*        |        12*
Auditorias     |------------------------------------------------
Divergências   | Empresa       Ref.   SIEG  Dif.  Situação
Recuperações   | Demo A          4      4     4   Revisar
Integrações    | Demo B         20     20     0   Conferida
Relatórios     | Demo C          -     13     -   Inconclusiva
Administração  |------------------------------------------------
               | Última coleta / pendências / acesso às evidências
```
* Valores meramente ilustrativos. Não apresentar números simulados como resultados reais; em modo demo exibir faixa permanente “DADOS FICTÍCIOS”.

| Tela | Componentes e interação |
|---|---|
| Login | OIDC, MFA, sessão expirada e retorno seguro |
| Visão geral | Competência, empresas, última coleta, indicadores e tabela |
| Empresas | Busca CNPJ, escopo, situação, autorização, pausa |
| Auditorias | Iniciar, progresso, snapshots, regras, exportar |
| Divergências | Filtros, comparação lado a lado, evidências, linha do tempo |
| Recuperações | Tentativas, próximo retry, motivo, reprocessar |
| Integrações | Teste de conexão autorizado, validade, erro, sem mostrar segredo |
| Relatórios | Prévia, filtros, CSV/XLSX, histórico de exportação |
| Administração | Papéis, empresas atribuídas, agenda, trilha de auditoria |

Cada tela implementa loading, vazio, erro, parcial, sem permissão e sucesso. Ações de escrita desabilitadas por padrão, confirmação explícita e motivo. Dashboard deve distinguir conferida de inconclusiva; não usar verde quando coleta parcial. A UI não faz requisições ao SIEG/ADN diretamente. Atualização de jobs por polling com backoff; SSE apenas se necessário e testado.

## 17. Automação e operação contínua

Scheduler Quartz agenda por empresa, fonte, competência e prioridade; RabbitMQ desacopla execução. Horários e concorrência dependem de limites oficiais e volume medido. Proposta inicial: execução noturna, reavaliação durante o dia e resumo matinal; timezone configurável da empresa/escritório. Não depender de uma sequência fixa de horários para garantir conclusão.

```mermaid
flowchart TB
 A[Quartz / solicitação manual] --> B[Job persistido + outbox]
 B --> C[Broker: filas por função]
 C --> D[Workers com limite por fonte]
 D --> E{Resposta}
 E -->|Sucesso| F[Persistir + ACK]
 E -->|Transitório| G[Retry com backoff e jitter]
 G --> C
 E -->|Permanente| H[DLQ / intervenção]
 F --> I[Próxima etapa e painel]
```

Aplicar limite de concorrência por credencial, fonte e empresa, circuit breaker por fonte, timeouts e orçamento de tentativas. Respeitar Retry-After e regras oficiais. Erros de autorização, schema e certificado não são retries infinitos. Pausa operacional bloqueia novos jobs; jobs em curso terminam com segurança ou checkpoint. Não avançar cursor nem marcar concluído após falha parcial. O operador recebe alerta deduplicado com causa e ação recomendada.

## 18. Segurança, LGPD e integridade fiscal

| Risco | Controle obrigatório |
|---|---|
| Acesso cruzado (IDOR) | RBAC por empresa, RLS, FK composta, testes de isolamento |
| Segredos expostos | OpenBao, identidade técnica, rotação, nenhum segredo no Git |
| Certificado expirado/revogado | Monitorar validade, suspender fonte, renovar por canal seguro |
| XML malicioso | Parser seguro, XSD local confiável, limites de tamanho/profundidade |
| ZIP bomb / traversal | Limites de expansão, extração isolada, paths normalizados |
| SSRF | Allowlist de destinos, sem URLs livres, egress restrito |
| XSS/CSRF | Escape, CSP, cookies seguros, proteção conforme arquitetura |
| Envio indevido | Aprovação, identidade/escopo revalidados, chave write restrita |
| Alteração de evidência | Hash, objetos imutáveis, logs append-only e acesso segregado |
| RPA | Sessão isolada, portal autorizado, intervenção em MFA/CAPTCHA |

OIDC Authorization Code com PKCE; preferir sessão server-side via BFF no próprio backend, cookie HttpOnly/Secure/SameSite e proteção CSRF. Se SPA direta for escolhida após ADR, tokens apenas em memória e política de renovação segura. TLS para usuários e integrações; mTLS quando requerido. Certificados A1 e senha ficam no cofre, nunca no chat, logs, .env versionado ou frontend. Usar segredos de bootstrap em arquivos protegidos, não publicar OpenBao em modo dev. Revogação de autorização impede novos acessos e escritas; aplicar política de retenção aos dados já coletados.

LGPD: escritório define controlador/operador, finalidades, base legal, retenção, descarte, acesso, subprocessadores e resposta a incidentes. Não presumir consentimento como única base. Minimizar dados em logs e telemetria; registrar acessos e exportações. Backups criptografados, acesso segregado, restauração testada. Não usar dados de cliente em demo, testes de carga ou ferramentas de IA sem autorização e tratamento adequado.

## 19. Inicialização e ambientes

Fase de ferramentas essenciais já concluída no dossiê: Java 21, Maven, Node 24, Python 3.12, Git, Docker, WSL 2. Não reinstalar automaticamente. Antes do bootstrap, criar pasta e conferir caminho. Comandos abaixo são instruções futuras; não foram executados nesta revisão.

```powershell
New-Item -ItemType Directory -Force C:\Projetos\FiscalAudit
Set-Location C:\Projetos\FiscalAudit
Get-Location
# Somente se a pasta ainda nao for um repositorio:
git init
# Codex cria estrutura e arquivos; depois validar:
git status
```

Após geração dos arquivos reais e configuração segura do ambiente:

```powershell
# validar compose sem imprimir segredos resolvidos
docker compose config --quiet
# perfil demo, somente adaptadores simulados
docker compose --profile demo up -d --build
docker compose ps
Invoke-RestMethod http://localhost:8080/actuator/health/liveness
Invoke-RestMethod http://localhost:8080/actuator/health/readiness
# abrir http://localhost:8080 no navegador
# parar sem apagar volumes
docker compose stop
```

A porta 8080 é proposta local; o proxy encaminhará os health checks mínimos. Compose deve definir os perfis demo e production e serviços básicos conforme especificação; não executar comandos antes dos arquivos existirem. Dev: fixtures sintéticas, modo fake explícito. Homologação: ambiente isolado e empresa autorizada. Produção: credenciais reais, backups e aprovação, modo real explícito; falhar inicialização se configuração ausente. Proibir fallback silencioso para fake em produção. Aplicar migrations em job único antes dos processos e readiness verificar schema compatível.

## 20. Testes e critérios de aceite

| ID | Suíte | Evidência esperada |
|---|---|---|
| T01 | Unitário: diferença de conjuntos | Ausências, extras, valores, eventos e ambíguos corretos |
| T02 | Propriedades | Ordem e repetição não alteram resultado |
| T03 | Integração PostgreSQL/RabbitMQ | Rollback, cursor, outbox e inbox consistentes |
| T04 | Contratos WireMock | Paginação, schema, limites, erros e timeout reproduzidos |
| T05 | XML e importador | Original válido; inválidos/quarentena; hash preservado |
| T06 | E2E Playwright | Login, auditoria, recuperação, aprovação e confirmação |
| T07 | Resiliência Toxiproxy | Crash, reentrega, timeout após envio, retomada |
| T08 | Segurança | IDOR, RLS, XXE, ZIP, SSRF, XSS, CSRF, RBAC |
| T09 | Supply chain | Trivy, Semgrep, Gitleaks, dependências e SBOM |
| T10 | Carga k6 | 130 empresas; cenário de 1.000 simulado; limites respeitados |
| T11 | Backup/restore | Banco, objetos, cofre, cursor e entregas reconciliados |
| T12 | Aceitação piloto | Ausências conhecidas detectadas; confirmação de leitura |

### Cenários obrigatórios Given/When/Then
- Dadas fontes completas com quatro itens cada e divergências do exemplo, quando auditar, então detectar quatro divergências; total igual não significa igualdade.
- Dada fonte incompleta, quando executar auditoria, então INCONCLUSIVE, sem liberação de fechamento.
- Dado XML de outra empresa, quando validar, então rejeitar e não enviar.
- Dado timeout depois de envio aceito pelo fornecedor, quando reprocessar, então consultar antes de novo envio e confirmar uma única entrega lógica.
- Dado worker morto após persistir objeto e antes do commit de cursor, quando retomar, então não perder lote e deduplicar objeto.
- Dado usuário da empresa A, quando solicitar evidência da empresa B, então negar acesso sem divulgar conteúdo.
- Dada nota já existente, quando aprovar recuperação, então não reenviar e confirmar somente se campos consistentes.

Comandos previstos após scaffold: .\mvnw.cmd verify; npm --prefix apps/web ci; npm --prefix apps/web run test; npm --prefix apps/web run build; py -3.12 -m pytest workers/rpa; docker compose config --quiet. Codex deve criar scripts reais e documentar cada comando. CI bloqueia merge se testes críticos ou vulnerabilidades não aceitas falharem; exceções com responsável e expiração. Guardar relatório por commit e ambiente, sem dados reais.

## 21. Observabilidade e métricas de apresentação

Indicadores não devem confundir quantidade de documentos com cobertura. Empresas conciliadas: auditorias completas sem divergências abertas, por escopo. Inconclusivas: falha ou incompatibilidade de fontes. Recuperadas confirmadas: entregas com nova leitura positiva. Taxa de recuperação: confirmadas / ausências elegíveis, com denominador explícito. Tempo de recuperação: da detecção até confirmação. Mostrar data da última sincronização de cada fonte.

Métricas operacionais: duração de sync e audit, idade de cursor, fila pendente, retries, DLQ, falhas por fonte, circuit breaker, prazo de certificado, XML rejeitado, tempo de confirmação, latência da API e saúde do backup. CorrelationId do comando ao job e tentativa; logs JSON sanitizados; não usar CNPJ ou chave fiscal como label de alta cardinalidade em Prometheus. Exportar evidências autorizadas com filtros, hash, versão de regras e data, não somente gráfico.

Metas preliminares: 130 empresas no piloto expandido, 1.000 em teste simulado, p95 abaixo de 2 s para consultas comuns do painel, RPO 15 min, RTO 4 h. Não são resultados medidos; validar sob carga e custo reais. Não estressar endpoints governamentais ou privados para testes de carga.

## 22. Fases de implementação e gates

As fases de preparação do dossiê e as fases de construção são distintas. Não renumerar preparação como se código já existisse. Fase P01 está concluída apenas para ferramentas essenciais; P02 é o ponto de retomada.

| Fase | Entrega / gate |
|---|---|
| P01 | Ferramentas essenciais: evidência já registrada |
| P02 | Documentação externa, matriz de operações e permissões |
| P03 | Contratos versionados, XSD, fixtures, erros e autenticação |
| P04 | POC autorizada: leitura, recuperação, envio aprovado, confirmação |
| P05 | ADRs finais, sizing, regras de retenção e arquitetura confirmada |
| I01 | Scaffold, CI, Compose, identidade, banco e isolamento |
| I02 | Ingestão simulada e relatório real anonimizado; cursores |
| I03 | Adaptadores SIEG/ADN reais somente após P02–P04 |
| I04 | Motor de auditoria e resultados reproduzíveis |
| I05 | Recuperação e validação XML, quarentena |
| I06 | Entrega assistida, aprovação, idempotência e confirmação |
| I07 | Painel completo, permissões, UX e E2E |
| I08 | Agenda, retries, observabilidade, backup e segurança |
| I09 | Piloto com uma empresa autorizada, competência encerrada |
| I10 | Expansão 5, 20, 50 e restante após aceite |

Enquanto aguarda credenciais, é permitido implementar I01 e protótipo de I02/I04 com contratos internos e adaptadores fake, claramente isolados. Isso é uma decisão desta revisão para permitir progresso sem inventar contratos de terceiros; não autoriza integração real ou produção. Não ligar escrita externa antes de POC e aprovação. Cada etapa deve registrar commit, comandos, resultados, limitações e decisões. Sem evidência, status BLOQUEADA ou EM ANDAMENTO, nunca FASE CONCLUÍDA.

## 23. Piloto, implantação e incidentes

Selecionar uma empresa autorizada, período conhecido e amostra com ausências e eventos. Primeiro leitura; contador compara manualmente o resultado. Depois recuperação de original e aprovação de uma entrega. Confirmar por nova consulta, testar timeout/repetição, documentar eventuais limitações. Meta: 100% das ausências conhecidas na amostra controlada detectadas, zero importação incorreta, zero duplicação controlada, 100% dos sucessos com confirmação. Não extrapolar para toda carteira sem evidência.

| Incidente | Resposta |
|---|---|
| ADN/SIEG fora | Pausar fonte, preservar cursor, marcar inconclusivo |
| Certificado expirado | Suspender empresa e solicitar renovação segura |
| Relatório mudou | Quarentena, fixture, atualizar parser e revalidar |
| Envio incerto | Consultar antes de repetir; escalonar |
| XML inválido | Quarentena, outra fonte autorizada |
| Vazamento suspeito | Isolar, revogar credenciais, preservar evidência e acionar plano |
| Banco indisponível | Restaurar backup, reconciliar objetos/outbox/entregas |

Implantação: release identificada, backup antes de migration, checklist de saúde, smoke somente leitura, aprovação e ativação por lote. Rollback: desabilitar escrita, interromper novos jobs, preservar estado e evidência, restaurar versão compatível; migrations destrutivas exigem plano específico e backup. O responsável do escritório aprova acesso e fechamento; responsável técnico mantém infraestrutura e runbooks. Registrar contatos e severidades antes de produção.

## 24. Backlog inicial e instrução para o Codex

Começar em repositório vazio ou inspecionar o existente antes de editar. Não apagar código existente, não executar comandos destrutivos, não incluir credenciais. Gerar primeiro AGENTS.md, README, ADRs, matriz de descoberta, estrutura Maven e contratos internos. Usar branch dedicada. Validar build mínimo e testes antes de criar novas camadas.

### Ordem de tarefas executáveis
1. Verificar Git, pasta, wrappers e ferramentas já instaladas; registrar evidência. Criar estrutura e .gitignore (.env, certificados, dumps, logs, build).
2. Criar Compose demo com proxy, app, banco e fila; demais serviços conforme etapa. Criar migrations e teste de isolamento; inicializar credenciais de dev por mecanismo local seguro.
3. Implementar objetos de domínio Scope, FiscalIdentity, Money, Snapshot, AuditRun e Discrepancy. Testar regras antes de UI.
4. Criar portas externas e fake fixtures com o exemplo N001–N005. Implementar upload e auditoria somente demo. Garantir faixa de dados fictícios.
5. Implementar jobs/outbox/inbox, status e worker; simular falha, timeout, retry e reentrega. Criar API e OpenAPI.
6. Construir painel básico com filtros, detalhe e estados. Testar E2E e autorização. Registrar screenshots sintéticas para apresentação.
7. Em paralelo, obter contratos reais (P02/P03). Somente com autorização e fixtures reais anonimizadas, implementar adaptadores e POC. Sem credenciais, manter tarefa bloqueada, não inventar endpoints.
8. Expandir recuperação, aprovação e confirmação, segurança, observabilidade e piloto conforme gates I05–I10.

### Prompt de execução
```
Leia Fiscal_Audit_Implementacao.md e o dossie original. Atue como
engenheiro responsavel pelo Fiscal Audit. Inspecione o repositorio
antes de alterar. Mantenha um monorepo e um produto web, com API,
worker e scheduler Java separados por perfil, RPA Python opcional.
Nao reinstale ferramentas essenciais ja validadas. Nao invente
contratos externos nem use dados ou credenciais reais em demo.
Comece P02 e I01 em modo simulado, sem escrita externa. Crie ADRs,
README, AGENTS.md, contratos internos e testes reproduziveis.
Ao terminar cada etapa, informe arquivos alterados, comandos,
resultados, riscos, evidencias e proximo passo. Declare FASE
CONCLUIDA apenas se todos os criterios de aceite forem comprovados.
Se faltar permissao, contrato ou dado real, registre BLOQUEADA.
Nao avance para operacao real sem autorizacao e POC validada.
```

## 25. Pendências, fontes e decisões abertas

A documentação do dossiê original foi utilizada como base: páginas 2–9 (contexto, ambiente, escopo, integrações e preparação), páginas 13–35 (requisitos, arquitetura, dados, operação e testes). A proposta desta revisão acrescenta topologia de processos, monorepo, perfis de execução, contratos internos, exemplos fictícios, detalhamento de estados e caminho de implementação simulada.

Pendências externas: relatório nacional e SIEG equivalentes, modelos e papéis fiscais, municípios e ERPs, volume mensal, API contratada, autorização e certificado de empresa piloto, confirmação de envio NFS-e nacional, condições de completude, janelas históricas, limites e ambiente de testes. Pendências internas: criação do repositório, escolha do servidor, política LGPD, sizing, aprovação de UX, disponibilidade de armazenamento e cofre, processo de suporte e responsáveis.

Links de referência para revalidar: central SIEG https://integracoes.sieg.com/ ; documentação nacional https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/documentacao-atual/ ; ADN produção https://adn.nfse.gov.br/contribuintes/docs/index.html ; ADN testes https://adn.producaorestrita.nfse.gov.br/contribuintes/docs/index.html ; SEFIN https://sefin.nfse.gov.br/SefinNacional/docs/index ; Domínio https://www.dominiosistemas.com.br/lp-centraldodesenvolvedor-api/ . Não foram feitas chamadas autenticadas nesta revisão. Os links vêm do dossiê e exigem revalidação.

**Próximo passo concreto:** iniciar o repositório em C:\Projetos\FiscalAudit e o scaffold simulado, enquanto o escritório solicita acesso à API SIEG e autorizações fiscais. A primeira demonstração pode usar dados fictícios; a primeira auditoria real só ocorre após contratos, segurança e aceite do piloto.
