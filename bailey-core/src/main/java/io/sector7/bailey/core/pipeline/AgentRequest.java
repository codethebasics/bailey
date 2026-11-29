package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.port.LlmMessage;
import io.sector7.bailey.core.port.ToolPort;

import java.util.List;
import java.util.Objects;

/**
 * Entrada do Agent: persona ja resolvida, historico recente, pergunta atual,
 * parametros de busca na KB e ferramentas habilitadas (ARCHITECTURE.md secao 6.5).
 */
public record AgentRequest(
        BotId botId,
        ConversationId conversationId,
        String systemPrompt,
        List<LlmMessage> history,
        String userMessage,
        boolean strictKnowledge,
        int knowledgeTopK,
        double knowledgeMinScore,
        List<ToolPort> tools,
        int maxToolIterations,
        String outputJsonSchema
) {

    public AgentRequest {
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(conversationId, "conversationId");
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(userMessage, "userMessage");
        Objects.requireNonNull(outputJsonSchema, "outputJsonSchema");
        history = List.copyOf(history);
        tools = List.copyOf(tools);
        if (maxToolIterations < 0) {
            throw new IllegalArgumentException("maxToolIterations nao pode ser negativo");
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private BotId botId;
        private ConversationId conversationId;
        private String systemPrompt;
        private List<LlmMessage> history = List.of();
        private String userMessage;
        private boolean strictKnowledge;
        private int knowledgeTopK;
        private double knowledgeMinScore;
        private List<ToolPort> tools = List.of();
        private int maxToolIterations;
        private String outputJsonSchema;

        public Builder botId(BotId botId) {
            this.botId = botId;
            return this;
        }

        public Builder conversationId(ConversationId conversationId) {
            this.conversationId = conversationId;
            return this;
        }

        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
            return this;
        }

        public Builder history(List<LlmMessage> history) {
            this.history = history;
            return this;
        }

        public Builder userMessage(String userMessage) {
            this.userMessage = userMessage;
            return this;
        }

        public Builder strictKnowledge(boolean strictKnowledge) {
            this.strictKnowledge = strictKnowledge;
            return this;
        }

        public Builder knowledgeTopK(int knowledgeTopK) {
            this.knowledgeTopK = knowledgeTopK;
            return this;
        }

        public Builder knowledgeMinScore(double knowledgeMinScore) {
            this.knowledgeMinScore = knowledgeMinScore;
            return this;
        }

        public Builder tools(List<ToolPort> tools) {
            this.tools = tools;
            return this;
        }

        public Builder maxToolIterations(int maxToolIterations) {
            this.maxToolIterations = maxToolIterations;
            return this;
        }

        public Builder outputJsonSchema(String outputJsonSchema) {
            this.outputJsonSchema = outputJsonSchema;
            return this;
        }

        public AgentRequest build() {
            return new AgentRequest(botId, conversationId, systemPrompt, history, userMessage,
                    strictKnowledge, knowledgeTopK, knowledgeMinScore, tools, maxToolIterations, outputJsonSchema);
        }
    }
}
