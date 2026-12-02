package io.sector7.bailey.adapters.events.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.BotId;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistencia de webhook_subscriptions (V8__webhook_subscriptions_schema.sql,
 * ARCHITECTURE.md secao 9/15, M3). So escrita (cadastro via
 * POST /v1/webhooks/subscriptions) - leitura para o job de entrega
 * (feature/adapter-webhook-delivery) ainda nao existe aqui.
 */
public final class WebhookSubscriptionRepository {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public WebhookSubscriptionRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    public WebhookSubscription create(BotId botId, String url, String secret, List<String> eventTypes) {
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(secret, "secret");
        Objects.requireNonNull(eventTypes, "eventTypes");

        UUID id = UUID.randomUUID();
        jdbcClient.sql("""
                        INSERT INTO webhook_subscriptions (id, bot_id, url, secret, event_types)
                        VALUES (:id, :botId, :url, :secret, :eventTypes::jsonb)
                        """)
                .param("id", id)
                .param("botId", botId.value())
                .param("url", url)
                .param("secret", secret)
                .param("eventTypes", toJson(eventTypes))
                .update();

        return new WebhookSubscription(id.toString(), botId, url, eventTypes);
    }

    private String toJson(List<String> eventTypes) {
        try {
            return objectMapper.writeValueAsString(eventTypes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar event_types", e);
        }
    }
}
