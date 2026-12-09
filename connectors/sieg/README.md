# connector-sieg

Inventário de XMLs no SIEG, somente leitura. Nenhuma rota de envio, manifestação, tags ou certificados é implementada.

- `SiegClient`: JWT em `create-jwt` (`X-Access-Mode: direct`), `contar-xmls`, `baixar-xmls` (NFS-e = `TipoXml` 3, `Take` até 50) e `baixar-xml` por chave. Respeita os limites documentados por API key (baixar-xmls 2/min, contar-xmls 5/min, baixar-xml 20/min), repete após HTTP 429 e renova o JWT uma vez após 401.
- `SiegInventoryReader`: conta, pagina e lê as NFS-e emitidas pela empresa no mês. Só é completo quando a quantidade recebida bate com a contagem e todos os XMLs puderam ser lidos.

A documentação não traz esquema formal da resposta de `baixar-xmls` ("ZIP em base64"); o cliente aceita XML, ZIP, JSON com base64 ou lista de base64, e explica a estrutura recebida quando ela é outra.
