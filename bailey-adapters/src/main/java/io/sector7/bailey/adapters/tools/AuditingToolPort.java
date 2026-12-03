package io.sector7.bailey.adapters.tools;

import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolPort;
import io.sector7.bailey.core.port.ToolResult;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Decora qualquer {@link ToolPort} com auditoria em {@code tool_calls}
 * (ARCHITECTURE.md seção 13/15, M4: "Toda execução é auditada"): grava
 * entrada, saída, duração e status depois de cada {@link #execute}, sem
 * mudar o comportamento da ferramenta decorada - inclusive repropaga uma
 * exceção da ferramenta depois de registrar a tentativa como falha
 * (não silencia nada que não silenciasse antes).
 *
 * <p>Agnóstico de qual ferramenta decora - mesmo papel de
 * {@code FallbackLlmPort} para {@code LlmPort}: pura composição, quem
 * decide se entra ou não é quem monta o bot (bailey-app).
 */
public final class AuditingToolPort implements ToolPort {

    private final ToolPort delegate;
    private final JdbcClient jdbcClient;
    private final Clock clock;

    public AuditingToolPort(ToolPort delegate, JdbcClient jdbcClient, Clock clock) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public String description() {
        return delegate.description();
    }

    @Override
    public String inputJsonSchema() {
        return delegate.inputJsonSchema();
    }

    @Override
    public boolean requiresConfirmation() {
        return delegate.requiresConfirmation();
    }

    @Override
    public ToolResult execute(String inputJson, ToolContext ctx) {
        Instant start = clock.instant();
        try {
            ToolResult result = delegate.execute(inputJson, ctx);
            persist(ctx, inputJson, result.outputJson(), result.success(), result.error(), start);
            return result;
        } catch (RuntimeException e) {
            persist(ctx, inputJson, null, false, e.getMessage(), start);
            throw e;
        }
    }

    // created_at usa o DEFAULT now() do Postgres, nao um Instant do JVM
    // (mesma licao de WebhookDeliveryJob: nunca misturar relogio da
    // aplicacao com o do banco) - so duration_ms, derivado do Clock
    // injetado, precisa vir daqui.
    private void persist(ToolContext ctx, String inputJson, @Nullable String outputJson,
                          boolean success, @Nullable String error, Instant start) {
        long durationMs = Duration.between(start, clock.instant()).toMillis();
        jdbcClient.sql("INSERT INTO tool_calls "
                        + "(id, bot_id, conversation_id, tool_name, input_json, output_json, success, error, duration_ms) "
                        + "VALUES (:id, :botId, :conversationId, :toolName, :inputJson, :outputJson, :success, :error, :durationMs)")
                .param("id", UUID.randomUUID())
                .param("botId", ctx.botId().value())
                .param("conversationId", ctx.conversationId().value())
                .param("toolName", delegate.name())
                .param("inputJson", inputJson)
                .param("outputJson", outputJson)
                .param("success", success)
                .param("error", error)
                .param("durationMs", durationMs)
                .update();
    }
}
