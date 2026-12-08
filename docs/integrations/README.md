# Integrações externas — o que obter de cada fornecedor

**Verificação documental:** 07/12/2026, por pesquisa web. **Nenhuma chamada autenticada foi feita.**
Nenhum endpoint abaixo está liberado para código; contratos só entram em `contracts/external/` após
leitura do documento oficial vigente.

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
**Status:** documentada (parcial). Teste autenticado pendente.

| Aspecto | Situação |
|---|---|
| Documentação | **[Oficial]** Manual de contribuintes da API ADN, v1.1 de 03/11/2026, em gov.br/nfse (documentação atual). Swagger: https://adn.nfse.gov.br/contribuintes/docs/index.html (produção) e https://adn.producaorestrita.nfse.gov.br/contribuintes/docs/index.html (produção restrita). |
| Operação | **[Oficial]** Método `GET /DFe/{NSU}` de distribuição, atualizado na v1.1 para suportar alternância de perfis e **procurações**. URL base exata a confirmar no Swagger. |
| Autenticação | **[Oficial]** Certificado digital de transmissão (o manual lista erros de certificado inválido e revogado). **[Indício]** mTLS com certificado ICP-Brasil A1 da empresa. |
| Escopo do CNPJ | **[Oficial]** A consulta pode usar CNPJ diferente do certificado desde que tenham o mesmo **CNPJ raiz**. |
| Procuração | **[Oficial]** Suporte a procurações citado na v1.1; **[Desconhecido]** se permite que o certificado do escritório consulte as 130 empresas. Ponto que define quantos certificados serão necessários. |
| Lote / limites | **[Indício]** Até 50 documentos por lote, compactados GZip + Base64. **[Desconhecido]** limites de taxa. |

**O que obter:**

- [ ] Decisão: certificado **A1 de cada empresa** ou **e-CNPJ do escritório com procuração** (confirmar viabilidade no manual v1.1).
- [ ] Certificados A1 (.pfx) das empresas piloto e respectivas senhas, entregues por canal seguro, nunca pelo chat.
- [ ] Autorização formal de cada empresa para o escritório consultar seus documentos fiscais.
- [ ] Leitura integral do manual v1.1 e do Swagger: URL base, formato, paginação, limites, condição de fim da distribuição e janela histórica.

---

## 3. SEFIN Nacional

**Papel no fluxo:** recuperação individual de NFS-e e eventos pela chave de acesso.
**Status:** documentada (parcial). Teste autenticado pendente. **Uso restrito a consultas.**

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

| Serviço | Resultado sem certificado | Operação prevista no Fiscal Audit |
|---|---|---|
| ADN | Falha no handshake TLS; sem resposta HTTP | Distribuição NFS-e por NSU |
| SEFIN | HTTP 403 | Consulta de NFS-e por chave |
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

O certificado já encontrado em `LocalMachine\My` falhou ao abrir a chave privada (`0x80090016`), e o teste Schannel não chegou à resposta HTTP. A seleção por impressão digital pode ser repetida automaticamente quando houver um certificado cuja chave funcione sob a conta executora. A configuração definitiva dos conectores do worker usará referências por empresa no OpenBao.

---

## 6. Domínio / Onvio (Thomson Reuters)

**Papel no fluxo:** fora da escrita no MVP. Uso previsto apenas para conferir se o documento recuperado chegou à escrita fiscal.
**Status:** documentada (parcial).

| Aspecto | Situação |
|---|---|
| Documentação | Central do desenvolvedor: https://www.dominiosistemas.com.br/lp-centraldodesenvolvedor-api/ e portal Thomson Reuters (Onvio BR Accounting API). |
| Autenticação | **[Oficial]** Onvio BR Accounting API usa OAuth 2.0 (token de acesso). **[Oficial]** A integração para ERPs usa **chave de integração cadastrada por empresa cliente** no Onvio (menu API, "Nova habilitação"). |
| Operações de leitura | **[Desconhecido]** Se a API permite consultar notas já importadas na escrita fiscal. Sem isso, a conferência no Domínio não é automatizável. |

**O que obter:**

- [ ] Confirmação com a Thomson Reuters de que existe API de **consulta** de documentos fiscais importados.
- [ ] Credenciais OAuth (client id/secret) do escritório, se aplicável, e o processo de chave por empresa.
- [ ] Documentação vigente e limites.

---

## 7. Relatório nacional (não é API)

Arquivo gerado no portal pelo escritório, importado por upload (ou RPA autorizado). Pendente: portal de origem, formato (CSV/XLSX/PDF), colunas e se cobre emitidas, recebidas ou ambas. **Pedir um relatório real de exemplo**, com dados anonimizados ou tratados conforme autorização.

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
