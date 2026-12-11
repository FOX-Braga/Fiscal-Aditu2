# connector-rfb-cnpj

Situação cadastral (ativa, suspensa, inapta, baixada ou nula) das empresas da carteira, lida dos **dados abertos do CNPJ** da Receita Federal. Somente leitura. Nenhum CNPJ da carteira é enviado a terceiros.

- `EstabelecimentosScanner`: lê em fluxo os arquivos ESTABELECIMENTOS. Segue o layout oficial de 30 campos separados por `;` ([dicionário de dados](https://www.gov.br/receitafederal/dados/cnpj-metadados.pdf), lido em 11/12/2026). Guarda apenas CNPJ, código, data e motivo da situação dos CNPJs da carteira.
- `ResultadoSituacoes.situacaoDe(cnpj)`: devolve a situação classificada por `SituacaoCadastral.fromCodigoRfb`. O resultado é `DESCONHECIDA`, nunca `ATIVA`, quando:
  - o CNPJ não foi encontrado;
  - o CNPJ apareceu mais de uma vez;
  - alguma linha foi rejeitada ou nenhum arquivo foi lido.

```java
EstabelecimentosScanner scanner = new EstabelecimentosScanner(cnpjsDaCarteira);
for (Path arquivo : arquivosEstabelecimentos) {
    try (Reader r = Files.newBufferedReader(arquivo, charsetConfirmado)) {
        scanner.ler(r);
    }
}
ResultadoSituacoes resultado = scanner.resultado();
if (resultado.situacaoDe(cnpj).baixada()) { /* CNPJ baixado */ }
```

## Pendências

- Confirmar com um arquivo real a codificação, o uso de aspas e o formato da data. O dicionário oficial não define esses pontos.
- Confirmar o diretório oficial de download (hoje um compartilhamento Nextcloud) e a periodicidade.
- Download, extração segura do ZIP (limites contra ZIP bomb), agendamento e persistência ainda não foram implementados.
