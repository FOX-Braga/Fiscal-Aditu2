# Integrações externas — o que obter de cada fornecedor

**Verificação documental:** 07/12/2026, por pesquisa web. **Atualização em 09/12/2026:** o ADN foi
testado com certificado em produção restrita e em produção (somente leitura, seção 2); o Domínio/Onvio
foi sondado sem credencial OAuth (seção 6). Nenhum endpoint abaixo está liberado para código; contratos
só entram em `contracts/external/` após leitura do documento oficial vigente.

Legenda de confiabilidade:

- **[Oficial]**: consta em manual ou nota técnica oficial localizado na pesquisa (ainda a reler na íntegra).
- **[Indício]**: fonte de terceiros, não oficial. Serve para orientar a pergunta ao fornecedor, não para implementar.
- **[Desconhecido]**: não confirmado.

Status de cada integração (níveis do `CLAUDE.md`): `simulada` → `documentada` → `autenticada e testada` → `autorizada para produção`.

---

## Regras para coletar credenciais

1. **Não envie credenciais, certificados ou senhas pelo chat**, por e-mail aberto ou em arquivos dentro da pasta do projeto.
2. Guarde tudo no gerenciador de senhas do escritório até o OpenBao estar operacional (Fase 03). A importação para o cofre terá script próprio.
3. Peça sempre o **ambiente de testes** junto com o de produção.
4. Peça a documentação **na versão vigente**, com data, e os **limites de uso**.
5. Registre quem autorizou o acesso e para quais empresas (base para LGPD e auditoria).

---

## 1. SIEG

**Papel no fluxo:** inventário de destino (o que o SIEG tem), download de XML, envio dos XMLs recuperados e nova consulta para confirmar a incorporação.
**Status:** simulada. Documentação oficial ainda não lida. Teste autenticado pendente.

| Aspecto | Situação |
|---|---|
| Documentação | Central oficial: https://integracoes.sieg.com/ (não aberta nesta pesquisa) |
| Operações | **[Indício]** Um catálogo de terceiros descreve operações de baixar XML por chave, baixar XMLs em lote (filtro por tipo e data, paginação Take/Skip), baixar por NSU (retorno ZIP), baixar eventos e enviar XML (Base64). Rotas citadas não foram confirmadas. |
| Autenticação | **[Indício]** API key e/ou token emitido pela SIEG. **[Desconhecido]** forma exata, escopo e validade. |
| Envio de NFS-e | **[Desconhecido]** Se o envio aceita NFS-e do padrão nacional e municipal. Pergunta crítica: sem isso, a entrega ao SIEG é assistida (ADR-009). |
| Limites | **[Desconhecido]** |

**Comportamento observado (10/12/2026, somente leitura, chave do escritório):**

- `baixar-xml` por chave: nota presente → HTTP 200 com o XML; nota ausente → HTTP 400 `{"IsSuccess":false,"ErrorMessage":"Erro no Download"}` (não 404). Conferido com uma chave que o SIEG tem (controle) e com chaves apontadas como faltantes. O worker registra esse 400 como `NAO_CONFIRMADA`, nunca como presença.
- `baixar-xmls` responde com o ZIP binário direto (começa com `PK`), sem envelope JSON.
- `contar-xmls` recusa (HTTP 400) janela de 2026-01-01 a 2026-12-10; janelas de até 4 meses funcionaram. O retorno traz a contagem por tipo (`NFe`, `NFCe`, `CTe`, `CFe`, `NFSe`).
- Há CNPJs da carteira com **zero documentos de qualquer tipo** no SIEG por vários meses, e CNPJs com NF-e no SIEG mas **nenhuma NFS-e**: o SIEG não está capturando as NFS-e dessas empresas. A conferência é do cadastro/captura no SIEG, não da API.
- O SIEG guarda NFS-e em layouts municipais que o Fiscal Audit ainda não lê: São Paulo (`RetornoConsulta`, namespace `prefeitura.sp.gov.br/nfe`) e e-Nota (`ConsultarNfseResposta`, namespace `e-nota-contribuinte-ws`). Esses XMLs deixam a auditoria inconclusiva; não afetam a decisão de "falta no SIEG", que é sempre pela chave nacional.

**O que obter (com o suporte/comercial SIEG):**

- [ ] Acesso à API no plano contratado pelo escritório e confirmação de que inclui **consulta, download e envio**.
- [ ] Credencial de API do escritório (chave/token) e como ela é gerada, rotacionada e revogada.
- [ ] Documentação vigente da API (versão e data).
- [ ] Confirmação de **suporte ao envio de NFS-e** (nacional e municipal) e de quais modelos.
- [ ] Como consultar se um documento existe por chave/identidade (para a confirmação pós-envio).
- [ ] Limites de requisição, paginação máxima e janela histórica.
- [ ] Existência de ambiente de testes ou conta sandbox.

---

## 2. ADN — Ambiente de Dados Nacional da NFS-e

**Papel no fluxo:** inventário de referência (distribuição de NFS-e e eventos por NSU) e primeira fonte de XML original.
**Status:** autenticada e testada (leitura unitária, 09/12/2026). Leitura em lote, paginação e limites pendentes. Não autorizada para produção.

### Contrato confirmado (09/12/2026)

Fonte: especificação OpenAPI 3.0.1 oficial "API NFS-e - ADN Contribuinte" v1, baixada com certificado em
`https://adn.producaorestrita.nfse.gov.br/contribuintes/swagger/v1/swagger.json`. A especificação não declara
`servers`; a base usada e respondida é `https://adn.producaorestrita.nfse.gov.br/contribuintes` (produção restrita)
e `https://adn.nfse.gov.br/contribuintes` (produção).

| Operação | Uso no Fiscal Audit |
|---|---|
| `GET /DFe/{NSU}` — documentos a partir do NSU (exclusive). Query: `cnpjConsulta` (14 dígitos), `cpfConsulta` (11), `lote` (bool) | Inventário e XML original |
| `GET /DFe/PrimeiroNSU/{data}` — primeiro NSU gerado na data (`yyyy-MM-dd`, data de geração do NSU, não de emissão) | Ponto de partida por período |
| `GET /NFSe/{ChaveAcesso}/Eventos` — eventos da nota | Situação fiscal (cancelamento etc.) |

- **Autenticação:** mTLS com certificado ICP-Brasil A1 ou A3, CNPJ ou CPF, com "Autenticação do Cliente". TLS 1.2+. Sem cabeçalho de autenticação.
- **Autorização da consulta** (`TipoConsulta` na resposta): `InscricaoCertificado` (próprio titular), `CnpjBase` (mesmos 8 dígitos do certificado, sem procuração) ou `Procuracao` (outra inscrição que outorgou procuração ao titular no Portal de Serviços da Receita Federal). Sem procuração: E2245.
- **Resposta:** JSON `LoteDistribuicaoNSUResponseConsulta` com `StatusProcessamento` (`REJEICAO`, `NENHUM_DOCUMENTO_LOCALIZADO`, `DOCUMENTOS_LOCALIZADOS`), `LoteDFe[]` (`NSU`, `ChaveAcesso`, `TipoDocumento`, `TipoEvento`, `ArquivoXml`, `DataHoraGeracao`), `Erros[]`, `Alertas[]`, `TipoAmbiente`.
- **XML:** `ArquivoXml` é GZip + base64. Verificado: descompacta em `<NFSe>` no namespace `http://www.sped.fazenda.gov.br/nfse`, com assinatura XMLDSIG.
- **Erros documentados:** E2210–E2214 (certificado), E2220/E2230/E2240 (404, nada localizado), E2241, E2243–E2247, E999 (falha não tratada).
- **Limites de taxa e tamanho máximo do lote:** não informados na especificação.

### Comportamento observado, fora da especificação

- **`cnpjConsulta` obrigatório na prática.** `GET /DFe/{NSU}` sem `cnpjConsulta` retornou HTTP 400 `REJEICAO` com `Erros` vazio, em produção restrita (NSU 0 e 1, com e sem `lote`) e em produção. Com o próprio CNPJ do certificado em `cnpjConsulta`, a mesma consulta retornou 200. Relatos de desenvolvedores descrevem a mesma mudança desde novembro de 2026 ([exemplo](https://github.com/ticarbovapt/carbohub-gestao/pull/948)). O conector deve sempre enviar `cnpjConsulta`.
- **[Indício]** Com `lote=false`, o ADN devolveria o documento seguinte ao NSU informado ([relato](https://github.com/omartelo/nfse4j/pull/4)). Validar antes de implementar o avanço do cursor.
- HTTP 400 `REJEICAO` com `Erros` vazio deve ser tratado como falha da fonte (auditoria inconclusiva), nunca como lote vazio.
- **Chave do leiaute 1.02 com letras (10/12/2026).** Em XMLs reais assinados (`versao="1.02"`), distribuídos pelo ADN e baixados do SIEG, o atributo `Id` continua `NFS` + 50 posições. Município, ambiente, tipo de inscrição, CNPJ, número e AAMM são dígitos e conferem com o XML; o código de 9 posições antes do DV traz letras maiúsculas (ex.: forma `...99999DIJQ9`). O parser aceita `[0-9A-Z]{50}` e trata a chave como identificador opaco. **[Pendente]** localizar a nota técnica oficial que descreve a mudança.
- **E2245 — sem procuração.** `REJEICAO` com `E2245: Não há procuração da inscrição <escritório> para a inscrição <empresa>` quando o certificado do escritório não tem procuração eletrônica da empresa no Portal Nacional. Não é falha do Fiscal Audit: a empresa precisa outorgar a procuração (ou o certificado da própria empresa deve ser cadastrado).
- **Conexão encerrada sem resposta.** `IOException: HTTP/1.1 header parser received no bytes` em várias empresas seguidas, mesmo após 4 tentativas com espera de 2 a 12 s (rodada da carteira de 10/12/2026). A auditoria fica inconclusiva; repetir mais tarde.
- **Filas muito grandes.** Uma filial teve mais de 100.000 documentos na fila (2.000 páginas em 38 min) sem chegar ao fim; o limite de páginas deixa a auditoria inconclusiva. A leitura completa desde o NSU 0 não escala para essas empresas: é preciso guardar o cursor de NSU por empresa (Fase 05).

### Evidências (09/12/2026, somente leitura)

Certificado e-CNPJ A1 (AC SOLUTI RFB v5, válido até 24/08/2027) instalado em `CurrentUser\My` da conta executora.
CNPJs, impressão digital e conteúdo fiscal não são registrados no repositório. Os XMLs foram lidos em memória
(DTD e entidades externas bloqueadas) e descartados.

| Ambiente | Chamada | Resultado |
|---|---|---|
| Produção restrita | `GET /DFe/PrimeiroNSU/2026-12-01` | 404 `NENHUM_DOCUMENTO_LOCALIZADO` (certificado aceito) |
| Produção restrita | `GET /DFe/0` e `/DFe/1`, sem `cnpjConsulta` | 400 `REJEICAO`, `Erros` vazio |
| Produção restrita | `GET /DFe/0?cnpjConsulta=<CNPJ do certificado>&lote=false` | 200 `DOCUMENTOS_LOCALIZADOS`, `CnpjBase`, 1 NFS-e |
| Produção (autorizada) | `GET /DFe/0?lote=false` | 400 `REJEICAO`, `Erros` vazio |
| Produção (autorizada) | `GET /DFe/0?cnpjConsulta=<empresa com procuração>&lote=false` | 200 `DOCUMENTOS_LOCALIZADOS`, `Procuracao`, 1 NFS-e |

Conclusão: um e-CNPJ do escritório consulta outras empresas pelo ADN quando cada uma outorga procuração ao
titular do certificado. A estratégia `office_power_of_attorney` do `.env.example` é viável; falta levantar quais
empresas têm procuração.

### Pesquisa documental anterior (07/12/2026)

| Aspecto | Situação |
|---|---|
| Documentação | **[Oficial]** Manual de contribuintes da API ADN, v1.1 de 03/11/2026, em gov.br/nfse (documentação atual). Swagger: https://adn.nfse.gov.br/contribuintes/docs/index.html (produção) e https://adn.producaorestrita.nfse.gov.br/contribuintes/docs/index.html (produção restrita). |
| Operação | **[Oficial]** Método `GET /DFe/{NSU}` de distribuição, atualizado na v1.1 para suportar alternância de perfis e **procurações**. URL base exata a confirmar no Swagger. |
| Autenticação | **[Oficial]** Certificado digital de transmissão (o manual lista erros de certificado inválido e revogado). **[Indício]** mTLS com certificado ICP-Brasil A1 da empresa. |
| Escopo do CNPJ | **[Oficial]** A consulta pode usar CNPJ diferente do certificado desde que tenham o mesmo **CNPJ raiz**. |
| Procuração | **[Oficial]** Suporte a procurações citado na v1.1. **Confirmado em 09/12/2026:** o certificado do escritório consultou outra empresa com `TipoConsulta=Procuracao`. |
| Lote / limites | **[Indício]** Até 50 documentos por lote, compactados GZip + Base64. GZip + Base64 confirmado; tamanho do lote e limites de taxa **[Desconhecido]**. |

**O que obter:**

- [x] Decisão técnica: o **e-CNPJ do escritório com procuração** funciona (09/12/2026). Falta a decisão formal do escritório.
- [ ] Levantar quais das 130 empresas outorgaram procuração ao titular do certificado do escritório.
- [ ] Autorização formal de cada empresa para o escritório consultar seus documentos fiscais.
- [x] Swagger: URL base, formato e erros confirmados.
- [ ] Leitura em lote, paginação até o fim da fila, avanço do NSU com `lote=false`, limites e janela histórica.

---

## 3. SEFIN Nacional

**Papel no fluxo:** recuperação individual de NFS-e e eventos pela chave de acesso.
**Status:** documentada (parcial). Conexão mTLS aceita em produção restrita (09/12/2026); consulta de nota pendente. **Uso restrito a consultas.**

| Aspecto | Situação |
|---|---|
| Documentação | https://sefin.nfse.gov.br/SefinNacional/docs/index e manuais em gov.br/nfse. |
| Operações | **[Oficial]** Consulta de NFS-e por chave de acesso (`GET /nfse/{chaveAcesso}`), eventos por chave (`GET /nfse/{chaveAcesso}/eventos`), recuperação da chave a partir da DPS (somente se o certificado for de um ator da nota). URL base a confirmar. |
| Autenticação | **[Oficial]** Certificado ICP-Brasil A1 ou A3, de CNPJ, com propósito "Autenticação de Cliente". |
| Sigilo | **[Oficial]** Retorna erro quando a chave não referencia o contribuinte solicitante: só se recupera nota em que a empresa é prestadora, tomadora ou intermediária. |
| Proibido | Emissão, substituição, cancelamento ou qualquer evento de escrita. |

**O que obter:** os mesmos certificados do ADN (mesma estratégia), confirmação da URL base por ambiente e dos limites.

---

## 4. SEFAZ — distribuição DF-e (NF-e / CT-e)

**Papel no fluxo:** somente se o escopo incluir NF-e/CT-e (pergunta 4 em aberto). Inventário de referência e recuperação de XML.
**Status:** documentada (parcial). Escopo pendente.

| Aspecto | Situação |
|---|---|
| Documentação | **[Oficial]** NT 2014.002 (web service NFeDistribuicaoDFe); versão mais recente localizada 1.40 (08/07/2026, CNPJ alfanumérico). Confirmar a vigente no Portal Nacional da NF-e. CT-e possui distribuição própria. |
| Operações | **[Oficial]** `distNSU` (a partir do último NSU), `consNSU` (NSU específico, para lacunas) e `consChNFe` (por chave). |
| Autenticação | **[Oficial]** Certificado ICP-Brasil do interessado; para PJ, vale para qualquer CNPJ com o mesmo CNPJ base do certificado. |
| Limites | **[Oficial]** Consultas por chave/NSU limitadas por hora (rejeição 656 por consumo indevido); confirmar o número vigente. |
| Janela | **[Oficial/divergente]** Documentos disponíveis por cerca de 3 meses (90 dias) após a recepção: o sistema precisa coletar continuamente, não sob demanda. |

**O que obter:** decisão de escopo; certificados das empresas (os mesmos A1, se a estratégia for por empresa); URLs oficiais de homologação e produção.

---

## 5. Prefeituras (municípios)

**Papel no fluxo:** recuperação de XML (e eventual inventário) nos municípios que não estão integralmente no padrão nacional.
**Status:** simulada. Depende da carteira.

Não há contrato único: cada município ou provedor (padrões ABRASF e sistemas próprios) tem web service, autenticação e portal próprios. RPA só em portal autorizado, sem contornar CAPTCHA ou MFA.

### Campo Grande/MS

A página municipal de Lote RPS informa a adoção do padrão nacional RTC/DPS e a descontinuação do ABRASF em produção a partir de 01/08/2026. O WSDL ABRASF divulgado em março é histórico. O hostname do comunicado não resolveu no teste; o hostname alternativo encontrado retornou 404. A aplicação web de homologação atualmente indicada pela Prefeitura respondeu HTTP 200. [Página municipal de Lote RPS](https://www.campogrande.ms.gov.br/sefaz/lote-rps).

O endpoint municipal de homologação divulgado para DPS é `https://nfse2-cgr.dsfweb.com.br/notafiscal-adn-ws/api/adn/dps`. Ele pertence ao fluxo de emissão. O Fiscal Audit usa o ADN para distribuição de NFS-e por NSU e a SEFIN para recuperação por chave quando o documento está disponível. A página municipal não confirmou uma API de distribuição independente da Prefeitura. A pesquisa e os testes não executaram emissão nem consulta de documentos.

**O que obter:**

- [ ] Lista de municípios das 130 empresas, com quantidade de empresas por município.
- [ ] Para cada município: se aderiu ao padrão nacional, qual provedor usa e se há web service de consulta.
- [ ] Credenciais de acesso municipal, quando exigidas, por canal seguro.
- [ ] Priorizar os municípios que concentram mais empresas e mais divergências.

### Diagnóstico de certificado em homologação

Execute o [script de diagnóstico](../../scripts/powershell/Test-AdnConnection.ps1) sob a conta do Windows que utilizará a chave. Ele faz GET no Swagger, no WSDL ou na página de homologação. Um HTTP 200 confirma a resposta desse endereço, enquanto a autorização para consultar documentos depende de um teste posterior com empresa piloto.

Se a política padrão bloquear scripts locais, use uma sessão aprovada para executá-los. A verificação foi feita em um processo inicializado com `powershell.exe -NoProfile -ExecutionPolicy RemoteSigned`, sem alterar a política persistente.

| Serviço | Resultado sem certificado | Com e-CNPJ (09/12/2026) | Operação prevista no Fiscal Audit |
|---|---|---|---|
| ADN | Falha no handshake TLS; sem resposta HTTP | HTTP 200 | Distribuição NFS-e por NSU |
| SEFIN | HTTP 403 | HTTP 200 | Consulta de NFS-e por chave |
| NF-e / Ambiente Nacional | HTTP 403 no WSDL | Distribuição de DF-e, se incluída no escopo |
| CT-e / Ambiente Nacional | HTTP 403 no WSDL | Distribuição de CT-e, se incluída no escopo |
| Campo Grande/MS | HTTP 200 na página da aplicação RTC de homologação | Diagnóstico do portal; distribuição pelo ADN quando disponível |

Sondagem pública, sem selecionar certificado:

```powershell
& .\scripts\powershell\Test-AdnConnection.ps1 -Public -Service ADN,SEFIN,NFe,CTe,CampoGrande
```

Para o teste com mTLS, instale o certificado autorizado e sua chave privada no repositório pessoal da conta executora. Para A3, o provedor do dispositivo precisa estar acessível nessa conta. Escolha a impressão digital localmente. O perfil de Campo Grande verifica apenas a página pública e continua sem certificado.

```powershell
$thumbprint = Read-Host 'Impressão digital do certificado autorizado'
& .\scripts\powershell\Test-AdnConnection.ps1 -Store CurrentUser -Thumbprint $thumbprint -Service ADN,SEFIN,NFe,CTe
```

O certificado já encontrado em `LocalMachine\My` falhou ao abrir a chave privada (`0x80090016`), e o teste Schannel não chegou à resposta HTTP. Em 09/12/2026, um e-CNPJ A1 importado em `CurrentUser\My` pela própria conta executora abriu a chave e obteve HTTP 200 no ADN e na SEFIN. A configuração definitiva dos conectores do worker usará referências por empresa no OpenBao.

Ao chamar o script por `powershell.exe`, use `-Command "& .\scripts\powershell\Test-AdnConnection.ps1 ... -Service ADN,SEFIN"`. Com `-File`, a lista `ADN,SEFIN` chega como um único texto e falha na validação do parâmetro.

---

## 6. Domínio / Onvio (Thomson Reuters)

**Papel no fluxo:** fora da escrita no MVP. Uso previsto apenas para conferir se o documento recuperado chegou à escrita fiscal.
**Status:** documentada (parcial). Bloqueada por falta de credencial OAuth de integrador. Não é necessária para o cara-crachá ADN × SIEG.

| Aspecto | Situação |
|---|---|
| Documentação | Central do desenvolvedor: https://www.dominiosistemas.com.br/lp-centraldodesenvolvedor-api/ e portal Thomson Reuters (Onvio BR Accounting API). Especificações Swagger 2.0 do portal atualizadas pela última vez em 27/01/2023. |
| Autenticação | **[Oficial]** Token OAuth 2.0 em `POST https://auth.thomsonreuters.com/oauth/token` com `client_id`/`client_secret` emitidos pela Thomson Reuters para a **empresa de software** (contato `api.dominio@thomsonreuters.com`; o pedido inclui Callback URL). O token vai em `Authorization: Bearer`. **[Oficial]** A chave gerada pelo contador no Onvio Gestão (API → Chave → "Nova habilitação") identifica cada empresa cliente e só funciona junto com o token. Uso das chaves liberadas: exclusivo do ERP. |
| Operações (spec oficial, host `https://api.onvio.com.br`) | `GET /dominio/status/v2/integration/info` (status), `GET /dominio/integration/v2/client/info` (empresas liberadas), `POST /dominio/invoice/v2/batches` (**envio de XML, escrita**), `GET /dominio/invoice/v2/batches/{id}` (status do lote enviado). |
| Operações de leitura de notas | **Não há** na especificação: nenhuma operação lista notas já importadas na escrita fiscal. A conferência no Domínio não é automatizável pela API documentada. |
| Sandbox e limites | Não informados. |

**Sondagem de 09/12/2026 (somente GET, sem token OAuth):** quatro chaves de teste por empresa, lidas de
`kv/dominio` no OpenBao local, foram enviadas em `x-integration-key` para
`GET /dominio/integration/v1/activation/info` (rota citada na página de suporte do Domínio, ausente da spec do
portal). Todas, e também chamadas com credenciais inventadas, retornaram HTTP 400 "Failed to decode invalid or
incorrectly formatted token.": o gateway exige o token Bearer antes de avaliar a chave. Resultado: chaves não
avaliadas. `POST .../activation/enable`, que gera chave, não foi chamado.

**O que obter:**

- [ ] Confirmação com a Thomson Reuters de que existe API de **consulta** de documentos fiscais importados.
- [ ] Cadastro do Fiscal Audit como empresa de software e emissão de `client_id`/`client_secret`, com Callback URL definida.
- [ ] Documentação vigente, sandbox e limites.

---

## 7. Relatório nacional (não é API)

Arquivo gerado no portal pelo escritório, importado por upload (ou RPA autorizado). Pendente: portal de origem, formato (CSV/XLSX/PDF), colunas e se cobre emitidas, recebidas ou ambas. **Pedir um relatório real de exemplo**, com dados anonimizados ou tratados conforme autorização.

---

## 8. Receita Federal — Dados abertos do CNPJ (situação cadastral)

Escolhida pelo responsável em 11/12/2026 como fonte da situação cadastral (ativa, baixada etc.) das empresas da carteira. Os arquivos são públicos e baixados por inteiro. Nenhum CNPJ da carteira é enviado a terceiros. APIs de terceiros (por exemplo, ReceitaWS ou BrasilAPI) receberiam os CNPJs da carteira e não foram adotadas. A consulta no site da Receita tem CAPTCHA e não pode ser automatizada.

| Item | Situação |
|---|---|
| Dicionário de dados | **[Oficial]** `https://www.gov.br/receitafederal/dados/cnpj-metadados.pdf` ("Novo Layout para os DADOS ABERTOS do CNPJ", 6 páginas, SHA-256 `0a52d6bd…a5fce0`), lido em 11/12/2026. |
| Colunas de ESTABELECIMENTOS | **[Oficial]** 30 campos, nesta ordem: CNPJ básico, CNPJ ordem, CNPJ DV, identificador matriz/filial, nome fantasia, **situação cadastral** (6º), **data da situação** (7º), **motivo da situação** (8º), cidade no exterior, país, início da atividade, CNAE principal, CNAE secundária, tipo de logradouro, logradouro, número, complemento, bairro, CEP, UF, município, DDD 1, telefone 1, DDD 2, telefone 2, DDD do fax, fax, e-mail, situação especial e data da situação especial. |
| Códigos de situação | **[Oficial]** 01 – NULA, 2 – ATIVA, 3 – SUSPENSA, 4 – INAPTA, 08 – BAIXADA. |
| Separador | **[Oficial]** ponto e vírgula. |
| Aspas, codificação, formato de data, cabeçalho | **[Pendente]** não constam do dicionário. O leitor aceita campos com ou sem aspas, recebe a codificação do chamador e guarda a data sem interpretá-la. Confirmar com um arquivo real. |
| CNPJ alfanumérico | **[Pendente]** o dicionário não trata do tema. O leitor monta o CNPJ com `Cnpj.of`, que aceita os dois formatos. |
| Diretório de download | **[Pendente]** `arquivos.receitafederal.gov.br/` redireciona para um compartilhamento Nextcloud (`/index.php/s/…`). Os caminhos antigos `/dados/cnpj/` e `/dados/cnpj/dados_abertos_cnpj/` retornaram 404. Nomes, divisão e periodicidade dos arquivos não foram confirmados. Nenhum arquivo de dados foi baixado. |
| Implementação | `connectors/rfb-cnpj`: leitor em fluxo de ESTABELECIMENTOS. Guarda apenas CNPJ, código, data e motivo da situação das empresas da carteira. Nome fantasia, endereço, telefones e e-mail não são retidos. Download, extração do ZIP e agendamento ainda não foram implementados. |

---

## Resumo do que pedir

| Para quem | Pedido |
|---|---|
| SIEG | Acesso à API (consulta, download, envio), credencial, documentação vigente, suporte a envio de NFS-e, limites, sandbox |
| Empresas clientes | Autorização formal; certificado A1 (ou procuração ao escritório) entregue por canal seguro |
| Escritório (interno) | Estratégia de certificados; lista de municípios; modelos fiscais e papéis; relatório nacional de exemplo; responsável que aprova envios |
| Thomson Reuters | API de consulta de documentos na escrita fiscal, credenciais OAuth, documentação |
| Prefeituras prioritárias | Web service de consulta, credenciais e regras de uso |

## Fontes consultadas (07/12/2026)

- Manual de contribuintes API ADN v1.1 (03/11/2026): https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/documentacao-atual/manual-contribuintes-api-adn-snnfse-v1-1-20261103.pdf
- Manual de municípios API ADN v2.1, produção restrita (23/11/2026): https://www.gov.br/nfse/pt-br/biblioteca/documentacao-tecnica/producao-restrita/prod-res-manual-municipios-apis-adn-snnfse-v2-1-20261123.pdf
- Guia de utilização das APIs NFS-e Via: https://www.gov.br/nfse/pt-br/nfs-e-via/documentacao-tecnica/anexo-ii-guia-para-utilizacao-das-apis-v1-1.pdf
- NT 2014.002 v1.40 (cópia de terceiros; confirmar no Portal NF-e): https://www.reformatributaria.com/wp-content/uploads/2026/07/NT2014.002_v1.40-WsNFeDistribuicaoDFe-CNPJ-alfa.pdf
- Onvio BR Accounting API — OAuth 2.0: https://developerportal.thomsonreuters.com/onvio-br-accounting-api/documents/authenticating-with-oauth-20
- Domínio — chave de integração por empresa: https://suporte.dominioatendimento.com/central/faces/solucao.html?codigo=8536
- SIEG (indício, catálogo de terceiros): https://jentic.com/apis/sieg.com

## Fontes consultadas (09/12/2026)

- ADN Contribuinte, OpenAPI oficial (acesso com certificado): https://adn.producaorestrita.nfse.gov.br/contribuintes/swagger/v1/swagger.json
- Domínio — Documentação Integração API para ERPs: https://suporte.dominioatendimento.com/central/faces/solucao.html?codigo=8476
- Onvio BR Accounting API (especificações IntegrationResource, ClientInfoResource, InvoiceIntegrationResource): https://developerportal.thomsonreuters.com/onvio-br-accounting-api
- Receita Federal — dicionário de dados abertos do CNPJ (lido em 11/12/2026): https://www.gov.br/receitafederal/dados/cnpj-metadados.pdf
- Relatos de desenvolvedores sobre `cnpjConsulta` no ADN (não oficiais): https://github.com/ticarbovapt/carbohub-gestao/pull/948, https://github.com/contabilidade-01/PortalFiscal_Nescon/pull/10, https://github.com/omartelo/nfse4j/pull/4
