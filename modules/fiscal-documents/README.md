# fiscal-documents

Leitura de documentos fiscais a partir do XML original, sem alterar o conteúdo.

- `NfseNacionalParser`: extrai chave, número, prestador, tomador, emissão, competência, valores e situação de uma NFS-e do padrão nacional. Guarda só o SHA-256 dos bytes recebidos.
- `SecureXml`: DOM com DTD proibido, sem entidades externas nem XInclude (proteção contra XXE).
- `CompressedPayloads`: base64, GZip e ZIP com limites de tamanho por arquivo, total expandido e entradas (proteção contra ZIP bomb).

Testes: `mvnw -pl modules/fiscal-documents verify`. As fixtures são sintéticas.
