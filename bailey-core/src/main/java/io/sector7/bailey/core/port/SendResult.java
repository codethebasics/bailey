package io.sector7.bailey.core.port;

import org.jspecify.annotations.Nullable;

public record SendResult(boolean success, @Nullable String providerMessageId, @Nullable String error) {
}
