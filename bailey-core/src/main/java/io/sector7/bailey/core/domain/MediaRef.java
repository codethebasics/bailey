package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.Objects;

public record MediaRef(
        @Nullable URI url,
        byte @Nullable [] data,
        String mimeType,
        @Nullable Integer durationSec
) {

    public MediaRef {
        Objects.requireNonNull(mimeType, "mimeType");
        if (url == null && data == null) {
            throw new IllegalArgumentException("MediaRef precisa de url ou data");
        }
    }
}
