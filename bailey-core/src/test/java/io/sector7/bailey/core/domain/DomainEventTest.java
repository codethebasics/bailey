package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DomainEventTest {

    private final BotId botId = new BotId("clinica-sorriso");
    private final ConversationId conversationId = ConversationId.newId();
    private final Instant now = Instant.parse("2026-11-29T12:00:00Z");

    @Test
    void storesValidEvent() {
        DomainEvent event = new DomainEvent(UUID.randomUUID(), "kb.miss", now, botId, conversationId, Map.of("question", "preco"));

        assertThat(event.type()).isEqualTo("kb.miss");
        assertThat(event.payload()).containsEntry("question", "preco");
    }

    @Test
    void defensivelyCopiesPayload() {
        Map<String, Object> mutablePayload = new HashMap<>();
        mutablePayload.put("question", "preco");

        DomainEvent event = new DomainEvent(UUID.randomUUID(), "kb.miss", now, botId, conversationId, mutablePayload);
        mutablePayload.put("extra", "x");

        assertThat(event.payload()).containsOnlyKeys("question");
        assertThatThrownBy(() -> event.payload().put("y", "z"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNullRequiredFields() {
        assertThatThrownBy(() -> new DomainEvent(null, "kb.miss", now, botId, conversationId, Map.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DomainEvent(UUID.randomUUID(), null, now, botId, conversationId, Map.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DomainEvent(UUID.randomUUID(), "kb.miss", null, botId, conversationId, Map.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DomainEvent(UUID.randomUUID(), "kb.miss", now, null, conversationId, Map.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DomainEvent(UUID.randomUUID(), "kb.miss", now, botId, null, Map.of()))
                .isInstanceOf(NullPointerException.class);
    }
}
