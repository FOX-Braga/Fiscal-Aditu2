# Architecture Decision Records

| ADR | Título | Status | Origem |
|---|---|---|---|
| ADR-001 | Monólito modular com processos separados; sem microsserviços prematuros | Aceita | Implementação Rev. 2.0, seção 05 |
| ADR-002 | PostgreSQL como fonte de verdade dos estados; broker não substitui banco | Aceita | Implementação Rev. 2.0, seção 05 |
| ADR-003 | Objetos XML imutáveis com hash SHA-256; XML nunca reconstruído | Aceita | Implementação Rev. 2.0, seção 05 |
| ADR-004 | Integrações externas atrás de portas; modo simulado nunca confundido com produção | Aceita | Implementação Rev. 2.0, seção 05 |
| ADR-005 | Acesso web e implantação centralizada | Aceita | Implementação Rev. 2.0, seção 05 |
| ADR-006 | Escrita externa desabilitada por padrão; aprovação humana no piloto | Aceita | Implementação Rev. 2.0, seção 05 |
| ADR-007 | API REST própria sob o prefixo `/api/v1` | Aceita | Implementação Rev. 2.0, seção 05 |
| ADR-008 | RPO alvo preliminar de 15 min e RTO de 4 h | Aceita (meta a validar) | Implementação Rev. 2.0, seção 05 |
| [ADR-009](ADR-009-armazenamento-duplo.md) | Documento recuperado é guardado no cofre próprio e entregue ao SIEG | Aceita | Decisão do responsável, 07/12/2026 |
| [ADR-010](ADR-010-estrutura-do-monorepo.md) | Estrutura do monorepositório, módulos e processos | Aceita | Resolve a divergência D05 |
| [ADR-011](ADR-011-conectores-e-configuracao.md) | Conectores por fornecedor, modos de integração e localização de configuração e segredos | Aceita | Esta revisão |
| [ADR-012](ADR-012-frontend-em-modo-demonstracao.md) | Frontend em modo demonstração antes do backend | Aceita | Pedido do responsável, 08/12/2026 |
| [ADR-013](ADR-013-consulta-local-sieg.md) | Verificação local da API direta do SIEG | Aceita | Pedido do responsável, 08/12/2026 |
| [ADR-014](ADR-014-identidade-e-vinculos-cnpj.md) | Identidade e acesso por CNPJ | Aceita | Pedido do responsável, 08/12/2026 |
| [ADR-015](ADR-015-auditoria-automatica-da-carteira.md) | Auditoria automática da carteira | Aceita | Pedido do responsável, 10/12/2026 |
| [ADR-016](ADR-016-cursor-da-fila-do-adn.md) | Leitura incremental da fila do ADN por empresa | Aceita | Pedido do responsável, 10/12/2026 |
| [ADR-017](ADR-017-conciliacao-multimodelo-e-multifonte.md) | Conciliação de vários modelos fiscais e várias fontes de referência | Proposta | Plano NF-e 55, 11/12/2026 |
| [ADR-018](ADR-018-captura-continua-nfe-distribuicao.md) | Captura contínua da distribuição de NF-e | Proposta (em espera pela D1) | Plano NF-e 55, 11/12/2026 |

As ADR-001 a 008 estão descritas em `docs/reference/Fiscal_Audit_Implementacao.md` (seção 05) e serão
transcritas para arquivos próprios na Fase 01, sem alteração de conteúdo.

Modelo de nova ADR: contexto, decisão, alternativas consideradas, consequências, status e data.
Uma ADR aceita não é editada; uma mudança gera nova ADR que a substitui.
