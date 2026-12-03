package io.sector7.bailey.adapters.tools.builtin;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolPort;
import io.sector7.bailey.core.port.ToolResult;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Ferramenta nativa {@code collect_lead} (ARCHITECTURE.md seção 13): o
 * Agente a chama quando identifica um lead qualificado na conversa (nome +
 * telefone, no mínimo). Não é uma ação sensível (agendar/cancelar/cobrar) -
 * só registra, sem efeito colateral no mundo real do cliente, por isso
 * {@code requiresConfirmation() == false}.
 *
 * <p>Não publica o evento {@code lead.qualified} diretamente (este adapter
 * não tem um {@code EventPublisher}/{@code TransactionRunner} de propósito:
 * publicar aqui fugiria da mesma transação do resto do turno, ARCHITECTURE.md
 * seção 6.7). Em vez disso, reporta o evento via {@link ToolResult#events()} -
 * {@code Agent}/{@code HandleInboundMessage} (core) acumulam e entregam ao
 * {@code Dispatcher}, que grava no outbox junto com o resto do turno.
 */
public final class CollectLeadTool implements ToolPort {

    private static final String INPUT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "name": { "type": "string" },
                "phone": { "type": "string" },
                "email": { "type": ["string", "null"] },
                "notes": { "type": ["string", "null"] }
              },
              "required": ["name", "phone"],
              "additionalProperties": false
            }
            """;

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CollectLeadTool(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String name() {
        return "collect_lead";
    }

    @Override
    public String description() {
        return "Registra um lead qualificado (nome e telefone, com e-mail/observacoes opcionais) para follow-up externo via webhook.";
    }

    @Override
    public String inputJsonSchema() {
        return INPUT_SCHEMA;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ToolResult execute(String inputJson, ToolContext ctx) {
        Objects.requireNonNull(inputJson, "inputJson");
        Objects.requireNonNull(ctx, "ctx");

        Map<String, Object> lead;
        try {
            lead = objectMapper.readValue(inputJson, Map.class);
        } catch (Exception e) {
            return new ToolResult(false, "{}", "input invalido para collect_lead: " + e.getMessage());
        }

        DomainEvent leadQualified = new DomainEvent(
                UUID.randomUUID(), "lead.qualified", clock.instant(), ctx.botId(), ctx.conversationId(), lead);
        return new ToolResult(true, "{\"registered\":true}", null, List.of(leadQualified));
    }
}
