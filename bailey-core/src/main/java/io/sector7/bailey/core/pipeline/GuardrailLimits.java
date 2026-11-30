package io.sector7.bailey.core.pipeline;

/**
 * Limites configurados para validar a saida do Agent (ARCHITECTURE.md secao 6.6).
 */
public record GuardrailLimits(int maxMessages, int maxMessageLength, double minConfidenceWhenStrict) {

    public GuardrailLimits {
        if (maxMessages <= 0) {
            throw new IllegalArgumentException("maxMessages deve ser positivo");
        }
        if (maxMessageLength <= 0) {
            throw new IllegalArgumentException("maxMessageLength deve ser positivo");
        }
    }
}
