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
 * @param chaveAcesso      50 dígitos ou letras maiúsculas (leiaute 1.02), sem o prefixo {@code NFS} do atributo {@code Id}
 * @param numero           número da NFS-e ({@code nNFSe})
 * @param prestador        CNPJ ou CPF do prestador, só dígitos
 * @param tomador          CNPJ, CPF ou NIF do tomador; {@code null} quando ausente
 * @param dataEmissao      {@code dhEmi} da DPS
 * @param competencia      {@code dCompet} da DPS
 * @param valorServico     {@code vServ}
 * @param valorLiquido     {@code vLiq}; {@code null} quando ausente
 * @param situacao         {@code cStat} da NFS-e
 * @param sha256           hash hexadecimal dos bytes do XML recebido
 * @param campos           campos do relatório por nome de tag do leiaute (texto do XML, sem conversão)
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
        String sha256,
        java.util.Map<String, String> campos) {

    public NfseDocument(String chaveAcesso, String numero, String prestador, String tomador, OffsetDateTime dataEmissao,
            LocalDate competencia, BigDecimal valorServico, BigDecimal valorLiquido, String situacao, String sha256) {
        this(chaveAcesso, numero, prestador, tomador, dataEmissao, competencia, valorServico, valorLiquido, situacao,
                sha256, java.util.Map.of());
    }

    public NfseDocument {
        campos = campos == null ? java.util.Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(campos));
        Objects.requireNonNull(chaveAcesso, "chaveAcesso");
        Objects.requireNonNull(prestador, "prestador");
        Objects.requireNonNull(dataEmissao, "dataEmissao");
        Objects.requireNonNull(valorServico, "valorServico");
        Objects.requireNonNull(sha256, "sha256");
    }
}
