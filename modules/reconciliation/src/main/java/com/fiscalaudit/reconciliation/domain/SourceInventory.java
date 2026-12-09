package com.fiscalaudit.reconciliation.domain;

import java.util.List;
import java.util.Objects;

/**
 * Inventário de uma fonte para um escopo (empresa e período).
 *
 * @param fonte           nome da fonte, por exemplo {@code ADN} ou {@code SIEG}
 * @param completo        {@code true} somente quando a leitura chegou ao fim sem falhas nem cortes
 * @param motivoIncompleto explicação quando {@code completo} é {@code false}
 * @param itens           documentos lidos
 */
public record SourceInventory(String fonte, boolean completo, String motivoIncompleto, List<InventoryItem> itens) {

    public SourceInventory {
        Objects.requireNonNull(fonte, "fonte");
        itens = List.copyOf(itens);
        if (!completo && (motivoIncompleto == null || motivoIncompleto.isBlank())) {
            throw new IllegalArgumentException("Fonte incompleta exige motivo.");
        }
    }

    public static SourceInventory completo(String fonte, List<InventoryItem> itens) {
        return new SourceInventory(fonte, true, null, itens);
    }

    public static SourceInventory incompleto(String fonte, String motivo, List<InventoryItem> itens) {
        return new SourceInventory(fonte, false, motivo, itens);
    }
}
