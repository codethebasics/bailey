package io.sector7.bailey.adapters.channel.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ChannelCapabilities;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;
import io.sector7.bailey.core.port.ValidationException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * ChannelPort para o modo cerebro (ARCHITECTURE.md secao 9): o POST
 * /v1/messages do integrador e tratado como "mais um canal", igual a um
 * webhook de WhatsApp, para manter o pipeline uniforme (ING recebe de
 * qualquer fonte da mesma forma).
 *
 * <p>Escopo M1: so sync (a resposta volta no proprio HTTP, fora deste
 * adaptador). send() nao se aplica a esse canal - nao ha "enviar" para
 * uma chamada HTTP que ja terminou; so existe para os futuros canais de
 * push (WhatsApp, M2).
 */
public final class HttpChannelAdapter implements ChannelPort {

    private final ObjectMapper objectMapper;

    public HttpChannelAdapter(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public String kind() {
        return "http";
    }

    @Override
    public List<InboundMessage> parseWebhook(RawRequest request) {
        Objects.requireNonNull(request, "request");

        InboundHttpEnvelope envelope;
        try {
            envelope = objectMapper.readValue(
                    new String(request.body(), StandardCharsets.UTF_8), InboundHttpEnvelope.class);
        } catch (Exception e) {
            throw new ValidationException("Corpo da requisicao nao e um JSON valido", e);
        }

        requireField(envelope.botId(), "bot_id");
        requireField(envelope.contact() == null ? null : envelope.contact().externalId(), "contact.external_id");
        requireField(envelope.message() == null ? null : envelope.message().id(), "message.id");
        requireField(envelope.message() == null ? null : envelope.message().type(), "message.type");
        requireField(envelope.message() == null ? null : envelope.message().timestamp(), "message.timestamp");

        BotId botId = new BotId(envelope.botId());
        SourceRef source = new SourceRef("http", null, null);
        ContactRef contact = new ContactRef(
                envelope.contact().externalId(), envelope.contact().phone(), envelope.contact().name());

        MessageType type = parseMessageType(envelope.message().type());
        Instant timestamp = parseTimestamp(envelope.message().timestamp());
        Map<String, Object> metadata = withReplyMode(envelope.metadata(), envelope.replyMode(), envelope.callbackUrl());

        InboundMessage message = new InboundMessage(
                envelope.message().id(), botId, source, contact, null, type,
                envelope.message().text(), null, timestamp, metadata);

        return List.of(message);
    }

    @Override
    public boolean verifyWebhook(RawRequest request) {
        // autenticacao do modo cerebro e por API key (filtro de Security), nao assinatura de webhook.
        return true;
    }

    @Override
    public SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx) {
        throw new UnsupportedOperationException(
                "Canal http nao envia por push; a resposta do modo sincrono volta na propria chamada HTTP");
    }

    @Override
    public ChannelCapabilities capabilities() {
        return new ChannelCapabilities(false, false, false);
    }

    /**
     * reply_mode/callback_url nao sao campos canonicos de InboundMessage -
     * entram na metadata (repassada sem interpretacao pelo core) para o
     * controller decidir como responder (sync/callback/channel).
     * callback_url so entra quando presente - ausente nao deve aparecer
     * como uma chave com valor nulo na metadata.
     */
    private static Map<String, Object> withReplyMode(Map<String, Object> metadata, String replyMode, String callbackUrl) {
        Map<String, Object> merged = new java.util.LinkedHashMap<>(metadata == null ? Map.of() : metadata);
        merged.put("reply_mode", replyMode == null || replyMode.isBlank() ? "sync" : replyMode);
        if (callbackUrl != null && !callbackUrl.isBlank()) {
            merged.put("callback_url", callbackUrl);
        }
        return merged;
    }

    private static void requireField(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new ValidationException("Campo obrigatorio ausente: " + fieldName);
        }
    }

    private static MessageType parseMessageType(String type) {
        try {
            return MessageType.valueOf(type.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ValidationException("message.type desconhecido: " + type, e);
        }
    }

    private static Instant parseTimestamp(String timestamp) {
        try {
            return Instant.parse(timestamp);
        } catch (Exception e) {
            throw new ValidationException("message.timestamp nao e um instante ISO-8601 valido: " + timestamp, e);
        }
    }
}
