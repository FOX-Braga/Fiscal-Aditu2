# ADR-016 — Leitura incremental da fila do ADN por empresa (cursor de NSU)

**Status:** Aceita
**Data:** 10/12/2026

## Contexto

O worker `reconcile-once` lia a fila de distribuição do ADN (`GET /DFe/{NSU}`) inteira, desde o NSU 0, a cada auditoria e a cada tipo de nota. Na rodada da carteira de 10/12/2026:

- uma filial tinha mais de 100.000 documentos na fila: 2.000 páginas em 38 minutos, sem chegar ao fim;
- essa filial nunca terminava, ficava sempre inconclusiva e tomava cerca de 80 minutos por rodada (emitidas e recebidas leem a mesma fila);
- o tempo total da rodada era dominado por reler documentos que já tinham sido lidos.

O NSU é exclusivo e numerado por contribuinte, e `GET /DFe/{NSU}` devolve os documentos depois do NSU informado (contrato em `docs/integrations/README.md`). O CLAUDE.md pede que o cursor não avance antes da persistência segura dos documentos correspondentes.

## Decisão

- **Onde fica o estado:** no banco de acesso (`fiscal_access`), migração `V4__adn_queue_cursor.sql`:
  - `adn_queue_cursor`: maior NSU já gravado por empresa;
  - `adn_document`: cada NFS-e e cada evento de cancelamento da fila da empresa. Para a NFS-e, guarda o XML original sem alteração (GZip), o SHA-256 do XML, a chave, o prestador, o tomador, a competência e a emissão. Os outros eventos não são guardados: o cursor passa por eles.
- **Quem faz o quê:**
  - Antes de cada execução, a API exporta para o worker o arquivo `adn-base.jsonl`, com o cursor e os documentos que podem ser do mês: NFS-e com competência ou emissão no mês, NFS-e que ainda não puderam ser lidas e os cancelamentos dessas NFS-e.
  - O worker junta a base com o que a fila trouxer depois do cursor e grava os documentos novos em `adn-novos.jsonl`, com uma marca `pagina` ao fim de cada página.
  - Depois que o worker termina, a API grava, numa única transação, os documentos até a última marca de página e avança o cursor até ela.
  - O que vier depois da última marca é descartado e será lido de novo. Isso cobre o worker interrompido por tempo e a linha final cortada.
- **Filas grandes avançam aos poucos:** cada execução lê até 2.000 páginas novas e grava o que leu. A empresa fica inconclusiva até a leitura alcançar o fim da fila, mas cada rodada parte de onde a anterior parou.
- **XML ilegível:**
  - Fica guardado com `readable = false` e o XML original.
  - É exportado em toda execução e lido de novo. Se o parser passar a entendê-lo, a linha é atualizada (`UPDATE ... WHERE NOT readable`).
  - Enquanto não for lido, a auditoria da empresa fica inconclusiva, porque a nota pode ser do período.
- **Idempotência:** chave primária `(company_id, nsu)` e `ON CONFLICT`. Repetir a gravação não duplica documentos, e o cursor usa `GREATEST`.
- **Sem cursor:** se a exportação falhar, o worker lê a fila inteira, como antes. Isso é seguro, só mais lento.
- **Separação de responsabilidades:**
  - A API não interpreta XML fiscal: valida os campos das linhas (NSU, categoria, chave alfanumérica, SHA-256, tamanho do XML até 2 MiB) e guarda os bytes.
  - Quem lê o XML é o worker, com o `NfseNacionalParser`, que é seguro contra XXE.
  - O formato dos arquivos está descrito em `AdnQueueFiles` (worker) e `AdnQueueStore` (API).

## Alternativas consideradas

- **Worker gravar direto no PostgreSQL:** descartado. O worker não recebe credenciais do banco; hoje a API remove `FA_ACCESS_DB_PASSWORD` do ambiente do processo filho.
- **Cache em arquivo por empresa:** descartado. O CLAUDE.md define o PostgreSQL como fonte do estado operacional, e um arquivo solto não teria transação junto com o cursor.
- **Ler a fila uma vez para emitidas e recebidas no mesmo processo:** com o cursor, a segunda execução já parte do fim da primeira e lê só o que chegou nesse intervalo. Não foi preciso mudar o fluxo de `AMBAS`.

## Desvios e limitações registrados

- **XML no PostgreSQL (bytea), não no armazenamento de objetos.** A arquitetura prevê S3/MinIO para XML. Nesta etapa, o XML fica no banco de acesso, com o SHA-256 ao lado. A migração para o armazenamento de objetos fica para a Fase 05, mantendo o SHA-256 como referência.
- **Mesma fila para qualquer certificado.** O cursor é por empresa (CNPJ consultado), e não por certificado. Isso segue o contrato de que o NSU é numerado por contribuinte. Se o ADN mostrar que a fila depende da forma de consulta (procuração ou certificado próprio), o cursor precisará incluir essa informação.
- **NFS-e ilegível de qualquer mês mantém a empresa inconclusiva**, porque sem ler o XML não dá para saber a competência dela. A saída é corrigir o parser: a nota é relida a cada execução.
- **Dados reais:** o banco de acesso passa a conter XMLs fiscais reais. Valem as mesmas regras do banco: não expor o PostgreSQL, fazer backup criptografado e definir a retenção (pendente com o escritório, LGPD).

## Consequências

- Depois da primeira leitura completa, cada auditoria lê só o que chegou desde a anterior: segundos, em vez de minutos.
- A primeira auditoria de cada empresa depois da implantação ainda lê a fila inteira, desde o NSU 0, e grava tudo.
- O relatório do worker passa a informar `nsuInicial` e `documentosDaBase` em `ambienteNacional`.
