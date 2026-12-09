package com.fiscalaudit.fiscaldocuments.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * Dados de identificação e valores de uma NFS-e no padrão nacional, extraídos do XML original.
 *
 * <p>O XML original não é guardado aqui: apenas o hash SHA-256 dos bytes recebidos, para comparar a
 * integridade entre fontes. Valores monetários usam {@link BigDecimal}.
 *
 * @param chaveAcesso      50 dígitos, sem o prefixo {@code NFS} do atributo {@code Id}
 * @param numero           número da NFS-e ({@code nNFSe})
 * @param prestador        CNPJ ou CPF do prestador, só dígitos
 * @param tomador          CNPJ, CPF ou NIF do tomador; {@code null} quando ausente
 * @param dataEmissao      {@code dhEmi} da DPS
 * @param competencia      {@code dCompet} da DPS
 * @param valorServico     {@code vServ}
 * @param valorLiquido     {@code vLiq}; {@code null} quando ausente
 * @param situacao         {@code cStat} da NFS-e
 * @param sha256           hash hexadecimal dos bytes do XML recebido
 */
public record NfseDocument(
        String chaveAcesso,
        String numero,
        String prestador,
        String tomador,
        OffsetDateTime dataEmissao,
        LocalDate competencia,
        BigDecimal valorServico,
        BigDecimal valorLiquido,
        String situacao,
        String sha256) {

    public NfseDocument {
        Objects.requireNonNull(chaveAcesso, "chaveAcesso");
        Objects.requireNonNull(prestador, "prestador");
        Objects.requireNonNull(dataEmissao, "dataEmissao");
        Objects.requireNonNull(valorServico, "valorServico");
        Objects.requireNonNull(sha256, "sha256");
    }
}
