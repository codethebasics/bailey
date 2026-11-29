package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * kind e aberto para novos canais: "whatsapp-cloud", "evolution", "http"...
 */
public record SourceRef(
        String kind,
        @Nullable String channelAccountId,
        @Nullable String integratorId
) {

    public SourceRef {
        Objects.requireNonNull(kind, "kind");
    }
}
