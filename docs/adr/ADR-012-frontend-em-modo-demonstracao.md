# ADR-012 — Frontend em modo demonstração antes do backend

**Status:** Aceita
**Data:** 08/12/2026

## Contexto

O responsável pelo projeto pediu "algo palpável" antes das fases de backend. Pelo `CLAUDE.md`, o
frontend é a Fase 09 e depende de API, identidade e motor de auditoria. A Rev. 2.0 permite
protótipos em modo simulado antes disso (divergência D02). O risco é a interface virar um
mock descartável ou, pior, apresentar números fictícios como reais.

## Decisão

1. Criar `apps/web` (React 19, TypeScript strict, Vite, Tailwind, Radix, TanStack Query, Zod,
   React Router) operando **exclusivamente em modo demonstração**.
2. As telas falam com uma porta (`FiscalAuditApi`). A massa fictícia fica num adaptador de
   demonstração atrás dessa porta. O adaptador HTTP para `/api/v1` entra quando o backend existir.
3. A massa é determinística, valida contra os mesmos schemas da API, usa CNPJs com prefixo `DEMO`
   (impossíveis de coincidir com empresa real) e segue o cenário obrigatório do `CLAUDE.md`, seção 18.
4. Uma faixa fixa em todas as telas declara o modo demonstração. Qualquer `VITE_DATA_SOURCE`
   diferente de `demo` impede a inicialização.

## Versões (verificadas no registro npm em 08/12/2026)

| Pacote | Escolhida | Motivo |
|---|---|---|
| TypeScript | 6.0.3 | A 7.0 é a mais recente, mas o typescript-eslint 8.75 só aceita `<6.1`. |
| React Router | 7.18.7 | Linha `version-7` mantida (última release em 24/11/2026); a 8.x é recente e não traz nada necessário agora. |
| TanStack Table | não adotado | A 8.x não tem release desde abril de 2025; a 9.x saiu em agosto de 2026. As tabelas atuais são pequenas e usam HTML semântico. Reavaliar com paginação no servidor. |
| Motion, ECharts, React Hook Form | não adotados | Ainda sem necessidade concreta: animação mínima em CSS, sem gráficos além da faixa de conciliação, formulários só de filtro. |

Todas as versões estão fixadas (`save-exact`) e travadas no `package-lock.json`. `npm audit`: 0 vulnerabilidades.

## Consequências

- Há uma interface navegável para validar fluxo e vocabulário com o escritório antes do backend.
- O protótipo **não conclui a Fase 09**: faltam login real, telas administrativas, E2E e
  integração com a API.
- Quando o backend expuser `/api/v1`, os schemas Zod deste frontend viram insumo do contrato
  OpenAPI. Divergências entre os dois devem ser resolvidas no contrato, não nas telas.
