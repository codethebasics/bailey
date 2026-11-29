package io.sector7.bailey.core.port;

public interface ToolPort {

    String name();

    String description();

    String inputJsonSchema();

    /** Acoes sensiveis (agendar, cancelar, cobrar) exigem confirmacao explicita do usuario. */
    default boolean requiresConfirmation() {
        return false;
    }

    ToolResult execute(String inputJson, ToolContext ctx);
}
