package com.fiscalaudit.shared;

import java.util.UUID;

/** Identificador interno da empresa cliente (CNPJ/estabelecimento autorizado) dentro de um tenant. */
public record CompanyId(UUID value) {

    public CompanyId {
        Identifiers.require(value, "Identificador da empresa");
    }

    public static CompanyId of(String text) {
        return new CompanyId(Identifiers.parseCanonical(text, "Identificador da empresa"));
    }

    public static CompanyId newId() {
        return new CompanyId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
