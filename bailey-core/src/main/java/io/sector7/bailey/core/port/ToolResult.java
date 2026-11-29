package io.sector7.bailey.core.port;

import org.jspecify.annotations.Nullable;

public record ToolResult(boolean success, String outputJson, @Nullable String error) {
}
