package com.fiscalaudit.connectors.adn;

import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.util.List;
import java.util.Set;

/**
 * NFS-e emitidas pela empresa no período, lidas da distribuição do ADN.
 *
 * @param completo            leitura chegou ao fim da fila ({@code NENHUM_DOCUMENTO_LOCALIZADO}) sem falhas
 * @param motivoIncompleto    explicação quando {@code completo} é {@code false}
 * @param notas               NFS-e com prestador igual à empresa e emissão no período
 * @param chavesCanceladas    chaves com evento de cancelamento distribuído
 * @param paginas             chamadas feitas
 * @param documentosLidos     itens recebidos (notas, eventos, outras empresas e outros períodos)
 * @param ultimoNsu           maior NSU recebido
 * @param naoInterpretados    itens do tipo NFSE cujo XML não pôde ser lido
 * @param tipoConsulta        forma de autorização informada pelo ADN ({@code CnpjBase}, {@code Procuracao}...)
 * @param nsuInicial          NSU de onde a leitura desta execução partiu (0 = fila inteira)
 * @param documentosDaBase    documentos guardados de leituras anteriores usados nesta execução
 */
public record AdnInventory(
        boolean completo,
        String motivoIncompleto,
        List<NfseDocument> notas,
        Set<String> chavesCanceladas,
        int paginas,
        int documentosLidos,
        long ultimoNsu,
        List<String> naoInterpretados,
        String tipoConsulta,
        long nsuInicial,
        int documentosDaBase) {

    /** Leitura sem base guardada (fila inteira desde o NSU 0). */
    public AdnInventory(boolean completo, String motivoIncompleto, List<NfseDocument> notas, Set<String> chavesCanceladas,
            int paginas, int documentosLidos, long ultimoNsu, List<String> naoInterpretados, String tipoConsulta) {
        this(completo, motivoIncompleto, notas, chavesCanceladas, paginas, documentosLidos, ultimoNsu, naoInterpretados,
                tipoConsulta, 0, 0);
    }

    public AdnInventory {
        notas = List.copyOf(notas);
        chavesCanceladas = Set.copyOf(chavesCanceladas);
        naoInterpretados = List.copyOf(naoInterpretados);
    }
}
