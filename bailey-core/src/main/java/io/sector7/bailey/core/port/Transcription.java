package io.sector7.bailey.core.port;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record Transcription(String text, @Nullable String language) {

    public Transcription {
        Objects.requireNonNull(text, "text");
    }
}
