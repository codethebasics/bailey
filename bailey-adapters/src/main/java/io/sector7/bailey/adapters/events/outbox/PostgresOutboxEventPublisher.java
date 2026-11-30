package io.sector7.bailey.adapters.events.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.port.EventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * EventPublisher que so grava no outbox (AGENTS.md regra 7); a entrega de
 * webhooks (ler status='pending', HMAC, retentativas) e um job separado,
 * fora do escopo deste adapter (M3 - ver docs/IMPLEMENTATION_CHECKLIST.md).
 * Participa da transacao ambiente de quem chamar publish() porque usa o
 * mesmo DataSource/JdbcClient gerenciado pelo Spring.
 */
public final class PostgresOutboxEventPublisher implements EventPublisher {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public PostgresOutboxEventPublisher(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public void publish(List<DomainEvent> events) {
        for (DomainEvent event : events) {
            jdbcClient.sql("""
                            INSERT INTO outbox_events (id, event_type, occurred_at, bot_id, conversation_id, payload)
                            VALUES (:id, :eventType, :occurredAt, :botId, :conversationId, :payload::jsonb)
                            """)
                    .param("id", event.id())
                    .param("eventType", event.type())
                    .param("occurredAt", Timestamp.from(event.occurredAt()))
                    .param("botId", event.botId().value())
                    .param("conversationId", event.conversationId().value())
                    .param("payload", toJson(event.payload()))
                    .update();
        }
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar payload do evento", e);
        }
    }
}
