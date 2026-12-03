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
        @Nullable List<String> handoffKeywords,
        @Nullable Tools tools,
        @Nullable String privacyNotice,
        @Nullable Integer retentionDays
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

    /**
     * Ferramentas habilitadas para o bot (ARCHITECTURE.md seção 14, M4) -
     * duas listas homogêneas (nome de ferramenta nativa / dados de
     * http-tool) em vez do array de tipos mistos do YAML indicativo do
     * ARCHITECTURE.md: {@code @ConfigurationProperties} não faz bind de
     * uma lista cujos itens mudam de forma item a item sem código de
     * desserialização próprio - decidido ao implementar, não documentado
     * lá (o loader por arquivo `bots/<bot_id>.yaml`, com um formato mais
     * livre, é M5 - ver IMPLEMENTATION_CHECKLIST.md).
     */
    public record Tools(@Nullable List<String> nativeTools, @Nullable List<Http> http) {

        /** secret_ref do ARCHITECTURE.md: aqui, simplesmente {@code ${VAR_NAME}} no valor do header (AGENTS.md regra 11). */
        public record Http(
                String name,
                String description,
                String inputSchema,
                String url,
                String method,
                @Nullable Map<String, String> headers,
                boolean requiresConfirmation
        ) {}
    }
}
