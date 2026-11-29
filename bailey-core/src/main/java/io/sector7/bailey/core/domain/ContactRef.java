package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record ContactRef(String externalId, @Nullable String phone, @Nullable String name) {

    public ContactRef {
        Objects.requireNonNull(externalId, "externalId");
    }
}
