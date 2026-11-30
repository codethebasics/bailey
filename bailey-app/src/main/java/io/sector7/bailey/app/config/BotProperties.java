package io.sector7.bailey.app.config;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

/**
 * Configuracao de um unico bot por instancia, lida de application.yml
 * (prefixo bailey.bot). M1 e single-bot de proposito - ver
 * docs/IMPLEMENTATION_CHECKLIST.md para o porque de carregar de verdade da
 * tabela `bots` (varios bots, versionado) ficar para M5.
 */
@ConfigurationProperties(prefix = "bailey.bot")
public record BotProperties(
        String id,
        String systemPrompt,
        Knowledge knowledge,
        Guardrails guardrails,
        int maxToolIterations,
        @Nullable BusinessHours businessHours,
        @Nullable List<String> handoffKeywords
) {

    public record Knowledge(boolean strict, int topK, double minScore) {}

    public record Guardrails(int maxMessages, int maxMessageLength, double minConfidenceWhenStrict) {}

    /** schedule: dia da semana (em ingles, minusculo - ex. "monday") -> lista de "HH:mm-HH:mm". */
    public record BusinessHours(
            String timezone,
            String offHoursBehavior,
            String offHoursNotice,
            @Nullable Map<String, List<String>> schedule
    ) {}
}
