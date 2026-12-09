package com.fiscalaudit.reconciliation.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Um documento fiscal visto por uma fonte. A identidade é a chave de acesso; os demais campos são
 * comparados entre as fontes. Valores monetários em {@link BigDecimal}.
 */
public record InventoryItem(
        String chaveAcesso,
        String numero,
        String prestador,
        String tomador,
        LocalDate dataEmissao,
        LocalDate competencia,
        BigDecimal valorServico,
        BigDecimal valorLiquido,
        boolean cancelada,
        String sha256) {

    public InventoryItem {
        Objects.requireNonNull(chaveAcesso, "chaveAcesso");
        if (chaveAcesso.isBlank()) {
            throw new IllegalArgumentException("Chave de acesso vazia.");
        }
    }
}
