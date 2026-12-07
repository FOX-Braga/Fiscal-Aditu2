# ADR-009 — Armazenamento duplo: cofre próprio e SIEG

**Status:** Aceita
**Data:** 07/12/2026
**Decisor:** responsável pelo projeto (escritório)

## Contexto

O processo manual atual é: gerar o relatório do Ambiente Nacional, comparar com as notas capturadas
pelo SIEG, identificar as ausentes, buscá-las uma a uma e disponibilizá-las. A pergunta em aberto era
onde o documento recuperado deve ficar "pronto para uso": no SIEG, num banco próprio ou em ambos.

## Decisão

Todo XML original recuperado é guardado **nos dois destinos**:

1. **Cofre próprio do Fiscal Audit**: o arquivo original vai para o armazenamento de objetos
   compatível com S3, com chave derivada do SHA-256. Os metadados, a versão, a origem e as evidências
   ficam no PostgreSQL. O cofre é sempre gravado primeiro e é a fonte de evidência do sistema.
2. **SIEG**: o mesmo original é entregue ao SIEG pela operação de envio suportada pelo contrato,
   respeitando o fluxo de entrega: aprovação, consulta prévia, envio, nova consulta e confirmação.

Gravar no cofre próprio não depende do SIEG. Entregar ao SIEG depende do contrato validado, da
autorização vigente e da política de escrita.

## Consequências

- O documento fica disponível no Fiscal Audit (consulta, download autorizado, evidência) mesmo
  quando o SIEG estiver indisponível ou a escrita estiver desligada.
- Uma divergência só é encerrada como **resolvida** depois que o SIEG confirma o documento por nova
  leitura. Estar guardado apenas no cofre corresponde ao estado `XML_VALIDATED` / `WAITING_APPROVAL`,
  não `CONFIRMED`.
- Se a API do SIEG não aceitar o modelo fiscal, a entrega passa a ser assistida: pacote de originais
  para importação pelo fluxo oficial, com operador registrado e confirmação posterior.
- O cofre próprio passa a guardar XML fiscal de longo prazo. Retenção, descarte, backup criptografado
  e controle de acesso exigem política LGPD aprovada pelo escritório antes da produção.
- Domínio e Onvio não recebem escrita no MVP. Continuam alimentados pelo fluxo existente a partir do
  SIEG.

## Alternativas consideradas

- **Somente SIEG:** perde a evidência própria e deixa o documento indisponível se o envio falhar.
- **Somente banco próprio:** não resolve o problema operacional, porque o Domínio e o Onvio continuam
  lendo do SIEG.
