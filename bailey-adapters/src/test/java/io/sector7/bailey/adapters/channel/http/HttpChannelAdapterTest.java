package io.sector7.bailey.adapters.channel.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.ValidationException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

class HttpChannelAdapterTest {

    private final HttpChannelAdapter adapter = new HttpChannelAdapter(new ObjectMapper());

    private RawRequest requestWithBody(String json) {
        return new RawRequest(Map.of(), json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void kindIsHttp() {
        assertThat(adapter.kind()).isEqualTo("http");
    }

    @Test
    void parseWebhookParsesAValidEnvelopeIntoOneInboundMessage() {
        String json = """
                {
                  "bot_id": "clinica-sorriso",
                  "reply_mode": "sync",
                  "contact": { "external_id": "5561999990000", "name": "Ana" },
                  "message": {
                    "id": "n8n-exec-8812-1",
                    "type": "text",
                    "text": "Vocês atendem sábado?",
                    "timestamp": "2026-11-29T14:02:11Z"
                  },
                  "metadata": { "origem": "n8n", "lead_id": "crm-552" }
                }
                """;

        List<InboundMessage> messages = adapter.parseWebhook(requestWithBody(json));

        assertThat(messages).hasSize(1);
        InboundMessage message = messages.get(0);
        assertThat(message.id()).isEqualTo("n8n-exec-8812-1");
        assertThat(message.botId().value()).isEqualTo("clinica-sorriso");
        assertThat(message.source().kind()).isEqualTo("http");
        assertThat(message.contact().externalId()).isEqualTo("5561999990000");
        assertThat(message.contact().name()).isEqualTo("Ana");
        assertThat(message.type()).isEqualTo(MessageType.TEXT);
        assertThat(message.text()).isEqualTo("Vocês atendem sábado?");
        assertThat(message.timestamp()).isEqualTo(Instant.parse("2026-11-29T14:02:11Z"));
        assertThat(message.metadata())
                .containsEntry("origem", "n8n")
                .containsEntry("lead_id", "crm-552")
                .containsEntry("reply_mode", "sync");
    }

    @Test
    void parseWebhookDefaultsMetadataToJustReplyModeWhenAbsent() {
        String json = """
                {
                  "bot_id": "clinica-sorriso",
                  "reply_mode": "sync",
                  "contact": { "external_id": "5561999990000" },
                  "message": { "id": "msg-1", "type": "text", "text": "oi", "timestamp": "2026-11-29T14:02:11Z" }
                }
                """;

        List<InboundMessage> messages = adapter.parseWebhook(requestWithBody(json));

        assertThat(messages.get(0).metadata()).containsOnly(entry("reply_mode", "sync"));
    }

    @Test
    void parseWebhookDefaultsReplyModeToSyncWhenAbsent() {
        String json = """
                {
                  "bot_id": "clinica-sorriso",
                  "contact": { "external_id": "5561999990000" },
                  "message": { "id": "msg-1", "type": "text", "text": "oi", "timestamp": "2026-11-29T14:02:11Z" }
                }
                """;

        List<InboundMessage> messages = adapter.parseWebhook(requestWithBody(json));

        assertThat(messages.get(0).metadata()).containsEntry("reply_mode", "sync");
    }

    @Test
    void parseWebhookCarriesCallbackUrlIntoMetadataWhenPresent() {
        String json = """
                {
                  "bot_id": "clinica-sorriso",
                  "reply_mode": "callback",
                  "callback_url": "https://n8n.cliente.com/webhook/bailey-callback",
                  "contact": { "external_id": "5561999990000" },
                  "message": { "id": "msg-1", "type": "text", "text": "oi", "timestamp": "2026-11-29T14:02:11Z" }
                }
                """;

        List<InboundMessage> messages = adapter.parseWebhook(requestWithBody(json));

        assertThat(messages.get(0).metadata())
                .containsEntry("reply_mode", "callback")
                .containsEntry("callback_url", "https://n8n.cliente.com/webhook/bailey-callback");
    }

    @Test
    void parseWebhookDoesNotAddCallbackUrlToMetadataWhenAbsent() {
        String json = """
                {
                  "bot_id": "clinica-sorriso",
                  "reply_mode": "sync",
                  "contact": { "external_id": "5561999990000" },
                  "message": { "id": "msg-1", "type": "text", "text": "oi", "timestamp": "2026-11-29T14:02:11Z" }
                }
                """;

        List<InboundMessage> messages = adapter.parseWebhook(requestWithBody(json));

        assertThat(messages.get(0).metadata()).doesNotContainKey("callback_url");
    }

    @Test
    void parseWebhookThrowsValidationExceptionOnMalformedJson() {
        assertThatThrownBy(() -> adapter.parseWebhook(requestWithBody("isso nao e json")))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void parseWebhookThrowsValidationExceptionWhenBotIdIsMissing() {
        String json = """
                {
                  "reply_mode": "sync",
                  "contact": { "external_id": "5561999990000" },
                  "message": { "id": "msg-1", "type": "text", "text": "oi", "timestamp": "2026-11-29T14:02:11Z" }
                }
                """;

        assertThatThrownBy(() -> adapter.parseWebhook(requestWithBody(json)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("bot_id");
    }

    @Test
    void verifyWebhookAlwaysReturnsTrue() {
        assertThat(adapter.verifyWebhook(requestWithBody("{}"))).isTrue();
    }

    @Test
    void sendIsNotSupportedForTheHttpChannel() {
        assertThatThrownBy(() -> adapter.send(null, List.of(), null))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void capabilitiesHasNoRichFeatures() {
        var capabilities = adapter.capabilities();

        assertThat(capabilities.buttons()).isFalse();
        assertThat(capabilities.lists()).isFalse();
        assertThat(capabilities.templates()).isFalse();
    }
}
