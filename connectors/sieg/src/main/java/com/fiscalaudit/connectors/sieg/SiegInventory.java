package com.fiscalaudit.connectors.sieg;

import com.fiscalaudit.fiscaldocuments.domain.MunicipalNfse;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.util.List;

/**
 * NFS-e emitidas pela empresa no período, segundo o SIEG.
 *
 * @param contagemInformada resultado de {@code contar-xmls} para o período
 * @param xmlsRecebidos     quantidade de arquivos recebidos em {@code baixar-xmls}
 * @param foraDoEscopo      XMLs recebidos com outro prestador ou emissão fora do mês (não entram na comparação)
 * @param municipais        NFS-e no layout municipal ABRASF da empresa no mês (o SIEG guarda, por exemplo, o espelho
 *                          municipal de cada nota nacional); não têm chave nacional e são conferidas à parte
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
        List<String> naoInterpretados,
        List<MunicipalNfse> municipais) {

    public SiegInventory(boolean completo, String motivoIncompleto, List<NfseDocument> notas, int contagemInformada,
            int xmlsRecebidos, int paginas, List<String> foraDoEscopo, List<String> naoInterpretados) {
        this(completo, motivoIncompleto, notas, contagemInformada, xmlsRecebidos, paginas, foraDoEscopo, naoInterpretados,
                List.of());
    }

    public SiegInventory {
        municipais = List.copyOf(municipais);
        notas = List.copyOf(notas);
        foraDoEscopo = List.copyOf(foraDoEscopo);
        naoInterpretados = List.copyOf(naoInterpretados);
    }
}
