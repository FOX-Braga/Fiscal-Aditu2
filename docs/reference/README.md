# Documentação de referência do Fiscal Audit

Documentos-fonte do projeto, preservados sem alteração. São insumos de leitura: as decisões vigentes
devem ser consolidadas em `docs/PROJECT_CONTEXT.md` e nos ADRs (`docs/adr/`), não editadas aqui.

## Inventário

| Arquivo | Documento | Revisão / data | SHA-256 |
|---|---|---|---|
| `Fiscal_Audit_Implementacao.md` | Arquitetura e implementação (fonte em Markdown, com diagramas Mermaid) | Rev. 2.0 — 07/12/2026 | `7C8FF51E52C1AF550583BFE61BF8232682CC1F9697AA21AFECA090F1E4A8257C` |
| `Fiscal_Audit_Implementacao.pdf` | Mesmo conteúdo da Rev. 2.0, diagramado (31 páginas) | Rev. 2.0 — 07/12/2026 | `131505436693BBCF577A42437A1D59E2E0F1DEBEBDB0EF04123F60E8056201A7` |
| `Fiscal_Audit_Dossie_de_Continuidade.pdf` | Dossiê de continuidade. Páginas 1–9: contexto atualizado; a partir da página 10: anexo com a Especificação Técnica v1.0 | Rev. 1.0 — 07/12/2026 | `ABF3BF6AED7C516BBE647C167DE60EB1CA1B88CBD792723583D321D5858E88A3` |
| `Fiscal_Audit_Especificacao_Tecnica.pdf` | Especificação técnica de implementação (25 páginas); texto idêntico ao anexo do dossiê | v1.0 — 07/12/2026 | `54EABBB3285E0D3C6A1E6619CA9B4CFEF6687D61D1DD087C6E9B90431E567D20` |

Origem: pasta Downloads do desenvolvedor; cópias conferidas por SHA-256 contra os originais.
As cópias `Fiscal_Audit_Implementacao.pdf` e `Fiscal_Audit_Implementacao (1).pdf` em Downloads
são idênticas entre si.

## Precedência

1. `CLAUDE.md` (prompt mestre de engenharia), para regras de conduta, fases e formato de entrega.
2. Implementação Rev. 2.0 (`Fiscal_Audit_Implementacao.md`), que é a decisão técnica mais recente.
3. Dossiê de continuidade Rev. 1.0, páginas 1–9 (contexto atualizado).
4. Especificação técnica v1.0 (anexo do dossiê), considerada histórica nos pontos em que foi revista.

Quando PDF e Markdown da Rev. 2.0 diferirem na extração de texto, vale o Markdown. A extração do PDF
desloca os comentários da árvore de diretórios (seção 04) e embaralha a matriz de permissões
(seção 06) e a tabela de testes (seção 20); trata-se de artefato de diagramação, não de conteúdo distinto.

## Divergências identificadas entre os documentos

| # | Tema | Versões em conflito | Tratamento proposto |
|---|---|---|---|
| D01 | Numeração de fases | `CLAUDE.md`: Fase 00–16. Rev. 2.0: P01–P05 (preparação) + I01–I10 (construção). Dossiê: preparação 01–06. Espec. v1.0: 0–10. | Adotar a numeração do `CLAUDE.md` e manter tabela de correspondência em `docs/PROJECT_STATUS.md`. |
| D02 | Ponto de retomada | Dossiê: próxima etapa é validação de APIs, "não começar o front-end". Rev. 2.0: P02 é o ponto de retomada, mas I01 e protótipos de I02/I04 podem avançar em modo simulado. `CLAUDE.md`: começar pela Fase 00. | Prevalece a Rev. 2.0 combinada com o `CLAUDE.md`: Fase 00 agora; descoberta de contratos (P02) em paralelo; nada de integração real. |
| D03 | Prefixo da API | Espec. v1.0: `/v1`. Rev. 2.0: `/api/v1` (ADR-007). | `/api/v1`. |
| D04 | RPO | Espec. v1.0: 24 h. Rev. 2.0 e `CLAUDE.md`: 15 min (ADR-008). | 15 min como meta preliminar, a validar quanto a custo. |
| D05 | Estrutura de módulos | `CLAUDE.md`: `modules/` com 15 módulos (incl. `certificates`, `integrations`, `fiscal-documents`, `discrepancies`, `scheduling`, `notifications`, `shared`), `connectors/` na raiz, `workers/fiscal-worker` e `workers/rpa-worker`, `contracts/{openapi,events,schemas,fixtures}`. Rev. 2.0: `shared-kernel`, `connectors` e `jobs` como módulos, worker/scheduler como perfis do mesmo JAR, `workers/rpa`, `contracts/{internal,external,messages,xsd}`. | Decidir em ADR na Fase 01. O `CLAUDE.md` diz "aproximadamente" e admite perfis compartilhados; a Rev. 2.0 é mais recente e mais enxuta. |
| D06 | Estados de domínio | Dossiê: lista única (`MATCHED`, `MISSING_IN_SIEG`, …). Espec. v1.0: estados em português (`DETECTADA`, `EM_BUSCA`, …). Rev. 2.0: enums separados por agregado (AuditRun, Discrepancy, RecoveryJob, Delivery, Job). | Rev. 2.0; os tipos de divergência (ausente, extra, valor, evento, identidade incerta) ficam como classificação, separada do estado. |
| D07 | Pasta do projeto | Rev. 2.0 e dossiê: `C:\Projetos\FiscalAudit`. Real: `C:\Users\ARQ\Documents\Fiscal Aditu` (contém espaço). | Registrar como pendência na Fase 00: o espaço no caminho é risco para scripts, Maven wrapper e volumes do Docker. |
| D08 | Agente responsável | `CLAUDE.md` e Rev. 2.0 citam Codex e `AGENTS.md`. O desenvolvimento atual usa Claude Code (`CLAUDE.md`). | Manter `AGENTS.md` e `CLAUDE.md` consistentes, sem regras divergentes. |
| D09 | Versão do Spring Boot | Espec. v1.0: "Spring Boot 3.x". Rev. 2.0: "Spring Boot compatível", sem fixar versão. | Verificar a linha suportada vigente na documentação oficial antes de fixar. |
| D10 | Massa de demonstração | `CLAUDE.md`: Empresa A com 1.250 / 1.230 / 1.225 / 25 / 5. Rev. 2.0: cenário N001–N005. | Não conflitam: N001–N005 para testes unitários e de aceite; a massa de 1.250 documentos para a demonstração (Fase 14). |
