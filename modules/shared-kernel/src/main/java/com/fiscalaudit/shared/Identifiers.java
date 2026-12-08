package com.fiscalaudit.shared;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Conversão estrita de identificadores UUID recebidos de fora do domínio. */
final class Identifiers {

    private static final Pattern CANONICAL_UUID =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private Identifiers() {
    }

    /**
     * Aceita apenas a forma canônica de 36 caracteres. {@link UUID#fromString(String)} isolado
     * aceita formas abreviadas ambíguas, o que não é aceitável para identificadores de escopo.
     */
    static UUID parseCanonical(String text, String label) {
        if (text == null) {
            throw new DomainValidationException(label + " obrigatório.");
        }
        String lower = text.strip().toLowerCase(Locale.ROOT);
        if (!CANONICAL_UUID.matcher(lower).matches()) {
            throw new DomainValidationException(label + " com formato inválido.");
        }
        return UUID.fromString(lower);
    }

    static UUID require(UUID value, String label) {
        if (value == null) {
            throw new DomainValidationException(label + " obrigatório.");
        }
        return value;
    }
}
