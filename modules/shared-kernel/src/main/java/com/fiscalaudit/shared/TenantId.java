package com.fiscalaudit.shared;

import java.util.UUID;

/** Identificador do escritório (tenant). Todo dado operacional pertence a exatamente um tenant. */
public record TenantId(UUID value) {

    public TenantId {
        Identifiers.require(value, "Identificador do escritório");
    }

    public static TenantId of(String text) {
        return new TenantId(Identifiers.parseCanonical(text, "Identificador do escritório"));
    }

    public static TenantId newId() {
        return new TenantId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
