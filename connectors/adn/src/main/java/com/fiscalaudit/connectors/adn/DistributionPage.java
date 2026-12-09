package com.fiscalaudit.connectors.adn;

import java.util.List;

/**
 * Resposta de {@code GET /DFe/{NSU}} ({@code LoteDistribuicaoNSUResponseConsulta} da especificação oficial).
 *
 * @param statusProcessamento {@code REJEICAO}, {@code NENHUM_DOCUMENTO_LOCALIZADO} ou {@code DOCUMENTOS_LOCALIZADOS}
 * @param erros               mensagens no formato {@code Codigo: Descricao}
 */
public record DistributionPage(
        int httpStatus,
        String statusProcessamento,
        String tipoConsulta,
        String tipoAmbiente,
        List<DistributedDocument> documentos,
        List<String> erros) {

    public static final String DOCUMENTOS_LOCALIZADOS = "DOCUMENTOS_LOCALIZADOS";
    public static final String NENHUM_DOCUMENTO_LOCALIZADO = "NENHUM_DOCUMENTO_LOCALIZADO";

    public DistributionPage {
        documentos = List.copyOf(documentos);
        erros = List.copyOf(erros);
    }
}
