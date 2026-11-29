package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Mensagem de entrada, independente da origem (canal, cerebro ou eventos).
 */
public record InboundMessage(
        String id,
        BotId botId,
        SourceRef source,
        ContactRef contact,
        @Nullable String conversationRef,
        MessageType type,
        @Nullable String text,
        @Nullable MediaRef media,
        Instant timestamp,
        Map<String, Object> metadata
) {

    public InboundMessage {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(contact, "contact");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(timestamp, "timestamp");
        metadata = Map.copyOf(metadata);

        if (type == MessageType.TEXT && (text == null || text.isBlank())) {
            throw new IllegalArgumentException("Mensagem TEXT exige text");
        }
        if ((type == MessageType.AUDIO || type == MessageType.IMAGE || type == MessageType.DOCUMENT) && media == null) {
            throw new IllegalArgumentException("Mensagem " + type + " exige media");
        }
    }
}
