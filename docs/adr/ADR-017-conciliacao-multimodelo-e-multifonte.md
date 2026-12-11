# ADR-017 — Conciliação de vários modelos fiscais e de várias fontes de referência

**Status:** Proposta. Aguarda aprovação do responsável; não implementada.
**Data:** 11/12/2026

## Contexto

O motor de conciliação (`modules/reconciliation`) foi escrito para a NFS-e:

- `InventoryItem` traz `prestador`, `tomador`, `valorServico` e `valorLiquido`;
- a referência é uma única fonte (ADN), e o destino é o SIEG.

A auditoria da NF-e modelo 55 ([plano](../phases/PLANO_NFE55_SIEG_SEFAZ.md)) precisa de outra estrutura:

- **Mais de uma fonte de referência.** São elas o Ambiente Nacional da NF-e (`NFeDistribuicaoDFe`), as SEFAZ de MS, MT e GO e, eventualmente, o `autXML`. Nenhuma delas cobre sozinha emitidas e recebidas, porque a NT 2014.002 v1.40 não distribui a NF-e ao emitente.
- **Itens de completude diferente.** O destinatário que não manifestou recebe só o resumo (`resNFe`): chave, valor total e situação, sem o XML original.
- **Valor e participantes próprios.** A NF-e tem emitente, destinatário e `vNF`; não tem competência.

Usar os campos da NFS-e para a NF-e (emitente em `prestador`) esconderia o significado dos dados e levaria a erros de leitura no painel e nos relatórios.

## Decisão (proposta)

1. `InventoryItem` passa a ter:
   - `modelo` (`NFSE` ou `NFE55`);
   - `chave` (identidade fiscal);
   - `emissor` e `contraparte`;
   - `dataEmissao`, `competencia` (opcional) e `valorTotal` (BigDecimal);
   - `situacao` (autorizada, cancelada ou denegada);
   - `completude` (`XML_ORIGINAL` ou `RESUMO`) e `sha256` (nulo para resumo).

   Para a NFS-e, um adaptador mantém os nomes atuais (`prestador` = `emissor`, `tomador` = `contraparte`, `valorServico` em atributo próprio). A suíte atual precisa passar **sem alterar nenhuma expectativa**.
2. A conciliação recebe uma **lista de inventários de referência** e um destino. Cada nota guarda as fontes em que foi vista. O XML de recuperação vem só de uma fonte com `XML_ORIGINAL`.
3. A auditoria fica `INCONCLUSIVA` quando:
   - qualquer fonte exigida pelo escopo está incompleta, indisponível, bloqueada (656) ou fora da janela;
   - o escopo não tem nenhuma fonte de referência configurada, como as emitidas sem SEFAZ nem `autXML`.
4. Diferenças novas:
   - `SOMENTE_RESUMO`;
   - `SITUACAO_DIVERGENTE`;
   - `FORA_DA_JANELA` (fonte com janela de 90 ou 180 dias que não cobre o período);
   - `LACUNA_DE_NUMERACAO`, que é só alerta, nunca nota faltante.
5. Uma chave de modelo diferente do escopo é recusada com motivo e nunca é comparada.

## Alternativas consideradas

- **Motor separado para NF-e:** descartado. Duplicaria as regras de completude e de idempotência, que são as mais críticas.
- **Reaproveitar os campos da NFS-e:** descartado pelo risco de interpretação errada.

## Consequências

- Mudança no módulo crítico de negócio: cobertura de pelo menos 90% das linhas e 80% dos branches, com testes de propriedade (a ordem não altera o resultado e uma fonte incompleta nunca fecha).
- O worker e a API passam a gravar `modelo` nos relatórios. Execuções antigas sem o campo são lidas como NFS-e.
