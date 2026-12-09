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
