package com.fiscalaudit.reconciliation.domain;

import java.util.Objects;

/**
 * Diferença encontrada entre a fonte de referência e a fonte de destino, para uma chave de acesso.
 *
 * @param campo          campo comparado, quando o tipo é de valor; {@code null} para ausências
 * @param valorReferencia valor na fonte de referência, como texto
 * @param valorDestino    valor na fonte de destino, como texto
 */
public record Discrepancy(
        Type tipo, String chaveAcesso, String numero, String campo, String valorReferencia, String valorDestino) {

    public Discrepancy {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(chaveAcesso, "chaveAcesso");
    }

    public Severity severidade() {
        return tipo.severidade;
    }

    public enum Severity { ALERTA, INFORMACAO }

    public enum Type {
        /** Documento na referência (ADN) e ausente no destino (SIEG). */
        AUSENTE_NO_DESTINO(Severity.ALERTA, "Nota ausente no destino"),
        /** Documento cancelado na referência e ausente no destino. */
        AUSENTE_NO_DESTINO_CANCELADA(Severity.INFORMACAO, "Nota cancelada na referência e ausente no destino"),
        /** Documento só no destino: fica em investigação, nunca é excluído. */
        EXCLUSIVO_DO_DESTINO(Severity.ALERTA, "Nota presente só no destino"),
        CAMPO_DIVERGENTE(Severity.ALERTA, "Campo divergente"),
        /** Cancelada na referência; o destino não informa situação. */
        CANCELADA_NA_REFERENCIA(Severity.INFORMACAO, "Nota cancelada na referência"),
        DUPLICADO_NA_FONTE(Severity.ALERTA, "Chave repetida na mesma fonte"),
        /** Mesma chave e mesmos campos, mas bytes do XML diferentes entre as fontes. */
        XML_DIFERENTE(Severity.INFORMACAO, "XML com conteúdo binário diferente");

        private final Severity severidade;
        private final String descricao;

        Type(Severity severidade, String descricao) {
            this.severidade = severidade;
            this.descricao = descricao;
        }

        public String descricao() {
            return descricao;
        }
    }
}
