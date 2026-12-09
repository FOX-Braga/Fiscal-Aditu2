package com.fiscalaudit.connectors.adn;

/**
 * Item de {@code LoteDFe}. O XML já vem descompactado (o ADN entrega GZip + base64).
 *
 * @param tipoDocumento por exemplo {@code NFSE} ou {@code EVENTO}
 * @param tipoEvento    por exemplo {@code CANCELAMENTO}; {@code null} para notas
 */
public record DistributedDocument(
        long nsu, String chaveAcesso, String tipoDocumento, String tipoEvento, String dataHoraGeracao, byte[] xml) {

    public boolean isNfse() {
        return "NFSE".equalsIgnoreCase(tipoDocumento);
    }

    public boolean isCancelamento() {
        return "EVENTO".equalsIgnoreCase(tipoDocumento) && tipoEvento != null
                && tipoEvento.toUpperCase(java.util.Locale.ROOT).startsWith("CANCELAMENTO")
                && !tipoEvento.toUpperCase(java.util.Locale.ROOT).contains("INDEFERIDO");
    }
}
