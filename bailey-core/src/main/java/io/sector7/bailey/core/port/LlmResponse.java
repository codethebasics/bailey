package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.ReplyPart;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Saida estruturada do LLM: mensagens de resposta, uso de ferramentas,
 * sinal de confianca e decisao de transbordo.
 */
public record LlmResponse(
        List<ReplyPart> messages,
        List<ToolCallRequest> toolCalls,
        double confidence,
        @Nullable HandoffDecision handoff
) {

    public LlmResponse {
        messages = List.copyOf(messages);
        toolCalls = List.copyOf(toolCalls);
    }
}
