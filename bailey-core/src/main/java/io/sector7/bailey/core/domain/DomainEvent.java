package io.sector7.bailey.core.domain;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Evento de dominio entregue por webhook via outbox transacional.
 * Tipos previstos: message.received, reply.generated, reply.delivered,
 * reply.failed, handoff.requested, handoff.released, conversation.closed,
 * kb.miss, lead.qualified, tool.executed, tool.failed.
 */
public record DomainEvent(
        UUID id,
        String type,
        Instant occurredAt,
        BotId botId,
        ConversationId conversationId,
        Map<String, Object> payload
) {

    public DomainEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(conversationId, "conversationId");
        payload = Map.copyOf(payload);
    }
}
