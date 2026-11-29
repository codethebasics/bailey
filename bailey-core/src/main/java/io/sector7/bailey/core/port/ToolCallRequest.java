package io.sector7.bailey.core.port;

import java.util.Objects;

public record ToolCallRequest(String toolName, String inputJson) {

    public ToolCallRequest {
        Objects.requireNonNull(toolName, "toolName");
        Objects.requireNonNull(inputJson, "inputJson");
    }
}
