package io.sector7.bailey.adapters.channel.http;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * Formato JSON de POST /v1/messages (ARCHITECTURE.md secao 9). So existe
 * aqui, no adaptador. timestamp e String (nao java.time.Instant) de
 * proposito: evita depender do modulo jackson jsr310 estar registrado no
 * ObjectMapper de quem instancia o adaptador - o parse vira Instant.parse()
 * manual em HttpChannelAdapter, mesmo padrao do OutboundReplyJsonCodec.
 */
record InboundHttpEnvelope(
        @JsonProperty("bot_id") String botId,
        @JsonProperty("reply_mode") String replyMode,
        @JsonProperty("callback_url") String callbackUrl,
        ContactEnvelope contact,
        MessageEnvelope message,
        Map<String, Object> metadata
) {

    record ContactEnvelope(@JsonProperty("external_id") String externalId, String name, String phone) {}

    record MessageEnvelope(String id, String type, String text, String timestamp) {}
}
