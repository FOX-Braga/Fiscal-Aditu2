package com.fiscalaudit.connectors.sieg;

import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.util.List;

/**
 * NFS-e emitidas pela empresa no período, segundo o SIEG.
 *
 * @param contagemInformada resultado de {@code contar-xmls} para o período
 * @param xmlsRecebidos     quantidade de arquivos recebidos em {@code baixar-xmls}
 * @param foraDoEscopo      XMLs recebidos com outro prestador ou emissão fora do mês (não entram na comparação)
 * @param naoInterpretados  XMLs que não são NFS-e nacional ou não puderam ser lidos
 */
public record SiegInventory(
        boolean completo,
        String motivoIncompleto,
        List<NfseDocument> notas,
        int contagemInformada,
        int xmlsRecebidos,
        int paginas,
        List<String> foraDoEscopo,
        List<String> naoInterpretados) {

    public SiegInventory {
        notas = List.copyOf(notas);
        foraDoEscopo = List.copyOf(foraDoEscopo);
        naoInterpretados = List.copyOf(naoInterpretados);
    }
}
