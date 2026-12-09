# Fiscal Audit — Frontend (`apps/web`)

Interface web do Fiscal Audit. O modo padrão usa login e empresas reais pela API de acesso.
O [guia de acesso](../../docs/ACCESS.md) descreve como iniciar a API e o Keycloak locais.

## Como rodar

Pré-requisito: Node.js 24 (no Windows deste projeto ele está instalado via `fnm`; um
terminal novo do PowerShell já carrega a versão certa).

```powershell
cd apps/web
npm ci          # instala exatamente as versões do package-lock.json
npm run dev     # abre em http://127.0.0.1:5174
```

O servidor de desenvolvimento escuta só em `127.0.0.1`: nada fica exposto na rede.

| Comando | O que faz |
|---|---|
| `npm run dev` | Servidor de desenvolvimento autenticado, com recarga automática |
| `npm run dev:demo` | Servidor de demonstração em `http://127.0.0.1:5173` |
| `npm run test` | Testes (Vitest + Testing Library) |
| `npm run typecheck` | TypeScript em modo strict |
| `npm run lint` | ESLint |
| `npm run build` | Build de produção autenticado em `dist/` |
| `npm run verify` | Os quatro acima, em sequência; é o que a CI deve rodar |

## Roteiro de teste manual

### Conexão local com o SIEG

O Vite oferece um adaptador temporário apenas em desenvolvimento, em `127.0.0.1`. O navegador recebe apenas o resultado da verificação. O adaptador lê `kv/SIEG` (KV v2), campo `TOKEN_TESTE`, gera um JWT no SIEG e consulta o intervalo de NSUs. Ele descarta o intervalo retornado e não tem operações de envio.

No OpenBao, crie uma política ACL chamada `sieg-local-read` e emita um token de curta duração com essa política.

```hcl
path "kv/data/SIEG" {
  capabilities = ["read"]
}
```

Com o servidor de desenvolvimento anterior parado, rode no PowerShell a partir de `apps/web`:

```powershell
$baoCredential = Read-Host 'Token de leitura do OpenBao' -AsSecureString
$env:FISCAL_AUDIT_LOCAL_BAO_TOKEN = [System.Net.NetworkCredential]::new('', $baoCredential).Password
try { npm run dev:demo } finally { Remove-Item Env:FISCAL_AUDIT_LOCAL_BAO_TOKEN -ErrorAction SilentlyContinue }
```

Abra **Integrações → API direta do SIEG → Testar conexão**. O token de leitura fica no processo local e a chave SIEG permanece no cofre. A consulta precisa de acesso HTTPS a `api.sieg.com`.

### Fluxos de demonstração

1. **Painel** (`/`): seis empresas fictícias. Cada linha tem uma faixa de conciliação: barra em
   escala real (em comum / ausentes / só no SIEG) e um quadrado por nota com problema.
2. Clique na **Empresa Demonstrativa A**: 1.250 no nacional, 1.230 no SIEG, 1.225 em comum,
   25 ausentes (20 confirmadas, 3 em revisão, 2 indisponíveis) e 5 só no SIEG.
3. **Recuperações → Aguardando revisão**: abra uma nota e use **Aprovar envio ao SIEG**. Ela passa
   a "Confirmada no SIEG" com evidência de reconsulta, e os números do painel mudam. A nota
   com assinatura não validada **não** oferece aprovação.
4. **Divergências**: filtre por tipo "Valor divergente" e abra uma nota para ver a diferença.
5. **Auditorias → Inconclusiva**: as empresas C (SIEG incompleto) e E (ADN fora do ar) não têm
   resultado de conciliação, por regra.
6. **Empresas → Empresa D**: bloqueada por certificado expirado.
7. **Histórico → Acesso**: tentativa de acesso negada e registrada.
8. Marque **Simular API fora do ar** na faixa amarela: todas as telas mostram o estado de
   indisponibilidade com "Tentar de novo". **Restaurar dados iniciais** desfaz aprovações.

## Arquitetura

```
src/
├── domain/        schemas Zod (contrato de leitura) e vocabulário de estados
├── api/
│   ├── port.ts    porta FiscalAuditApi: o que as telas podem pedir
│   ├── demo/      adaptador de demonstração (massa fictícia determinística, em memória)
│   ├── context.tsx seleção do adaptador por VITE_DATA_SOURCE (só "demo" por enquanto)
│   └── queries.ts ganchos TanStack Query
├── components/    design system: tokens, ícones próprios, faixa de conciliação, painel lateral
├── pages/         telas
└── lib/           decimal em centavos (BigInt), CNPJ, formatação pt-BR
```

- As telas dependem só da porta `FiscalAuditApi`. Quando o backend expuser `/api/v1`, entra um
  adaptador HTTP com a mesma interface; nenhuma tela muda.
- `VITE_DATA_SOURCE` diferente de `demo` faz a aplicação recusar a inicialização. Ela nunca cai
  silenciosamente para dados fictícios.
- Toda resposta passa pelos schemas Zod, inclusive a massa de demonstração.
- Valores monetários circulam como texto decimal e só são calculados em centavos `BigInt`.
  Nunca `number`.
- Datas exibidas sempre no fuso `America/Sao_Paulo`.
- Fontes IBM Plex servidas pela própria aplicação (sem CDN).

## Design system

| Token | Uso fixo |
|---|---|
| `brand` `#1F5F6B` | Identidade, ações primárias, foco |
| `matched` `#2F7A4F` | Conferido / confirmado |
| `missing` `#B33A3A` | Ausente no SIEG / bloqueio |
| `extra` `#6A4FA3` | Só no SIEG / investigação |
| `review` `#A86A12` | Aguardando revisão humana |
| `neutral` `#5B6870` | Inconclusivo / indisponível |

Cor nunca é o único portador de significado: todo estado tem texto. Ícones desenhados para o
produto (grade de 20 px, traço 1,5). Único movimento automático: a faixa de conciliação ao
carregar; `prefers-reduced-motion` é respeitado.

## Limitações do modo de demonstração

- Sem login: o usuário "Ana Ribeiro (demonstração)", supervisora, é fixo. Keycloak/OIDC entra na Fase 03.
- Sem adaptador HTTP: o backend ainda não expõe `/api/v1`.
- Telas ainda não feitas: login, certificados, documentos fiscais, automações, relatórios,
  usuários e permissões, configurações.
- Pacote JS único de 563 KB (171 KB gzip); dividir por rota quando houver mais telas.
- TanStack Table, React Hook Form, Motion e ECharts, previstos no `CLAUDE.md`, ainda não foram
  necessários; ver ADR-012.
- Sem testes E2E em navegador real (Playwright) nem medição de cobertura ainda.
