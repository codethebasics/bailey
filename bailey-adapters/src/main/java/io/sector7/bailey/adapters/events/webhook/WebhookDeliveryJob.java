package io.sector7.bailey.adapters.events.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.port.AlertPort;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Le outbox_events pendentes, casa com webhook_subscriptions e entrega por
 * POST assinado, com retentativa exponencial e DLQ (ARCHITECTURE.md secoes
 * 10/15, M3). Chamado por um RecurringTask do db-scheduler
 * (SchedulerConfiguration) - mesmo estilo de {@link io.sector7.bailey.adapters.events.outbox.PostgresOutboxEventPublisher}:
 * SQL explicito via JdbcClient, nenhuma anotacao Spring aqui.
 *
 * <p>Duas fases por execucao, nessa ordem:
 * <ol>
 *   <li><b>Fan-out</b>: todo outbox_events com status='pending' casa com
 *   as webhook_subscriptions do mesmo bot cujo event_types contenha o
 *   event_type do evento (jsonb_exists - nao o operador {@code ?}, que
 *   conflita com o parser de parametros nomeados do JdbcClient/Spring).
 *   Cada par (evento, assinatura) gera uma linha em webhook_deliveries
 *   (UNIQUE evita duplicar se o fan-out rodar de novo antes do evento
 *   mudar de status); o evento vira 'dispatched' ao final, mesmo que
 *   nenhuma assinatura combine (nada para entregar e um estado terminal
 *   valido).</li>
 *   <li><b>Entrega</b>: toda webhook_deliveries com status='pending' e
 *   next_attempt_at no passado tenta um POST assinado
 *   (X-Bailey-Event-Id/Timestamp/Signature, mesmo esquema de
 *   {@code WebhookHandoffPort}). Sucesso -&gt; 'delivered'. Falha -&gt;
 *   incrementa attempts e reagenda com backoff exponencial
 *   (2^attempts segundos, capado em 5 min), ou vira 'dead' (DLQ) ao
 *   atingir {@link #MAX_ATTEMPTS}.</li>
 * </ol>
 */
public final class WebhookDeliveryJob {

    public static final int MAX_ATTEMPTS = 5;

    private static final String EVENT_ID_HEADER = "X-Bailey-Event-Id";
    private static final String TIMESTAMP_HEADER = "X-Bailey-Timestamp";
    private static final String SIGNATURE_HEADER = "X-Bailey-Signature";

    private final JdbcClient jdbcClient;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final @Nullable AlertPort alertPort;

    /** @param alertPort {@code @Nullable} - sem AlertPort configurado na instância, entregas que caem na DLQ só são registradas no banco (status 'dead'), sem notificação externa. */
    public WebhookDeliveryJob(JdbcClient jdbcClient, RestClient restClient, ObjectMapper objectMapper, Clock clock,
                               @Nullable AlertPort alertPort) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient");
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.alertPort = alertPort;
    }

    public void run() {
        fanOutPendingEvents();
        deliverDueDeliveries();
    }

    private void fanOutPendingEvents() {
        List<PendingEvent> events = jdbcClient.sql(
                        "SELECT id, event_type, bot_id FROM outbox_events WHERE status = 'pending'")
                .query(WebhookDeliveryJob::mapPendingEvent)
                .list();

        for (PendingEvent event : events) {
            List<UUID> subscriptionIds = jdbcClient.sql("""
                            SELECT id FROM webhook_subscriptions
                            WHERE bot_id = :botId AND jsonb_exists(event_types, :eventType)
                            """)
                    .param("botId", event.botId())
                    .param("eventType", event.eventType())
                    .query((rs, rowNum) -> rs.getObject("id", UUID.class))
                    .list();

            for (UUID subscriptionId : subscriptionIds) {
                jdbcClient.sql("""
                                INSERT INTO webhook_deliveries (id, event_id, subscription_id, next_attempt_at)
                                VALUES (:id, :eventId, :subscriptionId, now())
                                ON CONFLICT (event_id, subscription_id) DO NOTHING
                                """)
                        .param("id", UUID.randomUUID())
                        .param("eventId", event.id())
                        .param("subscriptionId", subscriptionId)
                        .update();
            }

            jdbcClient.sql("UPDATE outbox_events SET status = 'dispatched' WHERE id = :id")
                    .param("id", event.id())
                    .update();
        }
    }

    private void deliverDueDeliveries() {
        List<DueDelivery> due = jdbcClient.sql("""
                        SELECT d.id AS delivery_id, d.attempts,
                               e.id AS event_id, e.event_type, e.occurred_at, e.bot_id, e.conversation_id,
                               e.payload::text AS payload, s.url, s.secret
                        FROM webhook_deliveries d
                        JOIN outbox_events e ON e.id = d.event_id
                        JOIN webhook_subscriptions s ON s.id = d.subscription_id
                        WHERE d.status = 'pending' AND d.next_attempt_at <= now()
                        """)
                .query(WebhookDeliveryJob::mapDueDelivery)
                .list();

        for (DueDelivery delivery : due) {
            attemptDelivery(delivery);
        }
    }

    private void attemptDelivery(DueDelivery delivery) {
        String body = buildEnvelope(delivery);
        String timestamp = String.valueOf(clock.instant().getEpochSecond());
        String signature = "sha256=" + java.util.HexFormat.of().formatHex(
                hmacSha256((timestamp + "." + body).getBytes(StandardCharsets.UTF_8), delivery.secret()));

        try {
            restClient.post()
                    .uri(delivery.url())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(EVENT_ID_HEADER, delivery.eventId().toString())
                    .header(TIMESTAMP_HEADER, timestamp)
                    .header(SIGNATURE_HEADER, signature)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            markDelivered(delivery.deliveryId());
        } catch (RestClientException e) {
            markFailed(delivery, String.valueOf(e.getMessage()));
        }
    }

    private String buildEnvelope(DueDelivery delivery) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("id", delivery.eventId().toString());
        envelope.put("type", delivery.eventType());
        envelope.put("occurred_at", delivery.occurredAt().toString());
        envelope.put("bot_id", delivery.botId());
        envelope.put("conversation_id", delivery.conversationId());
        envelope.put("payload", readPayload(delivery.payload()));
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar o envelope do evento " + delivery.eventId(), e);
        }
    }

    private JsonNode readPayload(String payloadJson) {
        try {
            return objectMapper.readTree(payloadJson);
        } catch (Exception e) {
            throw new IllegalStateException("Payload invalido gravado no outbox", e);
        }
    }

    private void markDelivered(UUID deliveryId) {
        jdbcClient.sql("UPDATE webhook_deliveries SET status = 'delivered', delivered_at = now() WHERE id = :id")
                .param("id", deliveryId)
                .update();
    }

    private void markFailed(DueDelivery delivery, String error) {
        int nextAttemptNumber = delivery.attempts() + 1;
        if (nextAttemptNumber >= MAX_ATTEMPTS) {
            jdbcClient.sql("""
                            UPDATE webhook_deliveries SET attempts = :attempts, status = 'dead', last_error = :error
                            WHERE id = :id
                            """)
                    .param("attempts", nextAttemptNumber)
                    .param("error", error)
                    .param("id", delivery.deliveryId())
                    .update();
            if (alertPort != null) {
                alertPort.alert("Entrega de webhook esgotou as tentativas",
                        "Evento " + delivery.eventId() + " (" + delivery.eventType() + ") do bot " + delivery.botId()
                                + " caiu na DLQ após " + nextAttemptNumber + " tentativas. Último erro: " + error);
            }
            return;
        }

        long backoffSeconds = backoffSeconds(nextAttemptNumber);
        jdbcClient.sql("""
                        UPDATE webhook_deliveries
                        SET attempts = :attempts, next_attempt_at = now() + (:backoffSeconds || ' seconds')::interval,
                            last_error = :error
                        WHERE id = :id
                        """)
                .param("attempts", nextAttemptNumber)
                .param("backoffSeconds", backoffSeconds)
                .param("error", error)
                .param("id", delivery.deliveryId())
                .update();
    }

    static long backoffSeconds(int attemptNumber) {
        return Math.min(300L, (long) Math.pow(2, attemptNumber));
    }

    private static PendingEvent mapPendingEvent(ResultSet rs, int rowNum) throws SQLException {
        return new PendingEvent(rs.getObject("id", UUID.class), rs.getString("event_type"), rs.getString("bot_id"));
    }

    private static DueDelivery mapDueDelivery(ResultSet rs, int rowNum) throws SQLException {
        return new DueDelivery(
                rs.getObject("delivery_id", UUID.class),
                rs.getInt("attempts"),
                rs.getObject("event_id", UUID.class),
                rs.getString("event_type"),
                rs.getTimestamp("occurred_at").toInstant(),
                rs.getString("bot_id"),
                rs.getObject("conversation_id", UUID.class).toString(),
                rs.getString("payload"),
                rs.getString("url"),
                rs.getString("secret"));
    }

    private static byte[] hmacSha256(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao calcular HMAC-SHA256", e);
        }
    }

    private record PendingEvent(UUID id, String eventType, String botId) {
    }

    private record DueDelivery(UUID deliveryId, int attempts, UUID eventId, String eventType, Instant occurredAt,
                                String botId, String conversationId, String payload, String url, String secret) {
    }
}
