package com.fiscalaudit.connectors.sieg;

import com.fiscalaudit.fiscaldocuments.domain.NfeDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfeEvento;
import java.util.List;

/**
 * NF-e modelo 55 de uma empresa no mês, lidas do SIEG.
 *
 * @param completo          a quantidade de XMLs recebidos bate com a contagem e todos foram lidos
 * @param eventosCompletos  a busca de eventos de cancelamento terminou sem erro; quando falso, a situação
 *                          "cancelada" pode estar faltando em alguma nota
 * @param eventos           eventos de cancelamento das notas do inventário
 */
public record SiegNfeInventory(
        boolean completo,
        String motivoIncompleto,
        int contagemInformada,
        int xmlsRecebidos,
        int paginas,
        List<NfeDocument> notas,
        boolean eventosCompletos,
        String motivoEventos,
        int eventosRecebidos,
        List<NfeEvento> eventos,
        List<String> foraDoEscopo,
        List<String> naoLidos,
        List<String> duplicadas) {

    public SiegNfeInventory {
        notas = List.copyOf(notas);
        eventos = List.copyOf(eventos);
        foraDoEscopo = List.copyOf(foraDoEscopo);
        naoLidos = List.copyOf(naoLidos);
        duplicadas = List.copyOf(duplicadas);
    }
}
