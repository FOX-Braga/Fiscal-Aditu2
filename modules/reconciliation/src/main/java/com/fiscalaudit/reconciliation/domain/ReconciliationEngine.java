package com.fiscalaudit.reconciliation.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Compara dois inventários pela chave de acesso. Determinístico: a ordem dos itens não altera o resultado.
 *
 * <p>Regras: a identidade é a chave de acesso (nunca valor, número ou data isolados); valores são
 * comparados com {@link BigDecimal#compareTo}; documentos só no destino ficam como alerta para
 * investigação; fonte incompleta torna o resultado inconclusivo.
 */
public final class ReconciliationEngine {

    private static final Comparator<Discrepancy> ORDER = Comparator
            .comparing(Discrepancy::chaveAcesso)
            .thenComparing(d -> d.tipo().ordinal())
            .thenComparing(d -> d.campo() == null ? "" : d.campo());

    private ReconciliationEngine() {
    }

    public static ReconciliationResult compare(SourceInventory referencia, SourceInventory destino) {
        Objects.requireNonNull(referencia, "referencia");
        Objects.requireNonNull(destino, "destino");
        List<Discrepancy> diferencas = new ArrayList<>();
        Map<String, InventoryItem> ref = index(referencia, diferencas);
        Map<String, InventoryItem> dst = index(destino, diferencas);

        int emComum = 0;
        for (InventoryItem r : ref.values()) {
            InventoryItem d = dst.get(r.chaveAcesso());
            if (d == null) {
                diferencas.add(new Discrepancy(r.cancelada()
                        ? Discrepancy.Type.AUSENTE_NO_DESTINO_CANCELADA
                        : Discrepancy.Type.AUSENTE_NO_DESTINO, r.chaveAcesso(), r.numero(), null, null, null));
                continue;
            }
            emComum++;
            int antes = diferencas.size();
            field(diferencas, r, d, "numero", InventoryItem::numero);
            field(diferencas, r, d, "prestador", InventoryItem::prestador);
            field(diferencas, r, d, "tomador", InventoryItem::tomador);
            field(diferencas, r, d, "dataEmissao", InventoryItem::dataEmissao);
            field(diferencas, r, d, "competencia", InventoryItem::competencia);
            money(diferencas, r, d, "valorServico", InventoryItem::valorServico);
            money(diferencas, r, d, "valorLiquido", InventoryItem::valorLiquido);
            if (r.cancelada() != d.cancelada()) {
                if (r.cancelada()) {
                    diferencas.add(new Discrepancy(Discrepancy.Type.CANCELADA_NA_REFERENCIA, r.chaveAcesso(),
                            r.numero(), "situacao", "cancelada", "sem cancelamento"));
                } else {
                    diferencas.add(new Discrepancy(Discrepancy.Type.CAMPO_DIVERGENTE, r.chaveAcesso(),
                            r.numero(), "situacao", "normal", "cancelada"));
                }
            }
            boolean camposIguais = diferencas.size() == antes;
            if (camposIguais && r.sha256() != null && d.sha256() != null && !r.sha256().equals(d.sha256())) {
                diferencas.add(new Discrepancy(Discrepancy.Type.XML_DIFERENTE, r.chaveAcesso(), r.numero(),
                        "sha256", r.sha256(), d.sha256()));
            }
        }
        for (InventoryItem d : dst.values()) {
            if (!ref.containsKey(d.chaveAcesso())) {
                diferencas.add(new Discrepancy(Discrepancy.Type.EXCLUSIVO_DO_DESTINO, d.chaveAcesso(), d.numero(),
                        null, null, null));
            }
        }
        diferencas.sort(ORDER);

        List<String> motivos = new ArrayList<>();
        if (!referencia.completo()) {
            motivos.add(referencia.fonte() + ": " + referencia.motivoIncompleto());
        }
        if (!destino.completo()) {
            motivos.add(destino.fonte() + ": " + destino.motivoIncompleto());
        }
        return new ReconciliationResult(
                motivos.isEmpty() ? ReconciliationResult.Status.CONCLUSIVA : ReconciliationResult.Status.INCONCLUSIVA,
                motivos, ref.size(), dst.size(), emComum, diferencas);
    }

    private static Map<String, InventoryItem> index(SourceInventory source, List<Discrepancy> diferencas) {
        Map<String, InventoryItem> byKey = new LinkedHashMap<>();
        for (InventoryItem item : source.itens()) {
            InventoryItem previous = byKey.putIfAbsent(item.chaveAcesso(), item);
            if (previous != null) {
                diferencas.add(new Discrepancy(Discrepancy.Type.DUPLICADO_NA_FONTE, item.chaveAcesso(), item.numero(),
                        "fonte", source.fonte(), source.fonte()));
            }
        }
        return byKey;
    }

    private static void field(List<Discrepancy> out, InventoryItem r, InventoryItem d, String name,
            Function<InventoryItem, Object> getter) {
        Object a = getter.apply(r);
        Object b = getter.apply(d);
        if (!Objects.equals(a, b)) {
            out.add(new Discrepancy(Discrepancy.Type.CAMPO_DIVERGENTE, r.chaveAcesso(), r.numero(), name,
                    a == null ? null : a.toString(), b == null ? null : b.toString()));
        }
    }

    private static void money(List<Discrepancy> out, InventoryItem r, InventoryItem d, String name,
            Function<InventoryItem, BigDecimal> getter) {
        BigDecimal a = getter.apply(r);
        BigDecimal b = getter.apply(d);
        boolean equal = a == null ? b == null : b != null && a.compareTo(b) == 0;
        if (!equal) {
            out.add(new Discrepancy(Discrepancy.Type.CAMPO_DIVERGENTE, r.chaveAcesso(), r.numero(), name,
                    a == null ? null : a.toPlainString(), b == null ? null : b.toPlainString()));
        }
    }
}
