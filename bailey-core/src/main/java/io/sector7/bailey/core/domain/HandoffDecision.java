package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

public record HandoffDecision(HandoffReason reason, String summary, @Nullable String department) {

    public HandoffDecision {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(summary, "summary");
    }
}
