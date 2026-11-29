package io.sector7.bailey.core.port;

import java.util.List;
import java.util.Objects;

/**
 * mensagens, tools e schema de saida esperados pelo LlmPort.
 */
public record LlmRequest(
        String systemPrompt,
        List<LlmMessage> messages,
        List<ToolPort> tools,
        String outputJsonSchema
) {

    public LlmRequest {
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(outputJsonSchema, "outputJsonSchema");
        messages = List.copyOf(messages);
        tools = List.copyOf(tools);
    }
}
