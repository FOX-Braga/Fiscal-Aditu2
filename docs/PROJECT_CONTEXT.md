# Contexto do Fiscal Audit

O Fiscal Audit é uma camada de controle fiscal para um escritório contábil com cerca de 130 empresas. O sistema deverá comparar o inventário fiscal de referência com o SIEG, investigar divergências, recuperar XMLs originais de fontes autorizadas e acompanhar a entrega ao SIEG até confirmar a incorporação. Domínio e Onvio continuam no fluxo de escrita fiscal do escritório.

## Regras do fluxo fiscal

- Comparar por identidade fiscal, preferencialmente pela chave de acesso, dentro do escopo de empresa, competência e fonte. Valores monetários usam `BigDecimal`.
- Se uma fonte estiver incompleta, indisponível ou com filtros incompatíveis, a auditoria fica inconclusiva. Documentos exclusivos do SIEG vão para investigação.
- Preservar o XML original validado no cofre próprio e registrar SHA-256. A entrega ao SIEG exige autorização, verificação de duplicidade e confirmação por nova consulta. Em caso de timeout, consultar o destino antes de repetir o envio.
- Aplicar isolamento por escritório e empresa no backend. Usar dados fictícios em demonstração e testes e manter segredos de fornecedores no OpenBao.

## Arquitetura vigente

Monólito modular com dois executáveis Java no mesmo reactor Maven. A API concentra autenticação, consultas e comandos. O worker concentra processamento assíncrono e conectores, com scheduler Quartz previsto em perfil próprio. A arquitetura-alvo também prevê React/TypeScript, PostgreSQL, RabbitMQ, armazenamento S3, Keycloak, OpenBao e RPA Python autorizado como contingência.

O ADR-010 decide pelos dois executáveis e conectores na raiz do monorepositório. O ADR-009 define o armazenamento no cofre e a entrega autorizada ao SIEG. O ADR-011 define modos `fake`, `sandbox` e `production`, travas de acesso externo e gestão de segredos.

## Fontes e pendências externas

O SIEG é o destino e a fonte do inventário operacional. O relatório nacional e o ADN são referências de inventário. SEFIN e fontes municipais podem recuperar originais. SEFAZ depende do escopo de NF-e e CT-e. A conferência em Domínio/Onvio depende da disponibilidade de consulta. A matriz existente registra o nível de validação de cada fonte. A retomada dos conectores reais depende de contratos confirmados, amostra comparável do relatório, autorização e credenciais de uma empresa piloto.

## Referências para trabalhar no projeto

O [CLAUDE.md](../CLAUDE.md) define conduta, fases e critérios de aceite. A [Implementação Rev. 2.0](reference/Fiscal_Audit_Implementacao.md) e os [ADRs aceitos](adr/README.md) guiam as decisões técnicas. O [inventário de referências](reference/README.md) registra divergências históricas. Consulte o [status do projeto](PROJECT_STATUS.md) antes de retomar a implementação.
