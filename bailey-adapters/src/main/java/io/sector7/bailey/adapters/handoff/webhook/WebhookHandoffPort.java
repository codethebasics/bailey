package io.sector7.bailey.adapters.handoff.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.TransientException;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * HandoffPort generico (ARCHITECTURE.md secoes 8 e 10, M3): entrega de
 * transbordo via POST assinado (mesmo esquema de assinatura da entrega de
 * eventos de outbox - X-Bailey-Event-Id/Timestamp/Signature) para uma URL
 * configurada na instancia. Chamado de dentro da transacao do Dispatcher -
 * falhas sao reportadas como TransientException (5xx/timeout, seguro
 * retentar) ou PermanentException (4xx, retentar nao ajuda), ja mapeadas
 * pelo ApiExceptionHandler.
 */
public final class WebhookHandoffPort implements HandoffPort {

    private static final String EVENT_ID_HEADER = "X-Bailey-Event-Id";
    private static final String TIMESTAMP_HEADER = "X-Bailey-Timestamp";
    private static final String SIGNATURE_HEADER = "X-Bailey-Signature";

    private final RestClient restClient;
    private final String webhookUrl;
    private final String secret;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public WebhookHandoffPort(RestClient restClient, String webhookUrl, String secret,
                               ObjectMapper objectMapper, Clock clock) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.webhookUrl = Objects.requireNonNull(webhookUrl, "webhookUrl");
        this.secret = Objects.requireNonNull(secret, "secret");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(decision, "decision");

        HandoffTicket ticket = new HandoffTicket(
                UUID.randomUUID().toString(), conversation.botId(), conversation.id(), decision.department());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", "handoff.opened");
        payload.put("ticket_id", ticket.id());
        payload.put("bot_id", conversation.botId().value());
        payload.put("conversation_id", conversation.id().value().toString());
        payload.put("contact", Map.of(
                "external_id", conversation.contact().externalId(),
                "phone", conversation.contact().phone(),
                "name", conversation.contact().name()));
        payload.put("reason", decision.reason().name());
        payload.put("summary", decision.summary());
        payload.put("department", decision.department());
        payload.put("recent_messages", conversation.recentMessages());

        deliver(ticket.id(), payload);
        return ticket;
    }

    @Override
    public void forwardUserMessage(HandoffTicket ticket, InboundMessage message) {
        Objects.requireNonNull(ticket, "ticket");
        Objects.requireNonNull(message, "message");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", "handoff.message");
        payload.put("ticket_id", ticket.id());
        payload.put("message_id", message.id());
        payload.put("text", message.text());
        payload.put("timestamp", message.timestamp().toString());

        deliver(message.id(), payload);
    }

    private void deliver(String eventId, Map<String, Object> payload) {
        String body;
        try {
            body = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new PermanentException("Falha ao serializar payload do webhook de transbordo", e);
        }

        String timestamp = String.valueOf(clock.instant().getEpochSecond());
        String signature = "sha256=" + HexFormat.of().formatHex(
                hmacSha256((timestamp + "." + body).getBytes(StandardCharsets.UTF_8), secret));

        try {
            restClient.post()
                    .uri(webhookUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(EVENT_ID_HEADER, eventId)
                    .header(TIMESTAMP_HEADER, timestamp)
                    .header(SIGNATURE_HEADER, signature)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().is5xxServerError()) {
                throw new TransientException("Webhook de transbordo respondeu " + e.getStatusCode(), e);
            }
            throw new PermanentException("Webhook de transbordo rejeitou a entrega: " + e.getStatusCode(), e);
        } catch (RestClientException e) {
            throw new TransientException("Falha ao entregar webhook de transbordo", e);
        }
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
}
