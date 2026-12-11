# Plano — Auditoria de NF-e modelo 55 (SIEG × Ambiente Nacional × SEFAZ MS, MT e GO)

**Situação:** plano aprovado em 11/12/2026. Fase N0 em andamento: leitura documental e diagnóstico do SIEG concluídos (seções 4.1 e 4.2); D1, D2, D3, D5 e D6 decididas; D4 parcial (MS; nenhuma empresa da carteira com NF-e em MT ou GO, seção 4.4). Em 11/12/2026, a pedido do responsável, foi implementada a **pesquisa de NF-e 55 no painel** (seção 6.1): leitura somente do SIEG, sem conciliação com outra fonte.
**Data:** 11/12/2026.
**Pedido do responsável:** fazer, para as notas de produto (NF-e 55), a mesma auditoria que já existe para a NFS-e. As fontes são o SIEG, o Ambiente Nacional da NF-e e as SEFAZ de MS, MT e GO, porque nem toda NF-e procurada aparece no Ambiente Nacional. O certificado de pessoa física (e-CPF) do escritório já está cadastrado.

Este documento segue o `CLAUDE.md`. Contrato não confirmado fica marcado como **[Pendente]**, sem endpoint, campo ou limite inventado. A matriz de contratos da seção 4 deve ser incorporada à [matriz de integrações](../integrations/README.md), seção 4, depois da aprovação. Esse arquivo tem alterações de outra frente ainda não commitadas e não foi modificado agora.

---

## 1. Resumo para decisão

1. **A distribuição nacional da NF-e não funciona como o ADN da NFS-e.** A NT 2014.002 v1.40 (julho de 2026) determina o seguinte:
   - o emitente **não recebe a própria NF-e** pelo `NFeDistribuicaoDFe` (tabela do item 3 e rejeição 641, "NF-e indisponível para o emitente");
   - o destinatário recebe só o **resumo** (`resNFe`) até registrar uma manifestação, que é um evento de escrita na SEFAZ;
   - os documentos ficam disponíveis por **90 dias**;
   - o certificado precisa ter o **mesmo CNPJ base** do CNPJ consultado (rejeição 593) ou o **mesmo CPF** (rejeição 472).

   A NT não prevê consulta por procuração.
2. **O e-CPF do escritório não consulta as NF-e das empresas clientes** pelo Ambiente Nacional. Ele só recebe as notas em que o próprio CPF aparece como ator: destinatário, transportador ou autorizado no `autXML`. A procuração eletrônica, que funcionou no ADN da NFS-e (E2245/`Procuracao`), **não aparece na NT da NF-e**. Pela regra 593, a consulta com o CNPJ de outra empresa seria rejeitada. Isso será confirmado em homologação (fase N0).
3. **Sem a escolha da estratégia de certificados, o Ambiente Nacional da NF-e não entra no MVP.** O SIEG já entra (API oficial confirmada). Das SEFAZ estaduais, a N0 confirmou só a **consulta de protocolo** (situação e cancelamento, até 180 dias, sem XML). Nenhuma das três tem API de download: MT recebe pedido administrativo pelo e-Process, GO tem portal web, MS não publica (seção 4.1).
4. **Consequência para as emitidas (saídas):** nenhuma fonte nacional lista as NF-e que a empresa emitiu. A referência possível vem das SEFAZ estaduais (GO publica um serviço de XML com certificado; MS e MT [Pendente]) ou do `autXML` com o CNPJ do escritório nas notas emitidas daqui para a frente. Até lá, a auditoria de emitidas fica **INCONCLUSIVA** por falta de fonte de referência completa. Ela nunca pode virar "confere" só com o SIEG.
5. **Risco novo:** se o SIEG ou o ERP da empresa já consome o `distNSU` do mesmo CNPJ, uma segunda aplicação fora da mesma sequência de NSU leva ao **bloqueio por consumo indevido (656)** por 1 hora. Isso pode **piorar a captura do próprio SIEG**. É preciso verificar com o SIEG antes de ligar o conector em produção.

### Decisões que só o responsável pode tomar

| # | Decisão | Opções reais |
|---|---|---|
| D1 | Certificado para o Ambiente Nacional da NF-e | **Decidido em 11/12/2026: (c) só SIEG e SEFAZ estaduais.** O Fiscal Audit não consulta o `NFeDistribuicaoDFe` por enquanto. As alternativas (a) e-CNPJ de cada empresa e (b) `autXML` ficam registradas para reavaliação |
| D2 | Manifestação do destinatário (Ciência da Operação) para liberar o XML completo das recebidas | **Decidido em 11/12/2026: manter proibida.** |
| D3 | Portais estaduais sem API (GO, MT e MS) | **Decidido em 11/12/2026: uso manual.** O escritório baixa ou solicita o XML quando a auditoria apontar falta. Sem robô; a fase N6 fica suspensa |
| D4 | Empresas e UFs do piloto | **Parcial em 11/12/2026:** o piloto MS foi indicado pelo responsável (seção 4.3). Para MT e GO não há empresa candidata na carteira (seção 4.4): o responsável precisa indicar uma, se existir |
| D5 | Coordenação com o SIEG | **Respondida pela leitura da D6:** o SIEG consome o `NFeDistribuicaoDFe` com o certificado de cada empresa (seção 4.2). Reforça a decisão D1 |
| D6 | Diagnóstico da captura no SIEG (incluída na N0) | **Autorizado e executado em 11/12/2026, somente leitura** (seção 4.2) |

---

## 2. Como funciona hoje o fluxo nacional da NFS-e (base para o desenho)

Estudo feito no código e na documentação: `CompanyAudits`, `AuditAutomation`, `MonthlyReconciliation`, `AdnInventoryReader`, `SiegClient` e `SiegInventoryReader`, ADR-011, 013, 014, 015 e 016, `docs/HANDOFF_CONCILIACAO_ADN_SIEG.md` e `docs/PROJECT_STATUS.md`.

| Peça | Comportamento atual (NFS-e) | O que se aproveita na NF-e |
|---|---|---|
| Execução | A API (perfil `identity`) dispara o worker `reconcile-once` como processo filho, um por vez (semáforo), somente leitura. O relatório JSON fica em `%USERPROFILE%\FiscalAudit\execucoes`. | O mesmo modelo, com um novo argumento `--fa.reconcile.modelo=NFE55` |
| Automação | `audit_schedule`, `audit_batch` e `audit_batch_item` (ADR-015). Um item por empresa e tipo de nota, com reserva no PostgreSQL. | Item por empresa, **modelo** e papel. A captura contínua da NF-e (90 dias) exige uma agenda própria (seção 5.5). |
| Certificados | Ordem de tentativa: certificado da empresa (legado), `escritorio-pj`, `escritorio-pf` (`CompanyCertificates.OFFICE_SLOTS`). O worker troca de certificado se a primeira página for rejeitada. | Na NF-e, a troca automática **não serve**: a regra é o CNPJ base ou o CPF do certificado. Um certificado errado gera 593 ou 472 e, repetido, pode contar como uso indevido. O certificado é escolhido **antes** da chamada, pelo CNPJ base. |
| Cursor | `adn_queue_cursor` e `adn_document` (V4, ADR-016). O cursor só avança na transação que grava os documentos até a última página completa. | Mesmo padrão, com tabelas próprias para NF-e (seção 5.3) |
| Motor | `ReconciliationEngine` compara por chave. Fonte incompleta gera `INCONCLUSIVA`. As diferenças são `AUSENTE_NO_DESTINO`, `EXCLUSIVO_DO_DESTINO`, `CAMPO_DIVERGENTE` etc. | Reutilizar. `InventoryItem` tem campos de NFS-e (`prestador`, `tomador`, `valorServico`) e precisa ser generalizado (ADR-017) |
| SIEG | `contar-xmls` → `baixar-xmls` (Take 50, 2/min) → confirmação por chave com `baixar-xml`. Completo só se a quantidade recebida for igual à contagem e todos os XMLs forem lidos. HTTP/1.1 obrigatório. | Mesmo leitor com `TipoXml = 1` (NF-e) e contagem pelo campo `NFe` |
| Painel | Auditorias, detalhe nota a nota, totais em BigDecimal, PDF do Fiscal Audit (não é DANFE). NF-e aparece como "não integrado". | Seletor de modelo, colunas por fonte e selo de completude por fonte |

---

## 3. O que o Ambiente Nacional da NF-e entrega e por que faltam notas

Fonte: **NT 2014.002 v1.40** ("Web Service de Distribuição de DF-e de Interesse dos Atores da NF-e (PF ou PJ)"). É a versão vigente: foi publicada no Portal Nacional da NF-e em 03/07/2026 (Documentos → Notas Técnicas, conferido em 11/12/2026). O PDF oficial tem o SHA-256 `156dcb170e205c076a6da86aedf56a04afcec3aef8e373dd7fbf7ccb068da029`, idêntico ao da cópia lida antes.

### 3.1 Quem recebe o quê (item 3 da NT)

| Documento | Emitente | Destinatário | Transportador | Terceiro (`autXML`) |
|---|---|---|---|---|
| NF-e completa (`procNFe`) | **Não** | Sim, só depois da manifestação | Sim | Sim |
| Resumo da NF-e (`resNFe`) | Não | Sim | Não | Não |
| Cancelamento | Não | Sim, mesmo sem manifestação (v1.11) | Sim | Sim |
| Carta de Correção | Não | Sim | Sim | Sim |
| Manifestação do destinatário | Sim | Não | Não | Sim |

O resumo (`resNFe`, item 3.11.1) traz `chNFe`, CNPJ ou CPF do emitente, `xNome`, `IE`, `dhEmi`, `tpNF`, `vNF`, `digVal`, `dhRecbto`, `nProt` e `cSitNFe` (1 autorizada, 2 denegada, 3 cancelada). **Isso basta para o inventário das recebidas** (chave, valor total e situação) sem manifestar. Já a **recuperação do XML original** das recebidas exige a manifestação (decisão D2) ou outra fonte (SIEG, ERP da empresa, portal estadual).

### 3.2 Regras que mudam o desenho

- **Certificado (itens 3.4 e 3.10.2):** PJ é autenticada pelo CNPJ base (8 posições) e pode consultar qualquer estabelecimento com a mesma base. Um CNPJ base diferente gera **593**. PF só consulta o próprio CPF; um CPF diferente gera **472**. A NT não menciona procuração.
- **Janela:** documentos recebidos pelo Ambiente Nacional nos **últimos 90 dias** (`distNSU`, `consNSU` e `consChNFe`). Fora disso, a resposta é a rejeição **632**.
- **NSU não retroativo (item 3.4, v1.10):** um novo usuário só tem NSU gerado a partir do primeiro acesso. Quem fica **mais de 60 dias** sem consultar tem a geração interrompida, também sem retroativo. **A coleta precisa começar cedo e ser contínua.** Ligar o conector só no dia da auditoria perde notas.
- **Lote:** até 50 documentos por resposta (`docZip` em GZip + base64), em ordem crescente de NSU. Retorno `ultNSU`/`maxNSU`; `ultNSU = maxNSU` significa fim da fila.
- **Uso indevido (item 3.11.4):**
  - depois de `cStat 137`, esperar **1 hora**;
  - consultar fora da sequência do `ultNSU` causa bloqueio;
  - `consChNFe` e `consNSU` têm limite de **20 por hora**;
  - a rejeição **656** bloqueia o CNPJ por 1 hora, e uma nova tentativa nesse intervalo **zera o prazo**;
  - várias aplicações do mesmo ator e do mesmo CNPJ (14 posições) **precisam seguir a mesma sequência**.
- **Modelo:** a `consChNFe` rejeita chave com modelo diferente de 55 (**618**). A NFC-e 65 não entra nesta distribuição.
- **Mensagem:** SOAP, método `nfeDistDFeInteresse`, `distDFeInt versao="1.01"`, campos `tpAmb`, `cUFAutor` (opcional), `CNPJ` (alfanumérico desde a v1.40) ou `CPF`, e um destes grupos: `distNSU/ultNSU`, `consNSU/NSU` ou `consChNFe/chNFe`. O pedido tem limite de 10 KB (rejeição 214).

### 3.3 Por que notas procuradas faltam no Ambiente Nacional

Motivos comprovados pela NT:

1. **NF-e emitidas pela própria empresa** não são distribuídas ao emitente.
2. **Notas recebidas há mais de 90 dias** no Ambiente Nacional não podem mais ser baixadas.
3. **Períodos sem coleta:** o NSU não é retroativo no primeiro acesso nem depois de 60 dias parado.
4. **Recebidas sem manifestação:** só o resumo, sem o XML.
5. **Certificado de outro CNPJ base ou e-CPF:** a consulta é rejeitada (593 ou 472). Não é falta de nota.
6. **NFC-e (65):** fora do escopo da distribuição.

**O que a SEFAZ estadual pode acrescentar.** A SEFAZ autorizadora guarda as NF-e que autorizou, emitidas e recebidas por contribuintes do estado. MS, MT e GO são autorizadores próprios, com contingência na SVC-RS. O que foi confirmado na N0:

- **Consulta de protocolo (MOC 7.0, item 5.4):** confirma por chave a situação e os eventos de cancelamento, CC-e e EPEC, até 180 dias da emissão. Não lista notas e não devolve o XML.
- **Download do XML:**
  - GO publica "Arquivo XML dos Documentos Fiscais" (portal com certificado);
  - MT aceita "Solicitação de Arquivo XML" por processo no e-Process;
  - MS não publica.

  Isso **pode** cobrir as emitidas e o período anterior aos 90 dias, mas sem API.

**Nenhuma cobertura está prometida:** o alcance real (período, papéis, formato, acesso do contador, captcha) só será conhecido com o responsável e no piloto.

---

## 4. Matriz de contratos externos — NF-e 55 (verificação de 11/12/2026)

Níveis do `CLAUDE.md`: simulada → documentada → autenticada e testada → autorizada para produção. Nenhuma linha abaixo foi testada com credencial nesta etapa.

| Fornecedor / ambiente | Operação | Método e endpoint | Autenticação e permissão | Campos, paginação e limites | Erros, retry e evidência | Situação |
|---|---|---|---|---|---|---|
| **AN NF-e** produção e homologação | Distribuição por NSU (`distNSU`) | SOAP `nfeDistDFeInteresse`. Produção (Relação de Serviços Web do Portal Nacional, 11/12/2026): `https://www1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx`. Homologação: `https://hom1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx` (sondada pelo `Test-AdnConnection.ps1`: 403 sem certificado; conferir na relação do portal de homologação) | mTLS ICP-Brasil, PF ou PJ, com "Autenticação Cliente" (280–286, 473). Só o CNPJ base ou CPF do certificado (593, 472). Procuração: não prevista | 50 documentos por lote, `ultNSU`/`maxNSU`, 90 dias, espera de 1 h depois do 137 | 656 → esperar 1 h sem tentar; 108/109 → transitório; 593/472/640 → configuração, não repetir. Evidência: NT 2014.002 v1.40, itens 3.4–3.11 | **documentada** |
| AN NF-e | Consulta pontual por NSU (`consNSU`) | Mesmo serviço | Idem | 1 documento, no máximo 20 por hora (somado à `consChNFe`) | 137 = NSU inexistente (descartar). Evidência: item 3.6 | documentada |
| AN NF-e | Consulta por chave (`consChNFe`) | Mesmo serviço | Só destinatário, transportador ou terceiro; o emitente recebe 641 | 1 NF-e, sem eventos, 20 por hora | 217, 632, 640, 641, 653, 654. Evidência: item 3.7 | documentada |
| **SIEG** produção | Contagem | `POST https://api.sieg.com/api/v1/contar-xmls` | JWT (`create-jwt`, `X-Access-Mode: direct`, HTTP/1.1) + `X-API-Key` | `CnpjEmit`/`CnpjDest`, datas. Retorno `{NFe, NFCe, CTe, CFe, NFSe}`. 5/min. Observado: janela de até 4 meses aceita, 12 meses recusada | 429 → backoff. Evidência: integracoes.sieg.com/clientes-sieg/docs/contar-xmls | **autenticada e testada** só para leitura de NFS-e. NF-e [Pendente] |
| SIEG | Lote de XML | `POST .../baixar-xmls` | Idem | `TipoXml = 1` (NF-e, oficial), `Take` ≤ 50, `Skip`, `DataEmissaoInicio/Fim`, `CnpjEmit`/`CnpjDest`, `BaixarEventos`. 2/min. Resposta observada: ZIP | 404 = vazio. Evidência: docs/baixar-xmls | documentada (NF-e) |
| SIEG | XML por chave | `POST .../baixar-xml` | Idem | `ChaveXml` (44), `TipoXml = 1`, `BaixarEventos`. 20/min | Ausente → 400 "Erro no Download" (observado na NFS-e) | documentada (NF-e) |
| SIEG | Eventos | `POST .../baixar-eventos` | Idem | NF-e, NFC-e e CT-e. Corpo (Swagger `docs-fiscais`, `DownloadEventsRequestDto`): `ChaveXml`, `TipoXml`, `TipoEvento`, `CnpjEmit`/`CnpjDest`/`CnpjRem`/`CnpjTom`, `DataInicioEvento`/`DataFimEvento`, `Skip`, `Take` ≤ 50. Retorno: eventos em base64. Limite por minuto não publicado | Códigos 110111, 110112, 110110, 2102xx. Erros: catálogo oficial (400, 401, 404, 405, 429, 500, 503, 504) | **documentada** |
| SIEG | Diagnóstico da captura (leitura) | `GET .../listar?active=` (certificados cadastrados e "tipos de notas ativadas para captura"), `GET .../status?id=` (status da consulta do certificado), `GET .../integracoesDisponiveis` (automações estaduais disponíveis), `POST .../consultar` (automações estaduais cadastradas, por CNPJ/CPF, UF ou login) | Idem | O cadastro de certificado tem `ConsultaNfe`, `DiasRetroativos`, `IntegracaoEstadual` e `UfCertificado`; a automação estadual tem `Uf` e `NfeAtivo`. Formato das respostas [Pendente] | Leitura só com a decisão D6. As rotas de escrita correspondentes (`registrar`, `editar`, `cadastrarAutomacao`, `editarAutomacao`, `habilitar`, `desabilitar`, `deletar`) são **proibidas** | documentada |
| SIEG | Por NSU da nuvem SIEG | `GET .../consultar-nsu`, `POST .../buscar-xmls/nsu` (60/min, `NsuInicial`, `LimiteResultados` ≤ 50), `POST .../baixar-xml/nsu` | Idem | Só os documentos dos **últimos 90 dias** na nuvem SIEG (página da documentação). O Swagger diz que `PrimeiroNsu` é o menor NSU dos "últimos 4 meses" e não confirma os 90 dias. Esse NSU é do SIEG, não da SEFAZ | Evidência: docs/buscar-xmls-nsu e docs/baixar-xml-nsu | documentada. Uso opcional |
| SIEG | Envio, manifestação | `send-xml`, `enviar-xml`, `manifestar-*` | Escrita | — | **Proibidas** neste plano (ADR-006, ADR-011) | fora do escopo |
| **SEFAZ-MS** | Consulta de protocolo | `NfeConsultaProtocolo` versão 4.00. Produção: `https://nfe.sefaz.ms.gov.br/ws/NFeConsultaProtocolo4` (Portal Nacional e sefaz.ms.gov.br). Homologação: `https://hom.nfe.sefaz.ms.gov.br/ws/NFeConsultaProtocolo4` (sefaz.ms.gov.br) | mTLS ICP-Brasil (MOC 7.0, item 5.4.4, grupo A). O MOC não restringe a consulta por ator. **[Pendente]** se a UF aplica restrição própria (teste) | `consSitNFe` (`tpAmb`, `xServ=CONSULTAR`, `chNFe`). Retorno `protNFe`, `retCancNFe` e `procEventoNFe` **somente** com cancelamento, CC-e e EPEC. **Não traz o XML da NF-e.** Até 180 dias da emissão (526, a critério da UF) | 217 (não consta), 226 (UF da chave diferente da UF do serviço), 236/614–619. A página do MS informa troca da cadeia TLS (AC VALID SSL EV) em 18/04/2024 | **documentada** |
| SEFAZ-MS | Download de XML pelo contribuinte | Não localizado. A página lista só consulta por chave em `dfe.ms.gov.br/nfe/consulta/` | — | — | — | desconhecida |
| **SEFAZ-MT** | Consulta de protocolo | Produção (Portal Nacional): `https://nfe.sefaz.mt.gov.br/nfews/v2/services/NfeConsulta4?wsdl`. Homologação [Pendente] | Mesmo contrato do MOC 7.0, item 5.4 | Idem MS | Idem MS | **documentada** |
| SEFAZ-MT | Arquivo XML | Pedido administrativo: formulário "NF-e – NFC-e e CT-e – Solicitação de Arquivo XML" no e-Process (página de formulários da SEFAZ-MT). **Não é API nem download imediato** | Processo no e-Process. Acesso pelo contribuinte ou contabilista com certificado (notícia da SEFAZ-MT) | Prazo e formato de entrega [Pendente] | — | documentada (existência) |
| **SEFAZ-GO** | Consulta de protocolo | Produção (Portal Nacional): `https://nfe.sefaz.go.gov.br/nfe/services/NFeConsultaProtocolo4?wsdl`. Homologação [Pendente] | Mesmo contrato do MOC 7.0, item 5.4 | Idem MS | Idem MS | **documentada** |
| SEFAZ-GO | Arquivo XML dos documentos fiscais | Portal web `https://nfeweb.sefaz.go.gov.br/nfeweb/sites/nfe/consulta-publica/principal`, listado em goias.gov.br/economia/documentos-fiscais sob "Consultas e Serviços com uso de Certificado Digital". **Não é API.** O navegador interno não conseguiu abrir o portal em 11/12/2026 | Certificado digital (pelo título da seção). Acesso do contador, captcha e termos **[Pendente]** | [Pendente] | [Pendente] | documentada (existência) |
| SVC-RS (contingência de MS, MT e GO) | Consulta de protocolo de NF-e autorizada em contingência | `https://nfe.svrs.rs.gov.br/ws/NfeConsulta/NfeConsulta4.asmx` (Portal Nacional) | Idem | Idem. Escolha do autorizador pelo `tpEmis` da chave (7 = SVC-RS) | Idem | documentada |

### 4.1 Evidências da N0 — leitura documental (11/12/2026)

Nesta etapa não houve chamada a serviço fiscal com certificado. Os documentos oficiais foram baixados do Portal Nacional da NF-e (TLS validado pelo Windows), lidos fora do repositório e não versionados.

| Documento oficial | Publicação | SHA-256 do PDF | O que confirmou |
|---|---|---|---|
| NT 2014.002 v1.40 (`NFeDistribuicaoDFe`) | 03/07/2026 | `156dcb17…da029` | É a versão vigente. Mesmo arquivo da seção 3 |
| MOC 7.0 (Manual de Orientação ao Contribuinte, versão 7.00, novembro de 2020) | vigente na lista de Manuais | `f664dcf9…2dd2ad1` | Item 5.4, `NfeConsultaProtocolo`: entrada só pela chave; retorno com protocolo e só os eventos de cancelamento, CC-e e EPEC; prazo de 180 dias da emissão (526, a critério da UF); 226 se a UF da chave for diferente da UF do serviço. Sem restrição por ator no texto do MOC |
| NT 2015.002 v1.41 | 26/08/2016 | `2a64d979…5ce16` | Origem da limitação a 180 dias e do retorno reduzido a cancelamento, CC-e e EPEC |
| NT Conjunta 2025.001 (CNPJ alfanumérico) | 08/05/2025 | `671d546b…cf964` | DV da chave: cada caractere vira o código ASCII menos 48 e então se aplica o módulo 11; letras só nas posições do CNPJ |
| NT 2023.002 v1.02 | 27/10/2026 | `e375b487…58202` | Elimina o serviço de inutilização só no AC, BA e SP (Ajustes SINIEF 38 e 40/2026). MS, MT e GO não são afetados |
| NT 2026.011 v1.00 (eventos da Reforma Tributária) | 07/12/2026 | `d74a49a2…e545196` | Novos tipos de evento (112xxx, 211xxx, 212xxx). O leitor de eventos deve guardar tipos desconhecidos sem falhar e sem tratá-los como cancelamento |
| NT 2020.001 v1.60 (manifestação do destinatário) | 23/04/2026 | `f610878a…3efe46` | Baixada para a decisão D2. Leitura detalhada pendente |
| Relação de Serviços Web (página do portal) | consultada em 11/12/2026 | — | MS, MT e GO são autorizadores próprios. A contingência das três é a SVC-RS. Distribuição do Ambiente Nacional: `NFeDistribuicaoDFe` 1.00 em `www1.nfe.fazenda.gov.br` |
| SIEG: Swagger `docs-fiscais` e catálogo de erros | página dos erros modificada em 10/06/2026 | — | Campos de `baixar-eventos`, `TipoXml` 1 = NF-e e rotas de diagnóstico da captura (certificados e automações estaduais) |

**Fatos novos que mudam o plano:**

1. **A consulta de protocolo nas SEFAZ confirma situação e eventos, mas não entrega o XML da NF-e.** Ela serve para `SITUACAO_DIVERGENTE` e para confirmar cancelamentos de notas com até 180 dias. Ela **não recupera** nota faltante.
2. **Nenhuma das três SEFAZ oferece API de download.** MT recebe pedido administrativo de arquivo XML pelo e-Process. GO tem um portal web com certificado. MS não tem download publicado. Fonte estadual automatizada só seria possível por RPA no portal de GO (decisão D3), e o portal ainda precisa ser avaliado.
3. **O próprio SIEG captura NF-e por certificado e por "automação estadual"** (campos `ConsultaNfe`, `DiasRetroativos`, `IntegracaoEstadual`, `UfCertificado`; automação com `Uf` e `NfeAtivo`). A hipótese mais barata para as faltas no SIEG passa a ser **configuração de captura** por empresa, como já se viu na NFS-e (empresas sem captura configurada). A decisão D6 libera a conferência somente leitura.

### 4.2 Diagnóstico somente leitura da captura no SIEG (D6, 11/12/2026)

Rotas lidas: `listar` (ativos e inativos), `status` (um por certificado da carteira), `integracoesDisponiveis` e `consultar` (UF = MS, MT e GO). Nenhuma rota de escrita foi chamada.

- A chave do SIEG foi lida do OpenBao só em memória.
- As respostas foram gravadas com os campos sensíveis redigidos, fora do repositório, na pasta local `FiscalAudit\diagnostico-sieg` do perfil do usuário.
- Este documento traz só números agregados.

| Medida | Resultado |
|---|---|
| Empresas na carteira (banco local) | 78, com 67 raízes de CNPJ |
| Raízes da carteira com certificado cadastrado no SIEG | 39 de 67. **28 raízes não têm certificado no SIEG.** Para elas, o SIEG não captura NF-e na SEFAZ; a nota só chega ao SIEG por envio de terceiros |
| Certificados ativos da carteira no SIEG | 42: 37 com UF 50 (MS) e 5 com UF 35. Consulta noturna ligada em 39 |
| Certificados vencidos (`DataExpira`) | 5. Em 4, o status da NF-e diz "Certificate…Expired": a captura está parada |
| Certificados que vencem em até 60 dias | 23 |
| Último status da NF-e por certificado (`status`, texto livre) | 34 com `137 – Nenhum documento localizado`, 3 com **`656 – Consumo indevido`**, 4 com certificado vencido e 1 sem consulta. Em 26 há um NSU registrado |
| Integrações estaduais oferecidas pelo SIEG (`integracoesDisponiveis`) | NF-e disponível por certificado em **MS, MT e GO**, além de outras UFs |
| Automações estaduais cadastradas (`consultar`, UF = MS, MT e GO) | Resposta HTTP 404 sem corpo nas três UFs. Pelo catálogo de erros, o 404 significa nada localizado: **o escritório não tem automação estadual cadastrada** (inferência, a confirmar no painel do SIEG) |

**O que isso muda:**

1. **D5 respondida.** Os códigos 137 e 656 são do `NFeDistribuicaoDFe`. Logo, o SIEG já consulta a distribuição do Ambiente Nacional com o certificado de cada empresa. Se o Fiscal Audit consultasse os mesmos CNPJs, os dois sistemas disputariam a mesma sequência de NSU, com risco de 656. A decisão D1(c) evita isso.
2. **As causas prováveis das NF-e faltantes no SIEG são de configuração**, e o painel pode mostrá-las por empresa:
   - empresa sem certificado no SIEG;
   - certificado vencido ou perto de vencer;
   - 656 recorrente;
   - nenhuma automação estadual de MS, MT ou GO.
3. **A "busca no estado" que o escritório quer já existe no SIEG** como integração estadual de NF-e para MS, MT e GO. Ligar essa integração é uma ação do escritório no SIEG. **O Fiscal Audit não cadastra automação nem certificado no SIEG** (rotas de escrita proibidas). O plano passa a recomendar que o escritório avalie ligá-la numa empresa piloto, e a captura nova seria medida pela auditoria NF-e (SIEG × SEFAZ).
4. O texto da rota `status` não tem contrato estruturado. O adaptador vai extrair o código `cStat`, o NSU e a data por expressão regular tolerante e guardar o texto original redigido. Qualquer formato desconhecido vira "status não interpretado", nunca "ok".

### 4.3 Teste autenticado somente leitura de NF-e no SIEG — piloto MS (11/12/2026)

- **Empresa:** "piloto MS", indicada pelo responsável em 11/12/2026. O nome e o CNPJ ficam só no banco local.
- **Situação no SIEG:** certificado ativo, com UF 50. A última consulta de NF-e do próprio SIEG terminou em 656.
- **Período:** emissão de 01/11/2026 a 30/11/2026.
- **Rotas:** `contar-xmls` (uma vez filtrando por `CnpjEmit` e outra por `CnpjDest`) e `baixar-xmls` com `TipoXml = 1`, `Take = 5`, `Skip = 0` e `BaixarEventos = false` (uma vez em cada direção).
- **Guarda:** os XMLs ficaram fora do repositório, na pasta local de diagnóstico.

| Verificação | Resultado |
|---|---|
| `contar-xmls` por `CnpjEmit` | HTTP 200. `NFe` = 902. A resposta também traz `NFCe`, `CTe`, `CFe`, `NFSe` e `CountEvent` |
| `contar-xmls` por `CnpjDest` | HTTP 200. `NFe` = 237 |
| Formato de `baixar-xmls` com `TipoXml = 1` | HTTP 200 com **corpo binário ZIP** (não JSON), 5 XMLs em cada direção |
| Conteúdo | Os 10 XMLs são `nfeProc` versão 4.00 com `protNFe` (`cStat` 100) e assinatura, chave de 44 posições, modelo 55, UF 50, `tpEmis` 1 e `vNF` legível como decimal. Para cada XML foi calculado o SHA-256 |
| Coerência do filtro | Nos 5 XMLs por `CnpjEmit`, o emitente é a empresa. Nos 5 por `CnpjDest`, a empresa é o destinatário |
| Nota em duas direções | As 5 amostras filtradas por `CnpjDest` também têm a própria empresa como emitente, como na nota de entrada emitida pela própria empresa. Uma delas aparece nas duas listas, com o mesmo SHA-256 |

**Consequências para o desenho:**

1. O SIEG serve como fonte do XML original de NF-e 55 com protocolo. A N3 (SIEG para NF-e) passa de "documentada" para **"autenticada e testada"** na leitura.
2. O inventário deduplica pela chave de acesso. A mesma NF-e pode aparecer como emitida e como recebida, e conta uma vez por escopo, com a direção registrada.
3. O leitor de `baixar-xmls` aceita corpo ZIP binário, como o `SiegClient` já faz (assinatura `PK`), com os limites contra ZIP bomb já existentes.
4. Com 902 emitidas por mês nessa empresa, a leitura completa de um mês leva cerca de 19 páginas de 50 notas a 31 s por página, ou seja, uns 10 minutos por direção. A auditoria NF-e precisa de agendamento e de checkpoint por página, como já acontece na NFS-e.

**Pendências documentais que continuam abertas:**

- URLs de homologação da consulta de protocolo de MT e GO.
- Formato das respostas das rotas de diagnóstico do SIEG.
- Avaliação do portal de GO (acesso do contador, captcha, termos).
- Prazo e formato da solicitação de XML de MT.
- Leitura detalhada da NT 2020.001 (D2).

### 4.4 Busca de pilotos de MT e GO na carteira (11/12/2026, somente leitura)

Pedido do responsável: achar, pelo nome e CNPJ do banco local, empresas de MT e GO e repetir o teste da seção 4.3.

- **Método:** a UF de cada empresa saiu das chaves de 50 posições das NFS-e nos relatórios locais (35 empresas). Para as outras 43, foi lida no SIEG **uma** NF-e emitida por empresa (`baixar-xmls`, `TipoXml = 1`, `Take = 1`, emissão de setembro a novembro de 2026), e a UF veio dos 2 primeiros dígitos da chave. Nenhuma rota de escrita foi chamada. A lista temporária com CNPJs ficou fora do repositório e foi apagada depois do uso.
- **Resultado:**
  - pelas NFS-e: 34 empresas em MS e 1 em SP;
  - pelas NF-e: 4 empresas emitem em MS; as outras 39 responderam HTTP 404 (nenhuma NF-e emitida no SIEG no período);
  - certificados no SIEG (seção 4.2): 37 com UF 50 (MS) e 5 com UF 35 (SP); nenhum de MT ou GO.
- **Conclusão:** nenhuma empresa da carteira tem NF-e emitida em MT ou GO, nem certificado dessas UFs no SIEG. **Não há piloto de MT ou GO para testar.** Notas de fornecedores de MT e GO podem aparecer como recebidas pelas empresas de MS; a pesquisa do painel mostra a UF de emissão de cada nota (pela chave). O teste de MT e GO depende de o responsável indicar uma empresa dessas UFs, se houver.

---

## 5. Desenho proposto

### 5.1 Identidade fiscal e domínio (módulo `fiscal-documents`)

- `ChaveNfe`: 44 posições.
  - Valida cUF, AAMM, CNPJ ou CPF do emitente (com o CNPJ alfanumérico conforme a NT, a confirmar), **modelo 55**, série, número, tpEmis, cNF e DV.
  - Chave com modelo diferente de 55 é recusada com motivo: NFC-e 65 é outro escopo.
- `NfeDocument` (record) com emitente, destinatário, `dhEmi`, `tpNF`, `vNF`, `vProd`, `vICMS`, `vIPI`, `vDesc`, `vFrete`, `cStat` e `nProt` do protocolo, situação e SHA-256 do XML original.
  - Todos os valores em **BigDecimal**, lidos do texto do XML com `new BigDecimal(String)`, nunca de `double`.
- `NfeParser` com `SecureXml` (sem DTD, XXE ou XInclude) e `CompressedPayloads` (limites contra zip bomb). Lê:
  - `nfeProc`/`procNFe`: NF-e completa com protocolo;
  - `resNFe`: resumo, marcado como `RESUMO`, sem XML original da NF-e;
  - `procEventoNFe` e `resEvento`: 110111 cancelamento, 110112 cancelamento por substituição, 110110 CC-e e 2102xx manifestação.
- `NfeScope`: papel `EMITIDAS` (emitente = empresa) ou `RECEBIDAS` (destinatário = empresa), e base `EMISSAO` (`dhEmi` no fuso do escritório). A NF-e não tem competência própria. A "entrada" pela data de recebimento da mercadoria fica fora do MVP.
- **O XML nunca é reconstruído.** Resumo é resumo: não vale como XML recuperado e não pode ser enviado ao SIEG.

### 5.2 Motor de conciliação (módulo `reconciliation`) — ADR-017

- Generalizar `InventoryItem` para um item fiscal com:
  - `modelo` (NFSE ou NFE55);
  - `chave`, `emissor` e `contraparte`;
  - `dataEmissao`;
  - `valorTotal` (BigDecimal);
  - `situacao`;
  - `completude` do item (`XML_ORIGINAL` ou `RESUMO`);
  - `sha256`.

  A NFS-e continua mapeando prestador e tomador sem mudança de comportamento, com regressão coberta pelos testes atuais.
- A conciliação aceita **várias fontes de referência**: Ambiente Nacional, SEFAZ-UF e outras. A união das referências é comparada ao SIEG. Cada item guarda as fontes em que foi visto e a origem do XML.
- Regras de completude:
  - **qualquer fonte exigida pelo escopo que esteja incompleta, indisponível, bloqueada por 656 ou fora da janela de 90 dias deixa a auditoria `INCONCLUSIVA`**;
  - quantidade igual não prova igualdade: a comparação é sempre por chave;
  - emitidas sem fonte de referência configurada ficam `INCONCLUSIVA` com o motivo "sem fonte de referência para emitidas".
- Novas diferenças:
  - `SOMENTE_RESUMO` (a nota existe na referência, mas só há resumo);
  - `SITUACAO_DIVERGENTE` (cancelada numa fonte e autorizada na outra);
  - `FORA_DA_JANELA_AN` (mês com dias além de 90, sem outra fonte).
- Diferenças mantidas: `CAMPO_DIVERGENTE` (para `vNF` e participantes) e `EXCLUSIVO_DO_DESTINO`. Nota só no SIEG fica em investigação e **nunca é excluída**.
- **Lacunas de numeração** nas emitidas (série e número no SIEG): viram **alerta para revisão humana**, nunca "nota faltante". A chave não pode ser montada a partir do número, porque o cNF é aleatório. Inutilizações conhecidas explicam a lacuna.

### 5.3 Persistência (Flyway, banco `fiscal_access`, migração `V5__nfe_distribution.sql`)

Seguindo o ADR-016:

- `nfe_dist_cursor`, por CNPJ consultado (14 posições), que é a unidade de sequência do NSU segundo a NT. Campos:
  - `company_id`, `cnpj_consultado`, `cert_holder` (CNPJ base ou CPF, não o thumbprint);
  - `last_nsu`, `max_nsu`;
  - `next_allowed_at` (respeita 1 h depois do 137 ou do 656);
  - `last_status`;
  - `first_access_at` (prova de que a coleta começou e de quando);
  - `updated_at`.
- `nfe_document` (`company_id`, `nsu` quando houver, `chave` char(44) com CHECK de modelo 55):
  - `kind` (`PROC_NFE` ou `RES_NFE`), `role` (`EMITIDA` ou `RECEBIDA`) e `source` (`AN`, `SIEG`, `SEFAZ_MS`, `SEFAZ_MT`, `SEFAZ_GO`);
  - `vnf numeric(15,2)`, `dh_emi timestamptz`, `c_sit`;
  - `xml_gzip` e `xml_sha256` (o mesmo CHECK de hash da V4);
  - `readable`, `read_error` e `stored_at`;
  - únicos `(company_id, source, nsu)` e `(company_id, chave, kind, source)`.
- `nfe_event` (`chave`, `tp_evento`, `n_seq_evento`, `dh_evento`, XML e SHA-256), único `(chave, tp_evento, n_seq_evento)`.
- Mais regras:
  - o cursor só avança na **mesma transação** que grava os documentos até a última página completa;
  - idempotência por `ON CONFLICT`, com `GREATEST` no cursor;
  - o worker **não** recebe a senha do banco: continua o modelo de arquivos `*-base.jsonl` e `*-novos.jsonl`.
- Desvio já registrado no ADR-016: o XML fica em `bytea` até a migração para o armazenamento de objetos (Fase 05). A retenção dos XMLs reais está **pendente de aprovação** do escritório (LGPD).

### 5.4 Conectores (portas e adaptadores)

- `connectors/nfe-an`: cliente SOAP do `NFeDistribuicaoDFe` com mTLS.
  - Reaproveita `StoredCertificate` e `WindowsCertificateStore` e o prazo até o último byte (`sendWithin`).
  - Escolhe o certificado **antes** da chamada:
    - CNPJ consultado com o mesmo CNPJ base de um e-CNPJ cadastrado;
    - ou o CPF do e-CPF, só para os documentos do próprio CPF.
  - Nunca tenta "o próximo certificado" depois de 593 ou 472.
  - Lê `distNSU` até `ultNSU = maxNSU`. Depois do 137 grava `next_allowed_at = agora + 1 h` (com folga).
  - No 656, para a empresa, registra o `ultNSU` devolvido e não tenta por 1 h.
  - `consChNFe` e `consNSU` têm orçamento de **15 por hora por CNPJ**, abaixo do limite de 20.
  - Uma trava por CNPJ (advisory lock no PostgreSQL) impede duas leituras paralelas da mesma sequência.
- `connectors/sieg`: `TipoXml = 1` e contagem pelo campo `NFe` de `contar-xmls`. Reaproveita o ritmo por rota (31 s, 13 s, 3,1 s) e as regras de completude já existentes. Acrescenta `baixar-eventos` depois de confirmar os campos no Swagger.
- `connectors/sefaz-uf`: porta `ConsultaSituacaoNfe` por UF. O contrato é o do MOC 7.0, item 5.4, e as URLs de produção de MS, MT e GO estão confirmadas (seção 4.1).
  - A UF vem da chave (50 MS, 51 MT, 52 GO). O `tpEmis` 7 leva à SVC-RS.
  - Serve só para situação e eventos (cancelamento, CC-e, EPEC) de notas com até 180 dias. **Não recupera XML.**
  - Somente consulta: **nunca** autorização, evento, inutilização ou manifestação.
  - Real só depois do teste autenticado em homologação. Antes disso, só adaptador `fake`.
- `workers/rpa-worker` (Python e Playwright), **somente se D3 for aprovada**: download de XML no portal de GO, sem contornar captcha ou MFA, com evidências sanitizadas e verificação do CNPJ na tela. Em captcha ou MFA, encaminha para intervenção humana.
- Modos `fake`, `sandbox` e `production` e travas `*_READ_ENABLED`, `*_WRITE_ENABLED` e `FA_EXTERNAL_*` do ADR-011. **Todas as escritas ficam desligadas.**

### 5.5 Execução e automação

- **Captura contínua, separada da auditoria.** Por causa dos 90 dias e da regra dos 60 dias, uma tarefa agendada lê o `distNSU` de cada CNPJ autorizado em intervalos de algumas horas, nunca antes de `next_allowed_at`. Com 78 empresas, a leitura é sequencial e leve (50 documentos por chamada).
  - Começa por extensão do agendador do ADR-015 com um tipo de tarefa novo.
  - O ADR-015 prevê migrar para Quartz ou RabbitMQ "quando houver mais de um tipo de tarefa agendada". Essa condição passa a valer, e o ADR-018 decide se a migração acontece agora ou fica registrada como desvio.
- **Auditoria mensal:** o mesmo `reconcile-once`, com `modelo=NFE55`.
  - Lê a base persistida do Ambiente Nacional (sem chamar o AN na hora), o SIEG e, quando configurada, a SEFAZ-UF.
  - O lote da automação ganha a dimensão **modelo**.
- **Retentativas:** limitadas, com backoff exponencial e jitter, só para falhas transitórias (rede, 5xx, 108/109).
  - Rejeições de regra (593, 472, 640, 641, 632) não são repetidas.
  - O 656 nunca é repetido antes de 1 hora.
- **Memória (4 GB):** uma empresa por vez, sem paralelismo novo. Maven com `JAVA_TOOL_OPTIONS='-Xss512k -XX:+UseSerialGC -Xmx384m'`.

### 5.6 Painel

- Seletor **Modelo**: NFS-e ou NF-e 55, em Auditorias, Automações e no detalhe.
- Detalhe da NF-e com:
  - colunas por fonte (AN, SIEG, SEFAZ-UF) e selo de completude por fonte, com o motivo;
  - situação (autorizada, cancelada, denegada);
  - "Somente resumo" e "Fora da janela de 90 dias";
  - eventos (cancelamento, CC-e);
  - totais de `vNF` em BigDecimal;
  - filtros como os da NFS-e.
- Integrações: certificado exigido por empresa, com o aviso "o e-CPF do escritório não consulta NF-e de empresas". Mostra o estado da coleta contínua: último NSU, próxima consulta permitida e bloqueios 656.
- Relatório PDF do Fiscal Audit para NF-e. Não é DANFE e não reconstrói documento.
- Nenhum botão sem efeito. Manifestação e envio ao SIEG não aparecem.

---

## 6. Fases, critérios de aceite e testes

As fases são sequenciais. Cada uma termina com o relatório do `CLAUDE.md`, seção 28, e espera autorização para a seguinte.

### N0 — Decisões e confirmação de contratos (sem código de produção)

- **Tarefas:**
  - Responsável: decisões D1 a D5.
  - Ler o MOC e as NT do `NfeConsultaProtocolo4`, a "Relação de Serviços Web", o Swagger do SIEG (`baixar-eventos`) e as páginas de MT e GO, que precisam ser abertas no navegador do responsável por causa da cadeia TLS.
  - Teste somente leitura em **homologação** do `NFeDistribuicaoDFe`, com autorização, para confirmar: e-CPF com `CNPJ` de empresa resulta em 593 ou 472? e-CNPJ da própria empresa recebe 137 ou 138? Formato real do `retDistDFeInt`.
  - Teste somente leitura do SIEG: `contar-xmls` e uma página de `baixar-xmls` com `TipoXml = 1` para uma empresa piloto.
  - Diagnóstico somente leitura da captura no SIEG (D6): `listar`, `status`, `integracoesDisponiveis` e `consultar`. O resultado fica fora do repositório, sem CNPJ nem dado de certificado na documentação.
  - Consulta de protocolo em homologação, em MS, MT ou GO, com uma chave de teste, para confirmar se a UF restringe a consulta por ator.
  - **Estado em 11/12/2026:**
    - concluído: leitura documental (seção 4.1), ADR-017 e ADR-018 redigidos como propostas, decisões D1, D2, D3, D5 e D6, e diagnóstico do SIEG (seção 4.2);
    - teste SIEG NF-e somente leitura feito no piloto MS (seção 4.3);
    - busca de pilotos MT e GO feita (seção 4.4): nenhuma empresa candidata na carteira;
    - pendente: a consulta de protocolo em homologação.
- **Aceite:** matriz da seção 4 atualizada com evidência e data, e cada linha classificada. Decisões D1 a D5 registradas. ADR-017 (modelo genérico no motor) e ADR-018 (captura contínua e agendamento) redigidos.
- **Bloqueios:** dependem do responsável (certificados por canal seguro, nunca pelo chat, e autorizações).

### N1 — Domínio NF-e

- `ChaveNfe`, `NfeDocument`, `NfeParser` e `NfeScope`.
- **Testes:**
  - unitários com fixtures **fictícias** versionadas (`procNFe`, `resNFe`, `procEventoNFe`, `resEvento`, chave com DV inválido, modelo 65, CNPJ alfanumérico);
  - XXE, DTD e zip bomb;
  - BigDecimal (escala e arredondamento);
  - propriedade: a ordem dos documentos não altera o resultado.
- **Aceite:** cobertura de pelo menos 90% das linhas e 80% dos branches do módulo. Nenhum dado real nas fixtures.

### N2 — Conciliação generalizada

- ADR-017 implementado. Toda a suíte atual da NFS-e passa sem alteração de expectativa.
- **Testes:**
  - fonte incompleta, 656 ou fora da janela nunca fecha;
  - `SOMENTE_RESUMO`;
  - `SITUACAO_DIVERGENTE`;
  - documento de outra empresa nunca entra no inventário;
  - repetir a auditoria não duplica.
- **Aceite:** 100% das divergências conhecidas na massa controlada detectadas.

### N3 — SIEG para NF-e (somente leitura)

- Leitor de NF-e emitidas e recebidas, com eventos.
- **Testes de contrato:** WireMock com as respostas observadas (envelope, ZIP, 404, 400 "Erro no Download", 429 e 401 com renovação do JWT).
- **Aceite:** completo só com a quantidade igual à contagem e todos os XMLs lidos. Primeira leitura real autorizada de uma empresa piloto registrada na matriz sem dados identificáveis.

### N4 — Ambiente Nacional da NF-e (suspensa: D1 = só SIEG e SEFAZ)

- Conector SOAP, cursor V5, trava por CNPJ, orçamento de consultas e captura contínua.
- **Testes:**
  - WireMock com 137, 138, 656 com `ultNSU`, 593, 472, 108, lote de 50, `docZip` inválido, conexão encerrada e página cortada;
  - PostgreSQL descartável: cursor não avança sem gravar, repetição não duplica, `next_allowed_at` respeitado;
  - propriedade: nunca duas consultas `distNSU` simultâneas para o mesmo CNPJ.
- **Aceite:**
  - nenhum caminho de código chama de novo antes de 1 h depois do 137 ou do 656 (teste com relógio injetado);
  - leitura real autorizada em homologação, depois em produção para o piloto, somente leitura;
  - **verificação com o SIEG (D5) concluída antes da produção.**

### N5 — SEFAZ por UF (MS primeiro; MT e GO conforme N0)

- Consulta de situação por chave para confirmar cancelamentos e divergências de situação, só com contrato confirmado.
- **Testes:** WireMock com fixtures fictícias de retorno.
- **Aceite:** consulta somente leitura. Ausência de contrato confirmado mantém o adaptador em `fake`, marcado no painel.

### N6 — Portais estaduais de download (suspensa: D3 = uso manual)

- Avaliação de termos, captcha e acesso do contador.
- RPA para GO, se permitido, com encaminhamento humano em captcha ou MFA.
- **Aceite:** XML baixado validado (assinatura e chave), SHA-256 gravado, CNPJ conferido. Nenhum contorno de controle.

### 6.1 Pesquisa de NF-e 55 no painel — implementada em 11/12/2026 (fatia de N1, N3 e N7)

Pedido do responsável: "implemente a pesquisa das nf-e 55 no painel". Foi feita uma fatia vertical, **somente leitura e só com o SIEG**. A conciliação com as SEFAZ (N2 e N5) continua pendente: a consulta de protocolo ainda não foi testada em homologação.

- **Domínio** (`modules/fiscal-documents`): `ChaveNfe` (44 posições, CNPJ alfanumérico, DV da NT 2025.001), `NfeDocument`, `NfeEvento` e `NfeParser`, com XML protegido contra XXE. A situação vem do protocolo (`cStat` 100/150 autorizada; 110/205/301/302/303 denegada) e dos eventos 110111/110112 registrados (135/136/155). Eventos desconhecidos (por exemplo, da reforma tributária) nunca contam como cancelamento.
- **Conector** (`connectors/sieg`): `SiegClient.contarNfe`, `baixarNfe` e `baixarEventosNfe` (TipoXml = 1), mais `SiegNfeReader`. O leitor conta, pagina de 50 em 50, deduplica pela chave e filtra o papel e o mês pela data `dhEmi` com o próprio fuso da nota. Ele só fecha completo se os XMLs recebidos baterem com a contagem do SIEG e todos forem legíveis. Os cancelamentos são lidos até 31 dias depois do fim do mês.
- **Worker** (`NfeSearchOnceRunner`, perfis `reconcile-once,nfe55`): grava `pesquisa-nfe55-*.json` com o inventário, os totais por situação em BigDecimal, a UF pela chave, os avisos e `sefaz.consultada = false`. Códigos de saída: 0 completa, 2 com avisos, 3 incompleta. Travas: `FA_DEMO_MODE=false`, `SIEG_WRITE_ENABLED=false` e a chave do SIEG lida do OpenBao.
- **API** (`NfeSearches` e `AccessController`): `GET/POST /api/v1/access/companies/{id}/nfe`, `GET …/nfe/execucoes` e `GET …/nfe/execucoes/{run}`. Todas exigem vínculo do usuário com a empresa (404 em caso contrário), e o POST exige CSRF. As rotas usam a mesma vaga única do worker que a auditoria de NFS-e. O histórico fica em `<execucoes>/<empresa>/nfe55/`, separado do histórico de NFS-e.
- **Painel** (`apps/web/src/pages/access/nfe.tsx`): seção "Pesquisa de NF-e (modelo 55)" na página da empresa, com mês, papel (Emitidas, Recebidas ou Ambas) e histórico. O detalhe (`/empresas/:id/nfe/:run`) traz os totais por situação, a completude do SIEG, a UF de emissão, os filtros por situação, a busca e a abertura de cada nota com protocolo, eventos e SHA-256.
- **Testes:**
  - `ChaveNfeTest` (5), `NfeParserTest` (11), `SiegNfeReaderTest` (5) e `NfeSearchReportTest` (4);
  - `NfeSearchesTest` (2, worker simulado);
  - `IdentitySecurityTest.pesquisaDeNfeExigeVinculoComEmpresaETokenCsrf` (IDOR, 401, 403, CSRF, entrada inválida e mês futuro);
  - `nfe.test.tsx` (4).
- **Limites conhecidos:**
  - sem SEFAZ: uma NF-e que não está no SIEG não aparece, e um cancelamento que não chegou ao SIEG não é detectado;
  - sem PDF;
  - sem automação periódica;
  - uma empresa com cerca de 900 NF-e por mês leva cerca de 10 minutos por papel, pelo limite de 31 s por página do SIEG.

### N7 — Painel, automação e relatório

- Seletor de modelo, detalhe por fonte, estado da coleta e PDF.
- **Testes:**
  - Vitest das telas, com estados de carregamento, erro, vazio e indisponível;
  - API com isolamento por empresa (IDOR, 401, 403, CSRF) nas novas rotas.
- **Aceite:** `npm run verify` e `mvnw verify` sem falhas. Verificação visual autenticada registrada.

### N8 — Piloto real somente leitura

- Uma empresa por UF. Comparação manual de uma amostra com o SIEG e o portal.
- **Aceite:** aceite do responsável fiscal. Nenhuma escrita externa.

---

## 7. Riscos e bloqueios

| Risco | Efeito | Mitigação |
|---|---|---|
| e-CPF não consulta NF-e das empresas | Sem fonte nacional | D1: e-CNPJ por empresa, `autXML` ou só SIEG e SEFAZ |
| Emitente não recebe a própria NF-e pelo AN | Emitidas sem referência nacional | SEFAZ estadual ou `autXML`. Sem fonte, a auditoria fica INCONCLUSIVA |
| Janela de 90 dias e NSU não retroativo | Notas perdidas para sempre no AN | Captura contínua desde o primeiro dia; meses antigos dependem de SIEG ou SEFAZ |
| Conflito de sequência com o SIEG ou o ERP (656) | Bloqueio de 1 h, que pode prejudicar a captura do SIEG | D5, piloto com uma empresa, monitoramento dos 656 |
| Recebidas só em resumo sem manifestação | XML original indisponível no AN | D2. Buscar no SIEG ou no portal. Não manifestar sem autorização |
| MT sem documentação confirmada | Fonte MT ausente | N0 pelo navegador do responsável. Enquanto isso, MT marcado como desconhecida |
| Portais sem API, com captcha | RPA inviável ou proibido | Não contornar. Download manual assistido como alternativa |
| CNPJ alfanumérico na chave | DV calculado errado | Confirmar a NT antes da N1. Teste dedicado |
| XMLs reais no banco | LGPD e retenção | Política de retenção pendente. Backup criptografado. PostgreSQL não exposto |
| Máquina com 4 GB | Quedas de JVM ou do banco | Execução sequencial, `-Xmx384m`, sem processos novos residentes |

**Bloqueios que dependem do responsável:** decisões D1 a D5; certificados e-CNPJ das empresas pela tela de certificados (nunca pelo chat); autorização formal de cada empresa; autorização para os testes em homologação e para o piloto em produção, somente leitura.

---

## 8. Fontes consultadas em 11/12/2026

- NT 2014.002 v1.40, `NFeDistribuicaoDFe` (cópia de terceiros, conferir no Portal Nacional): https://www.reformatributaria.com/wp-content/uploads/2026/07/NT2014.002_v1.40-WsNFeDistribuicaoDFe-CNPJ-alfa.pdf
- Notícia da publicação da v1.40 (implantação em 08/07/2026): https://documentacao.senior.com.br/exigenciaslegais/noticias/federal/2026/2026-07-07-nf-e-nota-tecnica-no-2014-002-versao-1-40-adequacoes-ao-nfedistribuicaodfe-para-o-cnpj-alfanumerico
- SIEG, documentação oficial para clientes: https://integracoes.sieg.com/clientes-sieg (páginas `baixar-xmls`, `baixar-xml`, `contar-xmls`, `baixar-eventos`, `buscar-xmls-nsu`, `consultar-nsus`, `baixar-xml-nsu`, `api-key`, `json-web-token-jwt`)
- SEFAZ-MS, NF-e (lista de web services): https://www.sefaz.ms.gov.br/programas-e-projetos/nf-e/
- Economia GO, documentos fiscais: https://goias.gov.br/economia/documentos-fiscais/ e https://goias.gov.br/economia/nf-e-nota-fiscal-eletronica/
- Restrição da consulta completa aos atores (Ajuste SINIEF 16/2018), fonte não oficial: https://blog.tecnospeed.com.br/portal-nacional-da-nf-e-restringe-consulta-completa-a-atores-da-nf-e/

Fontes da N0, consultadas em 11/12/2026 pelo navegador interno e pelo `curl` do Windows com TLS validado:

- Portal Nacional da NF-e, Relação de Serviços Web: https://www.nfe.fazenda.gov.br/portal/webServices.aspx
- Portal Nacional da NF-e, Notas Técnicas: https://www.nfe.fazenda.gov.br/portal/listaConteudo.aspx?tipoConteudo=04BIflQt1aY=
- Portal Nacional da NF-e, Manuais (MOC 7.0): https://www.nfe.fazenda.gov.br/portal/listaConteudo.aspx?tipoConteudo=ndIjl+iEFdE=
- SEFAZ-MT, formulários do e-Process: https://www5.sefaz.mt.gov.br/en/-/6401526-downloads
- SIEG, Swagger: https://api.sieg.com/swagger/docs/docs-fiscais
- SIEG, documentação: https://integracoes.sieg.com/clientes-sieg/docs/catalogo-de-erros e https://integracoes.sieg.com/clientes-sieg/docs/baixar-eventos

Não abriram: o site da SEFAZ-MT (`www.sefaz.mt.gov.br`, conexão encerrada) e o portal `nfeweb.sefaz.go.gov.br` (navegação recusada no navegador interno). Nenhum serviço fiscal foi chamado com certificado.
