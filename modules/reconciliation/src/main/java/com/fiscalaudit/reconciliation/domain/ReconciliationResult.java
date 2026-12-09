package com.fiscalaudit.reconciliation.domain;

import java.util.List;

/**
 * Resultado da comparação nota a nota.
 *
 * <p>{@link Status#INCONCLUSIVA} sempre que alguma fonte estiver incompleta: as diferenças listadas são
 * provisórias e a auditoria não pode ser fechada.
 */
public record ReconciliationResult(
        Status status,
        List<String> motivosInconclusiva,
        int totalReferencia,
        int totalDestino,
        int emComum,
        List<Discrepancy> diferencas) {

    public ReconciliationResult {
        motivosInconclusiva = List.copyOf(motivosInconclusiva);
        diferencas = List.copyOf(diferencas);
    }

    public List<Discrepancy> alertas() {
        return diferencas.stream().filter(d -> d.severidade() == Discrepancy.Severity.ALERTA).toList();
    }

    public long contar(Discrepancy.Type tipo) {
        return diferencas.stream().filter(d -> d.tipo() == tipo).count();
    }

    /** Conclusiva e sem nenhum alerta. */
    public boolean semPendencias() {
        return status == Status.CONCLUSIVA && alertas().isEmpty();
    }

    public enum Status { CONCLUSIVA, INCONCLUSIVA }
}
