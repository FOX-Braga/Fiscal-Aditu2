package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.reconciliation.domain.Discrepancy;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tabela nota a nota para o painel: uma linha por NFS-e do Ambiente Nacional, mais as que só existem no SIEG.
 * Só campos de conferência (chave, número, data, valores, tomador); nenhum XML.
 */
final class AuditNotes {

    static final String CONFERE = "CONFERE";
    static final String FALTA_NO_SIEG = "FALTA_NO_SIEG";
    static final String CANCELADA_FORA_DO_SIEG = "CANCELADA_FORA_DO_SIEG";
    static final String DIVERGENTE = "DIVERGENTE";
    static final String SO_NO_SIEG = "SO_NO_SIEG";

    private AuditNotes() {
    }

    record Row(String chave, String numero, String emissao, String valorServico, String valorLiquido, String tomador,
            boolean canceladaNoAdn, boolean noAdn, boolean noSieg, String situacao, List<String> detalhes,
            String confirmacaoPorChave, String prestador) {
    }

    static List<Row> rows(MonthlyReconciliation.Outcome o, ZoneId zona) {
        Map<String, List<Discrepancy>> porChave = o.resultado().diferencas().stream()
                .collect(Collectors.groupingBy(Discrepancy::chaveAcesso, LinkedHashMap::new, Collectors.toList()));
        Map<String, String> confirmacoes = new HashMap<>();
        o.confirmacoes().forEach(c -> confirmacoes.put(c.chaveAcesso(), c.resultado()));
        Set<String> noSieg = o.sieg().notas().stream().map(NfseDocument::chaveAcesso).collect(Collectors.toSet());
        Set<String> canceladas = o.adn().chavesCanceladas();

        List<Row> rows = new ArrayList<>();
        Set<String> vistas = new java.util.HashSet<>();
        for (NfseDocument n : o.adn().notas()) {
            if (!vistas.add(n.chaveAcesso())) continue;
            Row r = row(n, zona, true, noSieg.contains(n.chaveAcesso()), canceladas.contains(n.chaveAcesso()),
                    porChave.getOrDefault(n.chaveAcesso(), List.of()), confirmacoes.get(n.chaveAcesso()));
            var espelho = o.espelhos().get(n.chaveAcesso());
            if (espelho != null) {
                List<String> detalhes = new ArrayList<>(r.detalhes());
                detalhes.add("espelho municipal provável no SIEG: nº " + espelho.numero());
                r = new Row(r.chave(), r.numero(), r.emissao(), r.valorServico(), r.valorLiquido(), r.tomador(),
                        r.canceladaNoAdn(), r.noAdn(), r.noSieg(), r.situacao(), List.copyOf(detalhes), r.confirmacaoPorChave(),
                        r.prestador());
            }
            rows.add(r);
        }
        for (NfseDocument n : o.sieg().notas()) {
            if (!vistas.add(n.chaveAcesso())) continue;
            rows.add(row(n, zona, false, true, false, porChave.getOrDefault(n.chaveAcesso(), List.of()), null));
        }
        for (var m : o.municipaisSemPar()) {
            rows.add(new Row("MUNICIPAL-" + m.numero(), m.numero(), m.dataEmissao() == null ? "" : m.dataEmissao().toString(),
                    plain(m.valorServico()), plain(m.valorLiquido()), m.tomador(), m.cancelada(), false, true, SO_NO_SIEG,
                    List.of("NFS-e no layout da prefeitura sem correspondente no Ambiente Nacional"), null, m.prestador()));
        }
        rows.sort(Comparator.comparing(Row::emissao).thenComparing(r -> r.numero() == null ? "" : r.numero()));
        return rows;
    }

    private static Row row(NfseDocument n, ZoneId zona, boolean noAdn, boolean noSieg, boolean cancelada,
            List<Discrepancy> diferencas, String confirmacao) {
        String situacao;
        if (!noAdn) situacao = SO_NO_SIEG;
        else if (!noSieg) situacao = cancelada ? CANCELADA_FORA_DO_SIEG : FALTA_NO_SIEG;
        else if (diferencas.stream().anyMatch(d -> d.tipo() == Discrepancy.Type.CAMPO_DIVERGENTE)) situacao = DIVERGENTE;
        else situacao = CONFERE;
        List<String> detalhes = diferencas.stream()
                .filter(d -> d.tipo() == Discrepancy.Type.CAMPO_DIVERGENTE || d.tipo() == Discrepancy.Type.DUPLICADO_NA_FONTE
                        || d.tipo() == Discrepancy.Type.CANCELADA_NA_REFERENCIA)
                .map(d -> d.tipo() == Discrepancy.Type.CAMPO_DIVERGENTE
                        ? d.campo() + ": Ambiente Nacional " + d.valorReferencia() + ", SIEG " + d.valorDestino()
                        : d.tipo() == Discrepancy.Type.DUPLICADO_NA_FONTE
                                ? "repetida em " + d.valorReferencia()
                                : "cancelada no Ambiente Nacional")
                .toList();
        return new Row(n.chaveAcesso(), n.numero(), n.dataEmissao().atZoneSameInstant(zona).toLocalDate().toString(),
                plain(n.valorServico()), plain(n.valorLiquido()), n.tomador(), cancelada, noAdn, noSieg, situacao,
                detalhes, confirmacao, n.prestador());
    }

    private static String plain(java.math.BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
