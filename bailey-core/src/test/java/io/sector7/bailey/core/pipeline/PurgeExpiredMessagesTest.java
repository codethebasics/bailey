package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PurgeExpiredMessagesTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC);
    private final PurgeExpiredMessages purge = new PurgeExpiredMessages(store, clock);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");

    private InboundMessage message(String id, String text, Instant timestamp) {
        return new InboundMessage(id, botId, source, contactRef, null, MessageType.TEXT, text, null, timestamp, Map.of());
    }

    @Test
    void purgesOnlyMessagesOlderThanTheRetentionWindow() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message("msg-old", "oi", Instant.parse("2026-10-01T12:00:00Z")), "trace-1");
        store.appendMessage(conversation.id(), message("msg-new", "tudo bem?", Instant.parse("2026-12-01T12:00:00Z")), "trace-2");

        int purged = purge.purge(botId, Duration.ofDays(30));

        assertThat(purged).isEqualTo(1);
        assertThat(store.messagesOf(conversation.id())).extracting(InboundMessage::id).containsExactly("msg-new");
    }

    @Test
    void doesNotTouchMessagesFromAnotherBot() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message("msg-old", "oi", Instant.parse("2026-10-01T12:00:00Z")), "trace-1");

        int purged = purge.purge(new BotId("outro-bot"), Duration.ofDays(30));

        assertThat(purged).isZero();
        assertThat(store.messagesOf(conversation.id())).hasSize(1);
    }
}
