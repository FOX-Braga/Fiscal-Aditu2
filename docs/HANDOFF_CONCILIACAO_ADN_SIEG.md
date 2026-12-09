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
