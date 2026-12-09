# connector-adn

Leitura da distribuição de NFS-e do ADN Contribuinte. Somente operações GET.

- `AdnDistributionClient`: `GET /DFe/{NSU}?cnpjConsulta=...&lote=...`. Sempre envia `cnpjConsulta`, porque sem ele o ADN rejeita sem código de erro. Recusa URL que não seja HTTPS.
- `WindowsCertificateStore`: mTLS com o certificado do repositório pessoal do Windows, escolhido pela impressão digital. A chave privada não é exportada.
- `AdnInventoryReader`: lê a fila inteira da empresa até `NENHUM_DOCUMENTO_LOCALIZADO`, guarda as NFS-e emitidas por ela no mês e os cancelamentos. Rejeição, falha de rede, limite de páginas ou NSU parado tornam o inventário incompleto.

Contrato e evidências: [docs/integrations/README.md](../../docs/integrations/README.md), seção 2.
