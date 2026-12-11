package com.fiscalaudit.connectors.rfbcnpj;

import com.fiscalaudit.shared.Cnpj;
import com.fiscalaudit.shared.SituacaoCadastral;
import java.util.Objects;

/**
 * Situação cadastral de um estabelecimento da carteira, como consta no arquivo ESTABELECIMENTOS.
 *
 * <p>Somente os campos necessários são retidos (minimização de dados). Data e motivo ficam como
 * vieram do arquivo: o dicionário oficial não define o formato da data, e a tabela de motivos é
 * um arquivo de domínio à parte.
 *
 * @param cnpj CNPJ montado a partir de CNPJ básico, ordem e DV
 * @param situacao situação classificada pelo código oficial
 * @param codigoSituacao código como veio no arquivo (por exemplo, {@code 08})
 * @param dataSituacao data do evento da situação, sem interpretação
 * @param motivoSituacao código do motivo da situação, sem interpretação
 */
public record SituacaoEstabelecimento(
        Cnpj cnpj,
        SituacaoCadastral situacao,
        String codigoSituacao,
        String dataSituacao,
        String motivoSituacao) {

    public SituacaoEstabelecimento {
        Objects.requireNonNull(cnpj, "cnpj");
        Objects.requireNonNull(situacao, "situacao");
        Objects.requireNonNull(codigoSituacao, "codigoSituacao");
        Objects.requireNonNull(dataSituacao, "dataSituacao");
        Objects.requireNonNull(motivoSituacao, "motivoSituacao");
    }
}
