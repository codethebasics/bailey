package io.sector7.bailey.core.domain;

import java.util.Objects;

public record ContactId(String value) {

    public ContactId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("ContactId nao pode ser vazio");
        }
    }
}
