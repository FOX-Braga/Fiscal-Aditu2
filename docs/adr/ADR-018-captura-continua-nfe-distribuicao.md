# ADR-018 — Captura contínua da distribuição de NF-e (NFeDistribuicaoDFe)

**Status:** Proposta, em espera. Pela decisão D1 de 11/12/2026 (só SIEG e SEFAZ), o Fiscal Audit não consulta o `NFeDistribuicaoDFe`; este ADR só vale se a D1 for revista ([plano](../phases/PLANO_NFE55_SIEG_SEFAZ.md)). Não implementado.
**Data:** 11/12/2026

## Contexto

A NT 2014.002 v1.40 tem regras que impedem ler a distribuição só no dia da auditoria, como se faz hoje com o ADN da NFS-e (ADR-015 e ADR-016). A versão foi publicada no Portal Nacional em 03/07/2026; o SHA-256 do PDF oficial é `156dcb17…da029`.

- Os documentos ficam disponíveis por **90 dias** depois da recepção no Ambiente Nacional (rejeição 632).
- O NSU de um novo usuário só é gerado **a partir do primeiro acesso**. Quem fica mais de **60 dias** sem usar o `distNSU` tem a geração interrompida, **sem retroativo** (item 3.4).
- Depois de `cStat 137`, é obrigatório esperar **1 hora**. Fora da sequência do `ultNSU` há bloqueio. A rejeição **656** bloqueia o CNPJ por 1 hora, e uma nova tentativa no intervalo reinicia a contagem (item 3.11.4).
- `consChNFe` e `consNSU` têm limite de **20 por hora**.
- Todas as aplicações que consultam o mesmo CNPJ (14 posições) **precisam seguir a mesma sequência de NSU**. O próprio SIEG pode estar consultando o mesmo CNPJ.

O ADR-015 previu migrar para Quartz ou RabbitMQ "quando houver mais de um tipo de tarefa agendada". A captura contínua é esse segundo tipo.

## Decisão (proposta)

1. **Tarefa própria de captura**, separada da auditoria mensal. Para cada CNPJ autorizado e com certificado compatível (mesmo CNPJ base, ou CPF próprio), ela lê o `distNSU` de várias em várias horas e **nunca antes de `next_allowed_at`**.
2. **Estado no PostgreSQL** (migração V5), no mesmo padrão do ADR-016:
   - cursor por CNPJ consultado: `last_nsu`, `max_nsu`, `next_allowed_at`, `last_status` e `first_access_at`;
   - documentos (`procNFe` ou `resNFe`) e eventos com XML original em GZip e SHA-256.

   O cursor só avança na transação que grava os documentos até a última página completa.
3. **Proteções:**
   - trava por CNPJ (advisory lock), para nunca haver duas leituras da mesma sequência;
   - orçamento de 15 consultas por hora para `consChNFe` e `consNSU`;
   - 656 vira bloqueio registrado, sem nova tentativa antes de 1 hora;
   - 593, 472, 640 e 641 viram erro de configuração, sem repetição;
   - só 108, 109, falhas de rede e 5xx têm retentativa limitada, com backoff e jitter.
4. **Agendamento:** a tarefa começa como um segundo tipo de execução do agendador do ADR-015, com reserva no PostgreSQL. A migração para Quartz fica registrada como desvio, com gatilho objetivo: mais de uma instância da API ou execução fora do processo da API.
5. **Somente leitura:** nenhuma manifestação do destinatário (decisão D2). A tarefa não chama nenhum serviço de evento ou de autorização.
6. **Antes da produção:** confirmar com o SIEG (decisão D5) se ele consome o `NFeDistribuicaoDFe` dos mesmos CNPJs. Se consumir, o Fiscal Audit não liga o `distNSU` para esses CNPJs e usa o SIEG como fonte, para não causar 656 na captura do SIEG.

## Alternativas consideradas

- **Ler a distribuição só na auditoria:** descartado. Perde notas por causa dos 90 dias e da interrupção do NSU.
- **Quartz imediatamente:** adia a entrega e acrescenta tabelas e dependência para dois gatilhos. Fica como evolução com gatilho definido.
- **`consChNFe` em massa:** proibido pela própria NT, que caracteriza esse uso como indevido.

## Consequências

- A API (ou o processo que hospedar o agendador) precisa ficar ligada para a captura acontecer. Uma parada de mais de 60 dias interrompe o NSU.
- Os XMLs reais passam a ser guardados continuamente. A política de retenção (LGPD) precisa da aprovação do escritório antes da produção.
