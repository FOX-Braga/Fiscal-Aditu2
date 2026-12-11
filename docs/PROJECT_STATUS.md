# Status do Fiscal Audit

Atualizado em 08/12/2026. Base inspecionada: commit `361130e`.

## Fase 00 — Contexto e diagnóstico

**Status: parcial.** O contexto está consolidado em [PROJECT_CONTEXT.md](PROJECT_CONTEXT.md). A fundação Java existente corresponde a parte da Fase 01. O histórico inspecionado não registra aceite formal de uma fase.

| Critério de aceite | Resultado |
|---|---|
| Inventariar documentação e decisões | CLAUDE.md, referências, arquitetura e ADRs identificados. Os quatro hashes do inventário conferem. A leitura direta dos PDFs permanece pendente. |
| Identificar o código existente e as lacunas | O reactor Maven inclui `shared-kernel`, API e worker fiscal. O núcleo tem UUIDs tipados para empresa e escritório, CNPJ numérico e alfanumérico, competência e valores monetários. API e worker têm sondas de saúde e bloqueiam as demais rotas por padrão. |
| Verificar o ambiente e estabelecer o estado do build | Java 21.0.13.1, Python 3.12.10, distribuição Maven 3.10.2 e Docker Compose 5.8.1 encontrados. Node não foi localizado no PATH. O daemon Docker não respondeu. O wrapper falhou na inicialização. O Maven local em modo offline não encontrou o parent Spring Boot 4.2.0 no cache. Compilação, testes e cobertura permanecem sem resultado nesta sessão. |
| Mapear dependências externas | A [matriz de integrações](integrations/README.md) registra contratos parciais e testes autenticados pendentes. Nenhum serviço fiscal foi consultado nesta sessão. |
| Registrar pendências e retomada | Completar a leitura direta dos PDFs e confirmar o build e o ambiente. Retomar a fundação já iniciada após o aceite da Fase 00 e a autorização para a Fase 01. |

A arquitetura documentada descreve o alvo. O repositório versionado ainda não contém frontend, RPA, Compose, pipeline CI, persistência ou conectores. OIDC, isolamento por empresa e o fluxo fiscal completo ainda não têm implementação verificada. A proteção atual das rotas é provisória.

## Correspondência de fases

A numeração de execução segue o CLAUDE.md. Na Rev. 2.0, P01 e P05 contribuem para o diagnóstico e o planejamento. I01 abrange partes das fases 01–03. P02–P03 mapeiam os contratos da Fase 04. I02 e I04–I07 cobrem a captura, a auditoria, a recuperação, a entrega e a interface das fases 05–09. I08 distribui-se entre as fases 10–12. As fases 13–14 validam capacidade e demonstração. P04, I03 e I09 correspondem à prova autorizada, aos conectores reais e ao piloto. I10 cobre a expansão da Fase 16.

## Protótipo de frontend em modo demonstração (08/12/2026)

Adicionado por pedido do responsável, à frente da ordem de fases ([ADR-012](adr/ADR-012-frontend-em-modo-demonstracao.md)). Não conclui a Fase 09.

- `apps/web`: React 19 + TypeScript strict + Vite 8 + Tailwind 4 + Radix + TanStack Query + Zod + React Router 7. Telas: painel, empresas, auditorias, divergências, recuperações (com aprovação de envio simulada), integrações e histórico.
- Opera só com dados fictícios em memória (adaptador de demonstração atrás da porta `FiscalAuditApi`); faixa de aviso fixa em todas as telas. Nenhuma chamada a serviço externo.
- Verificação executada em 08/12/2026 com Node 24.23.0 (via fnm, fora do PATH da sessão de agente): `npm run verify` concluiu com typecheck, lint, 61 testes aprovados (0 reprovados) e build de produção. `npm audit`: 0 vulnerabilidades. Cobertura não medida.
- Pendências: login OIDC, adaptador HTTP para `/api/v1`, telas de certificados, documentos, automações, relatórios, usuários e configurações, testes E2E com Playwright, divisão do pacote JS (563 KB).

## Ambiente local e preparação do SIEG (08/12/2026)

- Docker Desktop iniciado. O Compose local define PostgreSQL 17.12, RabbitMQ 4.3.8 e OpenBao 2.7.3 com volumes persistentes. As senhas geradas no `.env` pertencem somente à infraestrutura local.
- Os três contêineres estão em execução. Verificação local: PostgreSQL retornou `1` em `SELECT 1`, RabbitMQ respondeu ao ping, e OpenBao respondeu na porta 8200 com `initialized: false`, aguardando a custódia das chaves de desbloqueio.
- API e worker iniciados com os JARs já existentes. Ambos retornaram `UP` em `/actuator/health` nas portas locais 8080 e 8081. O Vite que já estava ativo retornou HTTP 200 na porta 5173. A suíte do painel aprovou 61 testes com um worker e timeout ampliado, após dois timeouts na primeira execução.
- A aplicação continua em demonstração, com chamadas e escritas externas desativadas. A credencial compartilhada no chat não foi persistida. O [procedimento local do OpenBao](../infra/openbao/README.md) registra o caminho de cadastro da credencial substituta. O conector e a homologação autorizada ainda estão pendentes.

- OpenBao local reiniciado a pedido do desenvolvedor. O volume exclusivo do cofre foi recriado e a API confirmou `initialized: false`.

## Consulta local ao SIEG

- A tela Integrações oferece teste de conexão real com a API direta do SIEG em desenvolvimento. A ponte temporária lê `kv/SIEG` no OpenBao, consulta o intervalo de NSUs e retorna apenas o resultado da verificação. Os dados do painel continuam demonstrativos. Veja o [ADR-013](adr/ADR-013-consulta-local-sieg.md).
- Para executar o fluxo real a partir do painel, o processo do Vite precisa receber um token de leitura do OpenBao conforme o [README do frontend](../apps/web/README.md).

## Diagnóstico do ADN

- O HTTP 503 exibido no painel pertence à massa de demonstração. Os detalhes da integração, auditoria e histórico agora identificam esse cenário.
- O Swagger de Produção Restrita não retornou código HTTP no teste local. Sem certificado, o Schannel encontrou um alerta TLS. Com o certificado instalado, o Schannel não conseguiu adquirir a credencial e o Windows retornou `0x80090016` ao abrir a chave privada. A causa dessa falha de chave ainda depende de verificar o provedor e a conta do Windows que executará a integração.
- O script [Test-AdnConnection.ps1](../scripts/powershell/Test-AdnConnection.ps1) usa um certificado explicitamente selecionado por impressão digital e repositório do Windows. Ele testa apenas o Swagger oficial de Produção Restrita e mantém a validação TLS. A distribuição real segue sem validação autenticada.

## ADN autenticado e Domínio/Onvio (09/12/2026)

Testes manuais somente de leitura, autorizados pelo desenvolvedor. Detalhes e evidências na [matriz de integrações](integrations/README.md), seções 2 e 6.

- **Certificado:** e-CNPJ A1 importado em `CurrentUser\My` pela conta executora. A chave privada abriu, e o diagnóstico retornou HTTP 200 no ADN e na SEFIN em produção restrita. O erro `0x80090016` não se repetiu.
- **Contrato do ADN:** a especificação OpenAPI oficial foi baixada com o certificado. Ela tem três operações GET: `/DFe/{NSU}`, `/DFe/PrimeiroNSU/{data}` e `/NFSe/{ChaveAcesso}/Eventos`.
- **Distribuição do ADN:**
  - Sem `cnpjConsulta`, a resposta foi `REJEICAO` sem código de erro, em produção restrita e em produção.
  - Com `cnpjConsulta`, a resposta foi HTTP 200 com uma NFS-e, tanto em produção restrita (próprio CNPJ, `CnpjBase`) quanto em produção (outra empresa, `Procuracao`).
  - O XML veio em GZip + base64, com raiz `<NFSe>` e assinatura XMLDSIG.
  - Os XMLs foram descartados após a verificação. CNPJs e conteúdo fiscal não foram registrados.
- **Estratégia de certificados:** o e-CNPJ do escritório com procuração de cada empresa é tecnicamente viável. Pendências:
  - levantar quais empresas outorgaram procuração;
  - leitura em lote e paginação;
  - limites de requisição;
  - regra de avanço do NSU.
- **Domínio/Onvio:** as quatro chaves de teste do Onvio não foram avaliadas. O gateway exige um token OAuth da Thomson Reuters (`client_id`/`client_secret` de empresa de software), que o escritório não possui. A especificação oficial não tem operação para ler notas importadas. Por isso, o Domínio não é necessário para o cara-crachá ADN × SIEG.
- Não houve alteração de código nem teste automatizado. Nada foi commitado.

## Homologação de serviços fiscais

- O diagnóstico PowerShell também seleciona SEFIN, distribuição NF-e, distribuição CT-e e a página de homologação de Campo Grande/MS. As sondagens acessam metadados públicos ou o portal; a configuração de certificado é feita por impressão digital e não exporta a chave privada.
- A página municipal vigente documenta a migração para RTC/DPS e a descontinuação do ABRASF. A página da aplicação de homologação retornou HTTP 200. O endpoint DPS de emissão não foi chamado.
- A matriz [Integrações](integrations/README.md) registra os resultados sem certificado, a configuração do Windows e os limites de cada sondagem. A validação autenticada continua pendente até haver uma chave privada utilizável pela conta executora.

## Login OIDC e administração de CNPJs (08/12/2026)

- Implementação: perfil `identity` da API (BFF com Authorization Code + PKCE S256 no Keycloak 26.8.2, cookie de sessão HttpOnly, CSRF), banco `fiscal_access` com Flyway próprio e painel `/acesso` no modo `dev:identity`. Veja [ACCESS.md](ACCESS.md) e o [ADR-014](adr/ADR-014-identidade-e-vinculos-cnpj.md).
- Verificação executada: `mvnw -pl apps/api -am verify` aprovou 25 testes da API e 70 do núcleo compartilhado, com 0 falhas.
  - 13 testes de segurança de identidade.
  - 1 teste contra PostgreSQL real, em banco descartável `fiscal_access_test`.
  - 10 testes de segurança e saúde.
  - 1 teste de arquitetura.
- O `repackage` final do JAR falhou porque a API já em execução (`java -jar …api-0.1.0-SNAPSHOT.jar`) mantinha o arquivo aberto. O JAR em `target/` não foi regenerado. É preciso parar essa instância e executar `mvnw -pl apps/api -am package` novamente.
- Frontend: `npm run verify` executou typecheck e lint, aprovou 69 testes com 0 falhas e gerou o build. `npm run build:identity` também gerou o build sem erros.
- Keycloak local: realm `fiscal-audit` importado, e o documento de descoberta respondeu HTTP 200.
- Pendências:
  - Login interativo de ponta a ponta. Depende de o administrador definir a credencial temporária de `administrador-fiscal` no console do Keycloak.
  - Testes E2E com Playwright.
  - Integração do painel autenticado com as demais telas, que seguem em demonstração.
  - Nada foi commitado.
- Atualização: o OTP foi retirado das ações obrigatórias do realm e dos usuários locais. O login agora usa o tema próprio `fiscal-audit`, em pt-BR, com entrada por e-mail. Veja o [ADR-014](adr/ADR-014-identidade-e-vinculos-cnpj.md).
- O usuário local `joaogabrielbraaa@gmail.com` foi criado como administrador do painel (`FA_ACCESS_ADMIN_SUBJECT` no `.env`), com senha temporária.

## Cadastro das empresas do escritório (10/12/2026)

- A pedido do responsável, as empresas da planilha interna "Relação de empresas" foram cadastradas no banco local `fiscal_access`. A gravação usou o papel `fa_access`, numa única transação, com a mesma regra de `Cnpj.of` e `ON CONFLICT (cnpj) DO NOTHING` de `AccessStore.addCompany`.
- Resultado: a planilha tem 108 linhas com empresa, das quais 102 têm CNPJ válido. Uma delas já existia, então 101 foram incluídas. O banco tem 102 empresas e confere com a planilha, sem faltas nem sobras.
- Não foram cadastradas cinco linhas sem CNPJ (RAMPO, M.C BATISTELA MT/FL01/FL02 e DUTRA) nem uma linha com CNPJ repetido (LUCAS ELESBAO, igual a ELESBÃO).
- Matriz e filiais com o mesmo nome curto receberam sufixo `MT` ou `FL <estabelecimento>` (PARK MAIS e REDE).
- A empresa que já existia, cadastrada como "maiara fabro", foi renomeada para "MAYARA MT", como consta na planilha.
- IE e IM da planilha não foram gravadas porque o esquema atual não tem essas colunas. Nenhum CNPJ ou dado da planilha foi versionado.
- **11/12/2026:** a pedido do responsável, e com confirmação explícita, 24 empresas foram removidas do banco local `fiscal_access`, numa única transação com o papel `fa_access`. A transação conferia a contagem esperada e a ausência de rodada em execução. O banco passou de 102 para 78 empresas.
  - Removidas: AGRO I, AL TRANSPORTES, ANDRE MIRANDA, CONCREART, GILMAR, LL SERV., JRP, M.A. SERVIÇOS, MAYARA FL05, MGR- INC FL01, FL02 e FL04, MORENO, ROSA, SAUDE+ CARTÃO, SAUDE+ CLINICA, SIMPLIFICA, SUZUTEC, TRÍADE e TRINITA FL01, FL02, FL03, FL04 e MT.
  - O `ON DELETE CASCADE` apagou os itens dessas empresas nas rodadas automáticas anteriores. Nenhuma delas tinha vínculo de usuário nem documentos da fila do ADN.
  - As pastas de relatórios em `FA_ACCESS_AUDIT_REPORTS` foram mantidas no disco.
  - A API não tem operação de exclusão de empresa, por isso a remoção foi feita por SQL.

## Retentativa de falhas transitórias do ADN (10/12/2026)

- Sintoma: a auditoria de 10/2026 (emitidas, por competência) da empresa do próprio escritório ficou INCONCLUSIVA com `IOException - HTTP/1.1 header parser received no bytes (NSU 0)`. O ADN encerrou a conexão sem enviar resposta. As auditorias de outras empresas, feitas um minuto antes com o mesmo certificado, leram o ADN normalmente.
- Reprodução: a mesma consulta, feita minutos depois com o mesmo worker e o mesmo certificado em modo somente leitura, leu a fila até o NSU 713 em 16 páginas e terminou CONCLUSIVA, com 18 notas em comum e 0 alertas. A causa foi uma queda momentânea do lado do ADN. O defeito do sistema era desistir já na primeira falha.
- Correção: `AdnUnavailableException` passou a distinguir falhas transitórias (erro de rede ou timeout, HTTP 429 e 5xx). Nesses casos, o `AdnInventoryReader` repete a mesma página até 4 vezes, com backoff exponencial de 2, 4 e 8 s e jitter de até 50%. Rejeições e respostas ilegíveis não são repetidas. Esgotadas as tentativas, a auditoria continua INCONCLUSIVA e o motivo registra o número de tentativas. A consulta é um GET somente leitura, então repetir não altera nada no ADN.
- Testes: há 6 testes novos em `AdnInventoryReaderTest`, entre eles um servidor local que fecha a conexão sem responder. `mvnw -pl workers/fiscal-worker -am package` aprovou 173 testes, com 0 falhas. O JAR do worker foi regerado, e uma execução real somente leitura com ele terminou CONCLUSIVA. Nada foi commitado.

## Painel geral separado de Auditorias (10/12/2026)

- A pedido do responsável, o Painel deixou de repetir a tela de Auditorias.
  - O Painel mostra a visão geral: pesquisa de empresas, indicadores, avisos e últimas auditorias. Para administradores, mostra também a gestão de usuários.
  - Auditorias mantém o gráfico e o resultado por empresa, agora com pesquisa e filtros.
  - Empresas ganhou cartões com pesquisa.
  - A administração foi para a nova rota `/usuarios`, com pesquisa na lista de acessos.
  - Os certificados do escritório foram para Integrações.
- API: `GET /api/v1/access/overview` devolve as empresas autorizadas, com a última execução de cada uma, e as 12 execuções mais recentes. O endpoint lê só os relatórios gravados. O isolamento por usuário é o mesmo de `/companies`. A carteira de 102 empresas passou de 102 chamadas para uma.
- Responsividade: em telas abaixo de 1024 px, o menu lateral fica recolhível, com botão, fechamento por Esc e fundo escurecido. As linhas das tabelas da carteira se reorganizam em telas estreitas. O conteúdo vai até 1440 px, e o tipo fica um pouco maior a partir de 1536 px.
- Testes:
  - Web: `npm run typecheck`, `npm run lint`, 82 testes do Vitest (0 falhas) e `npm run build:identity` concluídos. Há 5 testes novos: pesquisa por nome sem acento e por CNPJ, avisos e últimas auditorias no Painel, aviso do cofre e lista de usuários para o administrador, e filtro de pendências.
  - API: 43 testes, com 0 falhas e 1 ignorado. O ignorado é o teste de PostgreSQL, que exige banco descartável. Há 1 teste novo de `/overview`, que cobre isolamento, 401 e 403.
- A API foi reempacotada e reiniciada com o JAR novo em 10/12/2026, às 10:12, pelo `Start-AccessApi.ps1`. A saúde respondeu 200, e `/overview` respondeu 401 sem sessão. A API anterior devolvia 403 ao administrador `admin` no Painel novo porque não tinha a rota. O perfil do `admin` já estava correto no `.env`. Não houve verificação visual no navegador autenticado. Nada foi commitado.

## Auditoria automática da carteira (10/12/2026)

- O administrador escolhe, em **Automações** (`/automacoes`):
  - de quantos em quantos dias a carteira inteira é auditada: diária, semanal, quinzenal, mensal ou de 1 a 90 dias;
  - o horário, em Brasília, e a primeira data, que é opcional;
  - a competência: mês anterior ou atual;
  - o tipo de nota e a base do período.
- O administrador também pode disparar uma rodada na hora, acompanhar o progresso e cancelar a rodada.
- O servidor executa as rodadas em segundo plano, mesmo com o navegador fechado. As empresas são auditadas uma por vez, somente leitura, pelo mesmo worker das auditorias avulsas.
- Painel do gestor (somente administrador): mostra o quadro "Auditoria automática", com a rodada em andamento, a próxima data e as empresas da última rodada que precisam de atenção. Precisam de atenção as empresas com notas faltando no SIEG, divergentes, só no SIEG ou sem resultado final.
- Banco: a migração `V3__audit_automation.sql` cria as tabelas `audit_schedule`, `audit_batch` e `audit_batch_item`. A migração foi aplicada ao banco local em 10/12/2026, às 10:47. As regras garantidas pelo próprio banco são:
  - um único lote em execução;
  - agenda ativa sempre com data da próxima execução;
  - domínios de situação.
- API, somente administrador e com CSRF nas escritas:
  - `GET /admin/automation`;
  - `PUT /admin/automation/schedule`;
  - `POST /admin/automation/run`;
  - `POST /admin/automation/batches/{id}/cancel`;
  - `GET /admin/automation/batches/{id}`.
- Decisão: ADR-015, que registra o uso de agendamento próprio com reserva no PostgreSQL em vez de Quartz nesta etapa.
- Testes:
  - API: 57 testes, 0 falhas, 2 ignorados sem banco descartável. Os novos são `AutomationScheduleTest` (4), `AuditAutomationTest` (8) e mais 1 em `IdentitySecurityTest`, que cobre 401/403, CSRF e validação.
  - `AutomationStorePostgresTest` e `AccessStorePostgresTest` passaram num banco descartável (`fa_automation_check`), removido em seguida. O teste cobre a reserva única, o lote único, a ordem dos itens, as contagens e a interrupção.
  - Web: typecheck, lint, build e 85 testes do Vitest (0 falhas, 3 novos).
- A API foi reiniciada com o JAR novo. `/admin/automation` respondeu 401 sem sessão. Não houve verificação visual autenticada, e nenhuma rodada real foi disparada. Nada foi commitado.

## Rodada da carteira: lentidão, chave 1.02 e conferência do SIEG (10/12/2026, tarde)

- **Rodada "parada".** Não travou. A filial REDE FL 0008 tem mais de 100.000 documentos na fila do ADN: leu 2.000 páginas em 38 min, bateu no limite e ficou inconclusiva; em seguida a mesma fila é lida de novo para as recebidas. Correção definitiva depende do cursor de NSU por empresa (Fase 05). Proteção adicionada: `AdnDistributionClient.sendWithin` e `SiegClient.send` agora limitam o tempo até o último byte da resposta (o `HttpRequest.timeout` do JDK só cobre os cabeçalhos); estouro vira falha transitória no ADN e erro do SIEG, nunca espera infinita.
- **Erro nosso corrigido — chave do leiaute 1.02.** O `NfseNacionalParser` exigia `NFS` + 50 dígitos; as NFS-e 1.02 trazem letras no código numérico. Efeito: no SIEG a auditoria ficava inconclusiva (OKISHIMA, LUIZ FERREIRA); **no ADN as notas eram descartadas sem tornar a auditoria inconclusiva** (56 notas em 6 empresas: CENTRO OESTE, GLAUCI, LL SERV., LUIZ FERREIRA, OKISHIMA, PRÓX. EMBARQUE). Agora o parser aceita `[0-9A-Z]{50}` e o `AdnInventoryReader` marca a leitura como incompleta quando alguma NFS-e da fila não pode ser lida. Essas 6 empresas devem ser auditadas de novo com o worker novo.
- **Conferência das faltantes no SIEG (sonda somente leitura, XMLs apagados depois).** As 151 notas faltantes conferidas por chave na rodada voltaram ausentes (`Erro no Download`), e uma chave de controle presente voltou com XML. Nenhuma nota apontada como faltante foi encontrada pela chave. As faltantes vêm de CNPJs sem captura de NFS-e no SIEG (ex.: uma filial com 0 documentos de qualquer tipo de agosto a novembro; uma empresa com NF-e no SIEG e nenhuma NFS-e) ou de capturas parciais (notas 1–3 presentes e 4–18 do mesmo dia ausentes). Detalhes em `docs/integrations/README.md`.
- **Inconclusivas da rodada:** 11 por conexão encerrada pelo ADN (repetir), 3 por falta de procuração (E2245, ação do escritório no Portal Nacional), 4 por XML do SIEG não lido (chave 1.02, corrigida; layouts municipais de São Paulo e e-Nota, ainda não suportados).
- **Testes:** fiscal-documents 41, connector-adn 19, connector-sieg 16, fiscal-worker 17, API 57 (2 ignorados sem banco descartável), todos sem falhas; web typecheck, lint e 85 testes do Vitest (uma execução anterior teve 1 falha intermitente que não se repetiu).
- **Implantação:** o JAR do worker só é refeito quando a rodada em andamento terminar, para não trocar o arquivo durante uma auditoria. Nada foi commitado.

## Leitura incremental da fila do ADN (10/12/2026, ADR-016)

- **Problema:** a fila do ADN era lida inteira, desde o NSU 0, em toda auditoria e para cada tipo de nota. Uma filial com mais de 100.000 documentos nunca terminava (limite de 2.000 páginas) e tomava cerca de 80 minutos por rodada.
- **Solução:**
  - A migração `V4__adn_queue_cursor.sql` guarda, por empresa, o último NSU gravado (`adn_queue_cursor`) e as NFS-e e cancelamentos da fila (`adn_document`). A NFS-e fica com o XML original em GZip, o SHA-256 e os campos de filtro.
  - Antes de cada auditoria, a API exporta `adn-base.jsonl` com o cursor e as notas que podem ser do mês.
  - O worker lê só o que vem depois do cursor e grava os documentos novos em `adn-novos.jsonl`, com uma marca por página.
  - Ao fim, a API grava os documentos e avança o cursor na mesma transação, até a última página completa, mesmo que a execução tenha sido interrompida.
  - Filas grandes avançam até 2.000 páginas por execução.
- **Código:**
  - `AdnInventoryReader` ganhou `Base` e `Destino`;
  - `AdnInventory` ganhou `nsuInicial` e `documentosDaBase`;
  - novos: `AdnQueueFiles` (worker), `AdnQueue` e `AdnQueueStore` (API);
  - alterados: `CompanyAudits` (exporta a base e grava os novos), `AccessStore` (expõe o `DataSource`) e `IdentityConfiguration`.
- **Testes:**
  - connector-adn: 23, com 4 novos de cursor;
  - fiscal-worker: 20, com 3 novos do formato dos arquivos;
  - API: 59, sem falhas; 3 ignorados sem banco descartável;
  - `AdnQueueStorePostgresTest`, `AutomationStorePostgresTest` e `AccessStorePostgresTest` passaram num banco descartável (`fa_queue_check`), removido depois. Eles cobrem a página cortada descartada, a repetição sem duplicar, a exportação só do mês, a releitura de nota antes ilegível e a linha inválida sem avançar o cursor.
- **Pendências:**
  - XML no PostgreSQL, e não no MinIO (desvio registrado no ADR-016).
  - A política de retenção dos XMLs guardados precisa da aprovação do escritório (LGPD).
  - A primeira auditoria de cada empresa depois da implantação ainda lê a fila inteira.


## Certificado do escritório renovado (.pfx + .p7b) e queda do banco (10/12/2026, 15h)

- **Sintoma:** o envio do certificado PF (.pfx vencido + certificado renovado) era recusado com "Não foi possível ler o certificado. Confira o arquivo e a senha.", mesmo com a senha certa.
- **Causa:** o .p7b da AC traz a cadeia na ordem raiz → AC → AC emissora. Ao remontar o A1 (chave do .pfx + certificado renovado), o Java recusava a cadeia fora de ordem (`KeyStoreException: Certificate chain is not valid`), e a mensagem genérica culpava a senha. A ordem foi reproduzida com os certificados públicos do .p7b e uma chave sintética.
- **Correção:**
  - `CompanyCertificates.chainOf` monta a cadeia na ordem certificado → AC → raiz, a partir do .p7b/.cer e da cadeia antiga, e deixa de fora certificados que não ligam;
  - falhas de leitura passam a registrar a classe e a mensagem da biblioteca no log `fiscal-audit.certificados`, sem senha e sem conteúdo.
- **Teste:** `juntaPfxComP7bQueTrazACadeiaNaOrdemInversa`, com AC e raiz sintéticas e o .p7b na ordem inversa. Ele falha sem a correção, com a mesma mensagem que o usuário viu. API: 60 testes, 0 falhas, 3 ignorados (PostgreSQL).
- **Queda às 14:29:**
  - o PostgreSQL reiniciou os processos internos (log: "server process exited with exit code 2") e o OpenBao ficou inacessível por alguns segundos;
  - a rodada `511cfeca` parou em 181 de 204 e ficou marcada `EM_EXECUCAO` até a API reiniciar, quando virou `INTERROMPIDA`;
  - causa raiz não identificada; nenhum container reiniciou, e disco e memória estavam normais.
  - **Pendência:** a automação não deveria parar o lote por uma falha passageira do banco.
- **Implantação:** às 14:59 foram gerados os JARs da API e do worker (fila do ADN, ADR-016, e correção do certificado). A API foi reiniciada, e a migração V4 foi aplicada com sucesso.

## Automação resistente a quedas rápidas do banco (10/12/2026, 15h10)

- **Antes:** uma falha de conexão com o PostgreSQL no meio do lote parava a rodada inteira (`INTERROMPIDA`, como às 14:29). Se o banco ainda estivesse fora no encerramento, o lote ficava `EM_EXECUCAO` até a API reiniciar.
- **Agora:**
  - `AuditAutomation.durable` repete as gravações do lote quando o erro é de disponibilidade do banco (`DataAccessResourceFailureException`, `TransientDataAccessException`, `RecoverableDataAccessException`). Isso vale para ler os itens, marcar a empresa em auditoria, registrar o resultado e encerrar o lote.
  - As esperas são de 2, 5, 10, 20, 40, 60, 120 e 180 s, com variação aleatória de até 20%: cerca de 7 minutos no total.
  - O resultado de uma empresa já auditada não se perde.
  - Erros que não são de disponibilidade (SQL errado, constraint) não são repetidos e sobem na hora.
  - Esgotadas as tentativas, o lote é interrompido como antes. Se nem o encerramento for gravado, a próxima inicialização da API marca o lote como `INTERROMPIDA`.
- **Testes:** `quedaRapidaDoBancoNaoParaOLoteNemPerdeOResultado` e `bancoForaPorMuitoTempoInterrompeOLoteEErroDeProgramaNaoERepetido`. API: 62 testes, 0 falhas, 3 ignorados (PostgreSQL).
- **Limitação:** se o OpenBao cair durante a auditoria de uma empresa, ela termina `INCONCLUSIVA` (o worker registra o motivo), e não é repetida automaticamente.
- **Implantação:** API reiniciada às 15:10 com a correção.

## Situação cadastral do CNPJ pelos dados abertos da RFB (11/12/2026)

- **Pedido:** identificar se o CNPJ de uma empresa está ativo ou baixado. Como fonte, o responsável escolheu os dados abertos do CNPJ da Receita Federal. Nenhum CNPJ da carteira é enviado a terceiros.
- **Contrato:** o dicionário oficial (`cnpj-metadados.pdf`, gov.br) foi lido. Os detalhes estão na [matriz de integrações](integrations/README.md), seção 8.
  - **Oficial:** ordem das 30 colunas de ESTABELECIMENTOS, separador `;` e códigos 01 NULA, 2 ATIVA, 3 SUSPENSA, 4 INAPTA e 08 BAIXADA.
  - **Pendente:** codificação, aspas, formato da data e diretório de download.
- **Implementado:**
  - `SituacaoCadastral` (shared-kernel) classifica pelo rótulo ou pelo código oficial. Valor vazio ou desconhecido vira `DESCONHECIDA` e nunca conta como ativo.
  - Novo módulo `connectors/rfb-cnpj`: `EstabelecimentosScanner` lê em fluxo e guarda só CNPJ, código, data e motivo dos CNPJs da carteira.
  - `ResultadoSituacoes` devolve `DESCONHECIDA` para CNPJ ausente ou repetido, e também quando a leitura tem linhas rejeitadas.
- **Testes:** `mvnw -pl modules/shared-kernel,connectors/rfb-cnpj -am install` passou. shared-kernel: 117 testes, 0 falhas. rfb-cnpj: 18 testes, 0 falhas. Cobertura de linhas de 100% nos dois módulos; branches em 98,8% e 95,6%.
  - **Ambiente:** na primeira tentativa, a JVM de testes caiu por falta de memória nativa: a máquina tem 4 GB, com 24 MB livres. A repetição passou com `JAVA_TOOL_OPTIONS=-Xss512k -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:+UseSerialGC -Xmx256m`.
- **Não feito:**
  - download dos arquivos, extração segura do ZIP, agendamento mensal, persistência e exibição no painel;
  - teste com arquivo real.
  - Nenhum arquivo de dados da RFB foi baixado.

## Testes de segurança da API e do painel (11/12/2026)

- **Pedido:** testes unitários e de segurança detalhados. Escopo: SQL injection, script no nome (XSS), tentativa de virar administrador alterando valores no navegador e força bruta. Entregar também uma coleção do Postman.
- **Falhas encontradas e corrigidas:**
  - **Senha no log.** O `DefaultHandlerExceptionResolver` gravava em WARN o valor rejeitado dos campos inválidos, por exemplo a senha curta de uma nova credencial, e também as cargas do atacante (risco de log injection). O novo `AccessErrors` responde 400 sem corpo e registra só os nomes dos campos.
  - **Limite de login frágil.** O `LocalLoginThrottle` dependia de `getServletPath()` e deixava de contar tentativas quando esse valor vinha vazio. Agora usa `PathPatternRequestMatcher` para `POST /api/v1/access/login`.
- **Testes novos:**
  - `SecurityAttackSurfaceTest` (164);
  - `LocalLoginThrottleTest` (6);
  - `LoginRealServerTest` (2, Tomcat real: fixação de sessão e força bruta);
  - `Access.security.test.tsx` (21, XSS no painel).
- **Verificação ao vivo:** `tests/security/Invoke-LiveSecurityChecks.ps1` fez 54 verificações contra a API e o painel locais, e todas passaram.
- **Postman:** a coleção `tests/security/postman/` tem 58 requisições e um guia em `tests/security/README.md`. As pastas sem login (00, 01 e 04) foram executadas: 82 de 82 asserções aprovadas. As pastas 02 e 03 precisam de credenciais de teste e não foram executadas.
- **Resultados:**
  - `verify` da API: 234 testes, 0 falhas, 7 ignorados (3 PostgreSQL opcionais e 4 GET no teste de CSRF). O build terminou com erro só no `repackage`, porque a API em execução prendia o JAR. O JAR foi regerado com `package -DskipTests` com a API parada, e a API foi reiniciada com as correções.
  - Vitest de segurança: 21 de 21. `tsc` e `eslint` sem erros.
- **Sem vulnerabilidade encontrada:**
  - SQL injection (todo SQL é parametrizado);
  - IDOR;
  - CSRF;
  - escalonamento por cabeçalhos, claims ou parâmetros forjados;
  - XSS armazenado e refletido;
  - path traversal;
  - Actuator;
  - leitura de `.env` pelo Vite (o `/@fs` responde 403; os demais caminhos devolvem o `index.html`).
- **Pendências de segurança:**
  - Atrás de proxy, todos os clientes compartilham o IP 127.0.0.1. O limite de 10 tentativas por minuto e o teto global de 80 permitem bloquear o login de todos. Em produção, é preciso repassar o IP real por proxy confiável.
  - Não há bloqueio por conta: a janela é fixa, de 1 minuto.
- **Ambiente:** em 11/12/2026 às 09h, o Windows registrou memória virtual insuficiente (WSL cerca de 2 GB, Java cerca de 1,5 GB). A API voltou com `-Xmx512m`.
- **Nada foi commitado.**

