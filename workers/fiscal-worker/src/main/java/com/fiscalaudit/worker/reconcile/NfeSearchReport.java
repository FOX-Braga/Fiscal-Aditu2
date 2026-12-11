package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.connectors.sieg.SiegNfeInventory;
import com.fiscalaudit.fiscaldocuments.domain.NfeDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfeEvento;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Relatório da pesquisa de NF-e modelo 55 no SIEG: inventário, situação de cada nota (protocolo e eventos de
 * cancelamento), totais em BigDecimal e avisos. Não há fonte de referência nesta etapa: a consulta de protocolo
 * nas SEFAZ ainda não foi habilitada (aguarda teste autenticado em homologação), e o relatório diz isso.
 */
final class NfeSearchReport {

    static final String SEFAZ_PENDENTE = "Consulta de protocolo nas SEFAZ de MS, MT e GO ainda não habilitada: "
            + "aguarda teste autenticado em homologação. A situação vem do protocolo no XML e dos eventos no SIEG.";

    private NfeSearchReport() {
    }

    enum Resultado { COMPLETA, COMPLETA_COM_AVISOS, INCOMPLETA }

    record Content(Map<String, Object> body, Resultado resultado) {
        int exitCode() {
            return switch (resultado) {
                case COMPLETA -> 0;
                case COMPLETA_COM_AVISOS -> 2;
                case INCOMPLETA -> 3;
            };
        }
    }

    static Content of(SiegNfeInventory inv) {
        Map<String, List<NfeEvento>> eventos = new HashMap<>();
        for (NfeEvento e : inv.eventos()) eventos.computeIfAbsent(e.chave().valor(), k -> new ArrayList<>()).add(e);

        Map<NfeDocument.Situacao, Integer> quantidades = new EnumMap<>(NfeDocument.Situacao.class);
        Map<NfeDocument.Situacao, BigDecimal> valores = new EnumMap<>(NfeDocument.Situacao.class);
        Map<String, Integer> porUf = new TreeMap<>();
        List<Map<String, Object>> notas = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        List<NfeDocument> ordenadas = new ArrayList<>(inv.notas());
        ordenadas.sort(Comparator.comparing(NfeDocument::dataEmissao).thenComparing(n -> n.chave().valor()));
        for (NfeDocument n : ordenadas) {
            List<NfeEvento> daNota = eventos.getOrDefault(n.chave().valor(), List.of());
            NfeDocument.Situacao situacao = daNota.stream().anyMatch(NfeEvento::cancelamentoRegistrado)
                    ? NfeDocument.Situacao.CANCELADA : n.situacaoDoProtocolo();
            quantidades.merge(situacao, 1, Integer::sum);
            valores.merge(situacao, n.valorTotal(), BigDecimal::add);
            total = total.add(n.valorTotal());
            porUf.merge(n.chave().uf(), 1, Integer::sum);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("chave", n.chave().valor());
            row.put("numero", n.numero());
            row.put("serie", n.serie());
            row.put("emissao", n.dataEmissao().toString());
            row.put("tipoOperacao", n.tipoOperacao() == 0 ? "ENTRADA" : "SAIDA");
            row.put("naturezaOperacao", n.naturezaOperacao());
            row.put("emitente", n.emitente());
            row.put("emitenteNome", n.emitenteNome());
            row.put("emitenteUf", n.emitenteUf());
            row.put("destinatario", n.destinatario());
            row.put("destinatarioNome", n.destinatarioNome());
            row.put("destinatarioUf", n.destinatarioUf());
            row.put("valor", n.valorTotal().toPlainString());
            row.put("situacao", situacao.name());
            row.put("statusProtocolo", n.statusProtocolo());
            row.put("motivoProtocolo", n.motivoProtocolo());
            row.put("protocolo", n.protocolo());
            row.put("ufChave", n.chave().uf());
            row.put("tipoEmissao", String.valueOf(n.chave().tipoEmissao()));
            row.put("eventos", daNota.stream().map(e -> {
                Map<String, Object> ev = new LinkedHashMap<>();
                ev.put("tipo", e.tipo());
                ev.put("descricao", e.descricao());
                ev.put("data", e.dataEvento() == null ? null : e.dataEvento().toString());
                ev.put("status", e.statusRegistro());
                ev.put("protocolo", e.protocolo());
                return ev;
            }).toList());
            row.put("sha256", n.sha256());
            notas.add(row);
        }

        List<String> avisos = new ArrayList<>();
        if (!inv.eventosCompletos()) {
            avisos.add("AVISO: eventos de cancelamento não foram lidos por completo (" + inv.motivoEventos()
                    + "). Alguma nota cancelada pode aparecer como autorizada.");
        }
        if (!inv.duplicadas().isEmpty()) {
            avisos.add("AVISO: " + inv.duplicadas().size() + " chave(s) vieram repetidas do SIEG e foram contadas uma vez.");
        }
        int semProtocolo = quantidades.getOrDefault(NfeDocument.Situacao.SEM_PROTOCOLO, 0);
        if (semProtocolo > 0) {
            avisos.add("AVISO: " + semProtocolo + " nota(s) sem protocolo de autorização no XML guardado no SIEG.");
        }
        if (!inv.foraDoEscopo().isEmpty()) {
            avisos.add("INFO: " + inv.foraDoEscopo().size() + " XML(s) do SIEG ficaram fora do escopo (outro papel ou emissão fora do mês).");
        }

        List<String> motivos = new ArrayList<>();
        if (!inv.completo()) motivos.add("SIEG: " + inv.motivoIncompleto());
        Resultado resultado = !motivos.isEmpty() ? Resultado.INCOMPLETA
                : avisos.stream().anyMatch(a -> a.startsWith("AVISO")) ? Resultado.COMPLETA_COM_AVISOS : Resultado.COMPLETA;

        Map<String, Object> sieg = new LinkedHashMap<>();
        sieg.put("completo", inv.completo());
        sieg.put("motivoIncompleto", inv.motivoIncompleto());
        sieg.put("contagemInformada", inv.contagemInformada());
        sieg.put("xmlsRecebidos", inv.xmlsRecebidos());
        sieg.put("paginas", inv.paginas());
        sieg.put("notasNoEscopo", inv.notas().size());
        sieg.put("eventosCompletos", inv.eventosCompletos());
        sieg.put("motivoEventos", inv.motivoEventos());
        sieg.put("eventosRecebidos", inv.eventosRecebidos());
        sieg.put("foraDoEscopo", inv.foraDoEscopo());
        sieg.put("naoLidos", inv.naoLidos());
        sieg.put("duplicadas", inv.duplicadas());

        Map<String, Object> totais = new LinkedHashMap<>();
        totais.put("quantidade", inv.notas().size());
        totais.put("valorTotal", total.toPlainString());
        for (NfeDocument.Situacao s : NfeDocument.Situacao.values()) {
            totais.put(key(s), Map.of("quantidade", quantidades.getOrDefault(s, 0),
                    "valor", valores.getOrDefault(s, BigDecimal.ZERO).toPlainString()));
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sieg", sieg);
        body.put("sefaz", Map.of("consultada", false, "motivo", SEFAZ_PENDENTE));
        body.put("totais", totais);
        body.put("porUf", porUf);
        body.put("notas", notas);
        body.put("avisos", avisos);
        body.put("resultado", Map.of("status", resultado.name(), "motivos", motivos));
        return new Content(body, resultado);
    }

    private static String key(NfeDocument.Situacao s) {
        return switch (s) {
            case AUTORIZADA -> "autorizadas";
            case CANCELADA -> "canceladas";
            case DENEGADA -> "denegadas";
            case SEM_PROTOCOLO -> "semProtocolo";
            case OUTRA -> "outras";
        };
    }
}
