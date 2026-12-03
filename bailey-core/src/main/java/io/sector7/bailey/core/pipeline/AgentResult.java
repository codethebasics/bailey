package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.ToolCallRequest;
import org.jspecify.annotations.Nullable;

import java.util.List;

public sealed interface AgentResult {

    /**
     * @param pendingConfirmations chamadas de ferramenta que o LLM propos mas que
     *                              exigiam confirmacao explicita do usuario
     *                              (ToolPort#requiresConfirmation) - o Agent as
     *                              filtra do loop de auto-execucao sem executa-las
     *                              (feature/pipeline-tool-confirmation, M4); quem
     *                              chama decide o que fazer com elas (HandleInboundMessage
     *                              guarda a ultima via ConversationStore#savePendingToolCall).
     */
    record Responded(List<ReplyPart> messages, double confidence, @Nullable HandoffDecision handoff,
                      List<ToolCallRequest> pendingConfirmations) implements AgentResult {

        public Responded {
            pendingConfirmations = List.copyOf(pendingConfirmations);
        }
    }

    /** Modo estrito sem trecho relevante na KB: o LLM nem foi chamado. */
    record KnowledgeMiss(String question) implements AgentResult {}
}
