package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BusinessHours;
import io.sector7.bailey.core.port.ToolPort;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Configuracao de um bot necessaria para orquestrar o pipeline
 * (ARCHITECTURE.md secao 14). Nao e persistida aqui - quem carrega o bot
 * (YAML/banco) monta este objeto.
 */
public record BotConfig(
        String systemPrompt,
        boolean strictKnowledge,
        int knowledgeTopK,
        double knowledgeMinScore,
        List<ToolPort> tools,
        int maxToolIterations,
        String outputJsonSchema,
        GuardrailLimits guardrailLimits,
        @Nullable BusinessHours businessHours,
        Set<String> handoffKeywords,
        @Nullable String privacyNotice
) {

    public BotConfig {
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(outputJsonSchema, "outputJsonSchema");
        Objects.requireNonNull(guardrailLimits, "guardrailLimits");
        tools = List.copyOf(tools);
        handoffKeywords = Set.copyOf(handoffKeywords);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String systemPrompt;
        private boolean strictKnowledge;
        private int knowledgeTopK;
        private double knowledgeMinScore;
        private List<ToolPort> tools = List.of();
        private int maxToolIterations;
        private String outputJsonSchema;
        private GuardrailLimits guardrailLimits;
        private @Nullable BusinessHours businessHours;
        private Set<String> handoffKeywords = Set.of();
        private @Nullable String privacyNotice;

        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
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

        public Builder guardrailLimits(GuardrailLimits guardrailLimits) {
            this.guardrailLimits = guardrailLimits;
            return this;
        }

        public Builder businessHours(@Nullable BusinessHours businessHours) {
            this.businessHours = businessHours;
            return this;
        }

        public Builder handoffKeywords(Set<String> handoffKeywords) {
            this.handoffKeywords = handoffKeywords;
            return this;
        }

        public Builder privacyNotice(@Nullable String privacyNotice) {
            this.privacyNotice = privacyNotice;
            return this;
        }

        public BotConfig build() {
            return new BotConfig(systemPrompt, strictKnowledge, knowledgeTopK, knowledgeMinScore, tools,
                    maxToolIterations, outputJsonSchema, guardrailLimits, businessHours, handoffKeywords, privacyNotice);
        }
    }
}
