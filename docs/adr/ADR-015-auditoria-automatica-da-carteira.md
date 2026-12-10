# ADR-015 — Auditoria automática da carteira

**Status:** Aceita
**Data:** 10/12/2026

## Contexto

O escritório quer auditar todas as empresas periodicamente (por exemplo, a cada 7 dias) e ver no Painel do gestor quais empresas ficaram com notas que não batem entre o Ambiente Nacional e o SIEG.

Hoje as auditorias são executadas pela própria API do perfil `identity`. A API inicia o worker `reconcile-once` como processo filho e grava o relatório em disco. O worker é somente leitura. Uma vaga única (semáforo) evita duas auditorias simultâneas com o mesmo certificado.

## Decisão

- A agenda fica em `fiscal_access.audit_schedule`, numa linha única com estes campos:
  - intervalo de 1 a 90 dias e horário em Brasília;
  - competência: mês anterior ou mês atual;
  - tipo de nota e base do período;
  - próxima execução.
- Cada rodada é um lote em `audit_batch`, com um item por empresa e tipo de nota em `audit_batch_item`. Cada item guarda a situação, a execução e as contagens de faltantes, divergentes e exclusivas do SIEG.
- A API verifica a agenda a cada minuto, numa thread própria. A execução vencida é reservada por `UPDATE ... WHERE next_run_at = <vencida>`: só quem consegue a reserva dispara o lote.
- Um índice único parcial impede dois lotes `EM_EXECUCAO` ao mesmo tempo.
- Se a API ficar parada, as datas perdidas não se acumulam: roda uma rodada, e a agenda segue em passos do intervalo.
- Os lotes que estavam em execução quando a API parou viram `INTERROMPIDA` na inicialização.
- As empresas são auditadas uma por vez, pela mesma vaga do worker. Assim, auditorias avulsas esperam a vez e recebem 409 com explicação.
- Uma falha numa empresa fica registrada nela e não interrompe o lote.
- Empresas sem certificado utilizável ficam como `IGNORADA`, com o motivo.
- O cancelamento deixa a empresa atual terminar e não inicia as seguintes.
- Só o administrador configura, dispara, cancela e vê a automação, e o backend verifica isso. As escritas exigem CSRF.

## Desvio registrado: Spring/Java em vez de Quartz

O prompt mestre prevê Quartz para o agendamento. Nesta etapa há um único processo de API e uma única agenda. A reserva no PostgreSQL já garante uma execução por data, mesmo com mais de uma instância.

Quartz exigiria um conjunto próprio de tabelas e uma dependência nova para um único gatilho. A migração para Quartz, ou para o worker Java dedicado com RabbitMQ, fica prevista para quando houver mais de um tipo de tarefa agendada ou quando as auditorias saírem do processo da API.

## Consequências

- A automação depende da API estar ligada. Com o OpenBao trancado, os itens falham ou ficam ignorados e aparecem como "sem resultado".
- Uma rodada de 102 empresas com os dois tipos de nota soma cerca de 204 execuções sequenciais e pode levar horas. Enquanto isso, as auditorias avulsas ficam bloqueadas.
