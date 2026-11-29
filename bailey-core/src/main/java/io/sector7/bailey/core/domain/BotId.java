package io.sector7.bailey.core.domain;

import java.util.Objects;

public record BotId(String value) {

    public BotId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("BotId nao pode ser vazio");
        }
    }
}
