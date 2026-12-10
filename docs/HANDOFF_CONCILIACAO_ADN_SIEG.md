# Passagem de contexto — Conciliação ADN × SIEG (NFS-e emitidas)

Data: 09/12/2026. Autor da sessão: Claude Code. Destinatário: Codex (ou outro agente) que continuará a implementação.

Leia antes: `CLAUDE.md`, `docs/PROJECT_STATUS.md`, `docs/integrations/README.md`, ADR-010 e ADR-011.

## 1. Objetivo pedido pelo responsável

> Pegar as NFS-e de um mês pelo SIEG, pegar as notas emitidas no mesmo mês no Ambiente Nacional (ADN), comparar
> nota por nota de prestação de serviço e **avisar** se faltar alguma. Por enquanto **somente aviso**; a busca
> da nota faltante será implementada depois.

Escopo atual: **somente leitura, somente aviso**. Nada é recuperado, enviado ou excluído.

## 2. O que foi implementado

Nenhum destes arquivos está commitado. O responsável pediu para não commitar sem autorização.

| Módulo | Caminho | Papel |
|---|---|---|
| fiscal-documents | `modules/fiscal-documents` | `NfseNacionalParser` (XML NFS-e nacional, namespace `http://www.sped.fazenda.gov.br/nfse`), `SecureXml` (sem DOCTYPE/XXE/XInclude), `CompressedPayloads` (base64/gzip/zip com limites anti zip-bomb: 5 MB/arquivo, 200 MB total, 5000 entradas), `NfseDocument` |
| reconciliation | `modules/reconciliation` | `ReconciliationEngine.compare(referencia, destino)`: compara por chave de acesso; tipos de diferença: `AUSENTE_NO_DESTINO`, `AUSENTE_NO_DESTINO_CANCELADA`, `EXCLUSIVO_DO_DESTINO`, `CAMPO_DIVERGENTE`, `CANCELADA_NA_REFERENCIA`, `DUPLICADO_NA_FONTE`, `XML_DIFERENTE`. Fonte incompleta ⇒ `INCONCLUSIVA` |
| connector-adn | `connectors/adn` | `AdnDistributionClient` (GET `/DFe/{NSU}?cnpjConsulta=&lote=`, mTLS), `WindowsCertificateStore` (certificado A1 do repositório `Windows-MY` por thumbprint, sem exportar a chave), `AdnInventoryReader` (lê a fila inteira desde o NSU 0, filtra prestador = empresa e mês de `dhEmi` no fuso do escritório, registra eventos de cancelamento) |
| connector-sieg | `connectors/sieg` | `SiegClient` (`create-jwt`, `contar-xmls`, `baixar-xmls`, `baixar-xml`; ritmo por rota 31 s / 13 s / 3,1 s; repete após 429; renova JWT após 401), `SiegInventoryReader` (conta, pagina de 50 em 50, completo só se recebidos = contagem e todos os XMLs forem lidos) |
| fiscal-worker | `workers/fiscal-worker/.../reconcile` | Perfil `reconcile-once`: `ReconcileOnceRunner` (travas ADR-011, monta clientes, grava relatório JSON, código de saída 0 = ok, 2 = avisos, 3 = inconclusiva), `MonthlyReconciliation` (orquestra, confirma ausências no SIEG por chave — até 20 — e gera avisos em português), `OpenBaoKv` (lê a chave do SIEG do OpenBao KV v2) |
| script | `scripts/powershell/Invoke-Reconciliation.ps1` | Pede o token do OpenBao com `Read-Host -AsSecureString`, define variáveis só no processo, roda o jar e restaura o ambiente. Recusa gravar o relatório dentro do repositório |

Alterados: `pom.xml` (novos módulos), `workers/fiscal-worker/pom.xml` (dependências), `FiscalWorkerApplication` (encerra com o código de saída no perfil `reconcile-once`), `ProbeOnlySecurityConfiguration` (`@Profile("!reconcile-once")`).

Execução:

```powershell
.\mvnw.cmd -pl workers/fiscal-worker -am verify
.\scripts\powershell\Invoke-Reconciliation.ps1 -Cnpj <CNPJ> -Mes AAAA-MM -Thumbprint <SHA1 do certificado>
```

O relatório vai para `%USERPROFILE%\FiscalAudit\execucoes` (fora do repo, contém dados fiscais reais).

## 3. Testes

`.\mvnw.cmd -pl workers/fiscal-worker -am verify` passou em 09/12/2026 (exit 0). São 147 testes, todos com dados fictícios e servidores locais, sem rede externa: parser, compactação, motor, leitores ADN/SIEG, orquestração e sondas do worker. JaCoCo medido: fiscal-documents 97,4 % linhas / 93,9 % ramos; reconciliation 100 % / 87,5 %.

## 4. Primeira execução real e erro corrigido

Execução em 09/12/2026 para uma empresa piloto (com procuração), mês 10/2026:

- **ADN:** completo. Consulta por procuração, 40 páginas, 1911 documentos na fila, 63 NFS-e emitidas no mês e 65 eventos de cancelamento na fila.
- **SIEG:** falhou em `create-jwt` com **HTTP 411 (Length Required)**. Resultado: `INCONCLUSIVA`, com as 63 notas listadas como provisoriamente ausentes. As 20 confirmações por chave também falharam pelo mesmo motivo.

**Causa raiz:** o `java.net.http.HttpClient` negocia HTTP/2 por padrão. Em HTTP/2, um POST com corpo vazio não envia `Content-Length`, e o servidor do SIEG exige esse cabeçalho. A prova foi feita com uma sonda sem credenciais: com HTTP/1.1 a resposta é 200 com JWT; com HTTP/2 a resposta é 411.

**Correção:**

- O `ReconcileOnceRunner` cria o cliente do SIEG com `HttpClient.Version.HTTP_1_1`.
- O construtor do `SiegClient` recusa clientes que não sejam HTTP/1.1.
- Os testes foram ajustados e ganharam um teste de regressão.

**Pendente:** rodar de novo a conciliação real. O responsável precisa digitar o token do OpenBao no terminal. O formato real da resposta de `baixar-xmls` ainda não foi visto, porque a documentação só diz "ZIP em base64". O `decodeXmls` aceita XML, ZIP, string base64, lista e objeto com `Xmls`/`Data`/`Xml`/`Arquivo`. Se vier em outro formato, o erro descreve só os nomes dos campos: ajuste o decodificador a partir disso.

## 4.1 Atualização de 09/12/2026, à tarde

**SIEG.**
- O login (`create-jwt`) funciona com HTTP/1.1.
- As respostas vêm num envelope `{IsSuccess, IsFailure, Code, StatusCode, ErrorMessage, Data}`.
  - O `SiegClient.unwrap` lê o envelope: em caso de sucesso usa `Data`; em caso de falha, lança uma exceção com `ErrorMessage`; quando `StatusCode` é 404, trata como lista vazia.
  - Strings que começam com `<` são lidas como XML puro.
- A 3ª execução real ainda saiu INCONCLUSIVA. O motivo exato está em `sieg.motivoIncompleto`, no relatório JSON gerado em `%USERPROFILE%\FiscalAudit\execucoes`. Investigar antes de qualquer outra coisa.

**OpenBao sem digitar token.**
- `OpenBaoTokens` (API): faz login sozinho via AppRole, guarda o token de 1 h em memória, renova antes de expirar e repete uma vez após 403.
  - A credencial vem de `FA_BAO_ROLE_ID`/`FA_BAO_SECRET_ID` ou do arquivo `FA_BAO_APPROLE_FILE` (padrão: `%USERPROFILE%\FiscalAudit\openbao-approle.json`).
- `CompanyCertificates` e `CompanyAudits` usam esse token.
  - O worker recebe só o token de curta duração, nunca `role_id`/`secret_id`.
- `scripts/powershell/Initialize-OpenBaoAppRole.ps1` é executado uma única vez com o token administrativo e faz o seguinte:
  - habilita o AppRole;
  - cria a política `fiscal-audit-app`, que permite ler `kv/data/SIEG` e criar ou ler `kv/data/fiscal-audit/certificates/*`;
  - cria o papel e grava a credencial, com ACL restrita ao usuário atual.
- `Start-AccessApi.ps1` não pede mais nenhum token.

**Certificado A1 dentro da aplicação.** O certificado é enviado pelo painel em Empresas → Certificado (implementação do Codex). Fica guardado no OpenBao e o worker o lê por `ADN_CERT_SECRET_REF`; o thumbprint do Windows virou opcional.

**Pendente.**
- *Auto-unseal.* Depois que o container do OpenBao reinicia, o cofre volta selado e ainda exige as chaves de desbloqueio. Avaliar o seal estático do OpenBao ou um KMS na VPS.
- *Segredos expostos.* O token raiz e as chaves de desbloqueio foram colados em chat. Gerar novas chaves (rekey) e revogar o token raiz depois de criar o AppRole.

## 4.2 Painel real de auditoria e certificados do escritório (09/12/2026)

- **Certificados do escritório.** Há duas vagas, PJ (e-CNPJ) e PF (e-CPF), cadastradas uma única vez pelo administrador em Início → Usuários e CNPJs → Certificados do escritório.
  - API: `GET /api/v1/access/admin/certificates` e `PUT /api/v1/access/admin/certificates/{pj|pf}`.
  - Os certificados ficam no cofre em `kv/fiscal-audit/certificates/escritorio-pj` e `escritorio-pf`.
  - Na auditoria, o worker recebe `ADN_CERT_SECRET_REFS` com os certificados na ordem de tentativa: primeiro o da empresa (legado), depois PJ, depois PF.
  - Se o ADN recusar logo na primeira página, sem nenhum documento lido, o worker tenta o próximo. O certificado que funcionou fica registrado em `ambienteNacional.certificadoUsado`.
- **Histórico.** Cada execução fica em `%USERPROFILE%\FiscalAudit\execucoes\<empresa>\<execução>\`, com três arquivos: `execucao.json`, o relatório e o `worker.log`.
  - API: `GET /companies/{id}/audits` lista as execuções e `GET /companies/{id}/audits/{run}` devolve o detalhe.
- **Tabela nota a nota.** O relatório traz `notas` (`AuditNotes`) com as situações CONFERE, FALTA_NO_SIEG, DIVERGENTE, SO_NO_SIEG e CANCELADA_FORA_DO_SIEG.
- **Painel.** Novas telas: Auditorias (última execução de cada empresa); página da empresa com histórico; detalhe da execução com filtros (pendências, faltam no SIEG, divergentes, só no SIEG, conferem). Quando a execução falha, o painel mostra o motivo.

## 5. Fatos de contrato confirmados (não reinventar)

**ADN** (`https://adn.nfse.gov.br/contribuintes`):

- Exige `cnpjConsulta`. Sem ele a resposta é 400 `REJEICAO` com `Erros` vazio.
- O NSU é exclusivo e numerado por contribuinte.
- `StatusProcessamento`:
  - `NENHUM_DOCUMENTO_LOCALIZADO`: fim da fila.
  - `DOCUMENTOS_LOCALIZADOS`: há documentos.
  - `REJEICAO`: falha da fonte.
- `ArquivoXml` vem em GZip + base64.

**SIEG** (`https://api.sieg.com/api/v1`):

- O JWT é obtido em `POST create-jwt` com o cabeçalho `X-Access-Mode: direct`, e **exige HTTP/1.1**.
- As rotas de documento exigem `Authorization: Bearer` e `X-API-Key` juntos.
- NFS-e usa `TipoXml` 3.
- `baixar-xmls`: `Take` até 50, limite de 2 chamadas por minuto.
- 404 significa "nada encontrado".
- A chave fica no OpenBao em `kv/SIEG`, campo `TOKEN_TESTE`.

**Domínio/Onvio:** bloqueado. Exige OAuth da Thomson Reuters com credenciais de software house, e não é necessário para esta conciliação. Detalhes em `docs/integrations/README.md`.

## 6. Regras que esta frente deve manter

- Não chamar rotas de escrita do SIEG: `send-xml`, `enviar-xml`, manifestação, tags e certificados.
- Nunca digitar ou pedir tokens e senhas no chat. O responsável digita no próprio terminal.
- Não gravar CNPJ real, thumbprint, chaves ou XMLs fiscais no repositório nem na documentação.
- Não commitar nem fazer push sem autorização explícita.
- Fonte incompleta nunca produz "OK". Nota que só existe no SIEG fica em investigação e nunca é excluída.
- Valores monetários sempre em `BigDecimal`.

## 7. Próximos passos sugeridos (em ordem)

1. Rodar de novo a conciliação real com a correção do HTTP/1.1. Validar o formato de `baixar-xmls` e corrigir o que surgir. Registrar o resultado em `docs/PROJECT_STATUS.md` e `docs/integrations/README.md` sem dados identificáveis.
2. Conferir a regra de mês: hoje é o mês de `dhEmi` no fuso do escritório. O filtro do SIEG usa `DataEmissaoInicio/Fim` sem fuso explícito, então divergências de borda (virada de mês às 21h UTC) aparecem como "encontrada por chave".
3. Débito técnico: os conectores dependem de `fiscal-documents` diretamente, e não de portas. Avaliar ADR antes de expandir.
4. Persistência: hoje nada vai para o PostgreSQL. Modelar inventários e snapshots, divergências e execuções (Fase 05/06) e trocar o JSON por registros com trilha de auditoria.
5. Agendamento: transformar o `reconcile-once` em job Quartz/RabbitMQ por empresa (Fase 10). Para não ler toda a fila a cada vez, guardar o cursor de NSU por empresa e avançá-lo só depois de persistir.
6. Recuperação (fase futura, só com autorização): para `AUSENTE_NO_DESTINO`, buscar o XML original no ADN (ele já está na fila) e preparar o envio ao SIEG com a escrita desligada (Fase 07/08).

## 4.3 Espelhos municipais, totais, PDF e painel (09/12/2026)

- **Espelhos municipais no SIEG.** Para NFS-e emitidas no sistema nacional, o SIEG também guarda a cópia da prefeitura no layout ABRASF (`ConsultarNfseResposta`, numeração municipal própria, sem chave nacional, com "Nota emitida pelo sistema Nota Nacional" em `OutrasInformacoes`). `AbrasfNfseParser` (fiscal-documents) lê esse layout com o mesmo `SecureXml` (sem DTD/XXE). `SiegInventoryReader` separa essas cópias em `SiegInventory.municipais`; elas não deixam mais a auditoria inconclusiva. `MonthlyReconciliation.pairMunicipal` liga cada cópia à nota nacional por prestador, data, valor do serviço e tomador. É uma correspondência provável, que só serve para explicar a cópia: nunca vale como presença da nota nacional no SIEG, que continua sendo decidida pela chave. Uma cópia municipal sem par gera um aviso e aparece como "Só no SIEG".
- **Totais.** O relatório do worker tem `totais` (`AuditTotals`, BigDecimal → texto). Para o Ambiente Nacional e o SIEG: quantidade, valor do serviço, valor líquido, canceladas e serviço sem canceladas. Para os espelhos municipais: quantidade e valor. `CompanyAudits.Summary` ganhou `adnValue`/`siegValue`. As execuções anteriores não têm esses campos, e o painel avisa isso.
- **PDF.** A API do ADN para contribuintes não tem operação de PDF/DANFSe: a especificação oficial lista só `/DFe/{NSU}`, `/DFe/PrimeiroNSU/{data}` e `/NFSe/{ChaveAcesso}/Eventos`. Por isso o PDF é um relatório do próprio Fiscal Audit (`AuditReportPdf`, PDFBox 3.0.8), e não DANFSe: `GET /api/v1/access/companies/{id}/audits/{run}/relatorio.pdf`, com o mesmo controle de acesso por empresa.
- **Certificado do escritório.** O `.cer` renovado é aceito em DER, PEM, PKCS#7 (.p7b) ou Base64 sem cabeçalho. A ligação com a chave é provada pela chave pública ou, quando o .pfx não traz o certificado, por uma assinatura de teste. O titular é conferido pelo CPF/CNPJ do CN. As recusas são registradas no log `fiscal-audit.certificados` (só o motivo) e aparecem dentro do formulário PJ/PF, sem apagar os campos.
- **Painel.** O código novo está em `apps/web/src/pages/access/` (`shared.ts`, `charts.tsx`, `fiscal.tsx`):
  - Painel e Auditorias: gráfico em anel (Conferem / Para auditar / Faltam no SIEG / Canceladas) e tabela por empresa.
  - Detalhe da auditoria: gráfico clicável que filtra as notas, totais com a diferença, busca, rodapé com a soma do filtro e botão do PDF.
  - Divergências, Histórico, Recuperações (somente leitura, sem botões sem efeito) e Integrações (certificados e última leitura).

### 4.4 Emitidas × recebidas, competência e relatório no formato do portal (09/12/2026)

- **Causa da diferença relatada:** o relatório do Portal Nacional enviado era de **NFS-e recebidas** (empresa como tomadora); o sistema auditava só **emitidas** (empresa como prestadora), por data de emissão. O SIEG já era consultado só para NFS-e (`TipoXml` 3), não NF-e de venda.
- **Escopo da auditoria** (`NfseScope`, módulo fiscal-documents): papel `EMITIDAS` (prestador = empresa) ou `RECEBIDAS` (tomador = empresa) e base `COMPETENCIA` (`dCompet`, como o portal; sem `dCompet` usa a emissão) ou `EMISSAO` (`dhEmi` no fuso do escritório).
  - Worker: `--fa.reconcile.papel` e `--fa.reconcile.base`; o arquivo do relatório leva o papel no nome.
  - API: `POST /companies/{id}/audit` aceita `papel` (`EMITIDAS`, `RECEBIDAS`, `AMBAS`) e `base` (padrão `COMPETENCIA`). `AMBAS` roda duas execuções em sequência, uma por papel. `Run` guarda `papel` e `base` (nulos em execuções antigas = emitidas por emissão).
- **SIEG, recebidas:** filtro `CnpjDest` (documentado como "CNPJ do destinatário"). Teste autenticado de `contar-xmls` em 09/12/2026, outubro: `CnpjEmit` e `CnpjDest` retornaram NFS-e; `CnpjTom` (documentado para CT-e) retornou 0. O SIEG só filtra por data de emissão: por competência a janela pedida vai até o fim do mês seguinte (limitada a hoje) e o que for de outra competência fica em `foraDoEscopo`.
- **Relatório do Ambiente Nacional:** o ADN não oferece o PDF do portal por API. O worker grava `relatorioNacional` com os campos dos XMLs originais do ADN (nNFSe, dCompet, dhEmi, prestador/tomador, xLocIncid, cTribNac, cNBS, tpRetISSQN, pAliq, vISSQN, PIS/COFINS, IBS/CBS, retenções, descontos, vServ, vLiq) e os resumos do portal (totais, retenções, impostos), somados em BigDecimal; canceladas ficam fora dos resumos. `GET /companies/{id}/audits/{run}/relatorio-nacional.pdf` gera o PDF com as mesmas colunas e blocos, identificado como montado a partir dos XMLs do ADN.
- **Painel:** seletor "Tipo de nota" (Emitidas / Recebidas / Ambas) e "Período por" (Competência / Data de emissão); escopo exibido no resumo, no histórico e no detalhe; coluna Prestador nas recebidas; bloco "Relatório do Ambiente Nacional" e botão de download. NF-e, NFC-e e portais estaduais aparecem como não integrados (sem botão).
