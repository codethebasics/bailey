package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolPort;
import io.sector7.bailey.core.port.ToolResult;

final class StubTool implements ToolPort {

    private final String name;
    private final boolean requiresConfirmation;
    private int executionCount = 0;

    StubTool(String name, boolean requiresConfirmation) {
        this.name = name;
        this.requiresConfirmation = requiresConfirmation;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String description() {
        return "tool de teste";
    }

    @Override
    public String inputJsonSchema() {
        return "{}";
    }

    @Override
    public boolean requiresConfirmation() {
        return requiresConfirmation;
    }

    @Override
    public ToolResult execute(String inputJson, ToolContext ctx) {
        executionCount++;
        return new ToolResult(true, "{\"ok\":true}", null);
    }

    int executionCount() {
        return executionCount;
    }
}
