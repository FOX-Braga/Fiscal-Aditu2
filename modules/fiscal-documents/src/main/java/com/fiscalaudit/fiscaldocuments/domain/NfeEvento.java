package com.fiscalaudit.fiscaldocuments.domain;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Set;

/**
 * Evento de NF-e ({@code procEventoNFe} ou {@code evento}). Tipos desconhecidos (por exemplo os da Reforma Tributária,
 * NT 2026.011) são guardados sem interpretação e nunca tratados como cancelamento.
 *
 * @param statusRegistro {@code retEvento/infEvento/cStat}; nulo quando o XML não traz o retorno da SEFAZ
 */
public record NfeEvento(
        ChaveNfe chave,
        String tipo,
        int sequencia,
        String descricao,
        OffsetDateTime dataEvento,
        Integer statusRegistro,
        String protocolo,
        String sha256) {

    /** 110111 cancelamento; 110112 cancelamento por substituição. */
    public static final Set<String> CANCELAMENTOS = Set.of("110111", "110112");

    public NfeEvento {
        Objects.requireNonNull(chave, "chave");
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(sha256, "sha256");
    }

    /** O evento foi registrado e vinculado à NF-e (cStat 135, 136 ou 155). */
    public boolean registrado() {
        return statusRegistro != null && (statusRegistro == 135 || statusRegistro == 136 || statusRegistro == 155);
    }

    public boolean cancelamentoRegistrado() {
        return registrado() && CANCELAMENTOS.contains(tipo);
    }
}
