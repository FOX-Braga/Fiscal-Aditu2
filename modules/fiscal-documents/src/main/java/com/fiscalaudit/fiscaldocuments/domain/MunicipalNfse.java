package com.fiscalaudit.fiscaldocuments.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * NFS-e no layout municipal ABRASF (por exemplo {@code ConsultarNfseResposta}). Não tem chave de acesso nacional:
 * a identidade é o número municipal com o prestador e o código de verificação.
 *
 * @param espelhoNacional a prefeitura declara que a nota foi emitida pelo sistema nacional (é cópia de uma NFS-e
 *                        nacional, não um documento fiscal à parte)
 * @param cancelada       há confirmação de cancelamento com sucesso
 * @param competencia     {@code Competencia} do layout municipal; {@code null} quando ausente
 */
public record MunicipalNfse(
        String numero,
        String codigoVerificacao,
        String prestador,
        String tomador,
        LocalDate dataEmissao,
        BigDecimal valorServico,
        BigDecimal valorLiquido,
        boolean espelhoNacional,
        boolean cancelada,
        String sha256,
        LocalDate competencia) {

    public MunicipalNfse(String numero, String codigoVerificacao, String prestador, String tomador, LocalDate dataEmissao,
            BigDecimal valorServico, BigDecimal valorLiquido, boolean espelhoNacional, boolean cancelada, String sha256) {
        this(numero, codigoVerificacao, prestador, tomador, dataEmissao, valorServico, valorLiquido, espelhoNacional,
                cancelada, sha256, null);
    }
}
