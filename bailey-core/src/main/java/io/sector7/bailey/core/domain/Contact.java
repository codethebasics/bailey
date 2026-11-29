package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Identificador externo por canal, nome e consentimento (ARCHITECTURE.md secao 15).
 */
public record Contact(
        ContactId id,
        String externalId,
        @Nullable String phone,
        @Nullable String name,
        boolean optedOut
) {

    public Contact {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(externalId, "externalId");
    }

    public Contact withOptedOut(boolean optedOut) {
        return new Contact(id, externalId, phone, name, optedOut);
    }
}
