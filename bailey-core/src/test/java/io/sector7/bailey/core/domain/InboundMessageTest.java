package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InboundMessageTest {

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("whatsapp-cloud", "123", null);
    private final ContactRef contact = new ContactRef("5561999990000", "5561999990000", "Ana");
    private final Instant now = Instant.parse("2026-11-29T12:00:00Z");

    @Test
    void acceptsTextMessageWithText() {
        InboundMessage message = new InboundMessage(
                "msg-1", botId, source, contact, null,
                MessageType.TEXT, "Vocês atendem sábado?", null, now, Map.of());

        assertThat(message.text()).isEqualTo("Vocês atendem sábado?");
    }

    @Test
    void rejectsTextMessageWithoutText() {
        assertThatThrownBy(() -> new InboundMessage(
                "msg-1", botId, source, contact, null,
                MessageType.TEXT, null, null, now, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("TEXT");
    }

    @Test
    void rejectsTextMessageWithBlankText() {
        assertThatThrownBy(() -> new InboundMessage(
                "msg-1", botId, source, contact, null,
                MessageType.TEXT, "   ", null, now, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsAudioMessageWithMedia() {
        MediaRef media = new MediaRef(URI.create("https://cdn.example.com/a.ogg"), null, "audio/ogg", 12, null);

        InboundMessage message = new InboundMessage(
                "msg-2", botId, source, contact, null,
                MessageType.AUDIO, null, media, now, Map.of());

        assertThat(message.media()).isEqualTo(media);
    }

    @Test
    void rejectsAudioMessageWithoutMedia() {
        assertThatThrownBy(() -> new InboundMessage(
                "msg-2", botId, source, contact, null,
                MessageType.AUDIO, null, null, now, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AUDIO");
    }

    @Test
    void rejectsImageMessageWithoutMedia() {
        assertThatThrownBy(() -> new InboundMessage(
                "msg-3", botId, source, contact, null,
                MessageType.IMAGE, null, null, now, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDocumentMessageWithoutMedia() {
        assertThatThrownBy(() -> new InboundMessage(
                "msg-4", botId, source, contact, null,
                MessageType.DOCUMENT, null, null, now, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void allowsLocationAndInteractiveMessagesWithoutTextOrMedia() {
        InboundMessage location = new InboundMessage(
                "msg-5", botId, source, contact, null,
                MessageType.LOCATION, null, null, now, Map.of());
        InboundMessage interactive = new InboundMessage(
                "msg-6", botId, source, contact, null,
                MessageType.INTERACTIVE, null, null, now, Map.of());

        assertThat(location.type()).isEqualTo(MessageType.LOCATION);
        assertThat(interactive.type()).isEqualTo(MessageType.INTERACTIVE);
    }

    @Test
    void defensivelyCopiesMetadata() {
        Map<String, Object> mutableMetadata = new HashMap<>();
        mutableMetadata.put("origem", "n8n");

        InboundMessage message = new InboundMessage(
                "msg-1", botId, source, contact, null,
                MessageType.TEXT, "oi", null, now, mutableMetadata);
        mutableMetadata.put("lead_id", "crm-552");

        assertThat(message.metadata()).containsOnlyKeys("origem");
        assertThatThrownBy(() -> message.metadata().put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNullRequiredFields() {
        assertThatThrownBy(() -> new InboundMessage(
                null, botId, source, contact, null,
                MessageType.TEXT, "oi", null, now, Map.of()))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> new InboundMessage(
                "msg-1", null, source, contact, null,
                MessageType.TEXT, "oi", null, now, Map.of()))
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> new InboundMessage(
                "msg-1", botId, source, contact, null,
                null, "oi", null, now, Map.of()))
                .isInstanceOf(NullPointerException.class);
    }
}
