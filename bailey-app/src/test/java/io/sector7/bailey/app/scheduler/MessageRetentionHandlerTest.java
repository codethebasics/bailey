package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.app.config.BotProperties;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.PurgeExpiredMessages;
import io.sector7.bailey.testsupport.FakeConversationStore;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MessageRetentionHandlerTest {

    private final FakeConversationStore store = new FakeConversationStore();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-03T12:00:00Z"), ZoneOffset.UTC);
    private final PurgeExpiredMessages purgeExpiredMessages = new PurgeExpiredMessages(store, clock);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");

    private InboundMessage message(String id, Instant timestamp) {
        return new InboundMessage(id, botId, source, contactRef, null, MessageType.TEXT, "oi", null, timestamp, Map.of());
    }

    private BotProperties botProperties(Integer retentionDays) {
        return new BotProperties("clinica-sorriso", "prompt", null, null, 1, null, null, null, null, retentionDays);
    }

    @Test
    void purgesMessagesOlderThanTheConfiguredRetentionDays() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message("msg-old", Instant.parse("2026-11-01T12:00:00Z")), "trace-1");
        store.appendMessage(conversation.id(), message("msg-new", Instant.parse("2026-12-02T12:00:00Z")), "trace-2");
        MessageRetentionHandler handler = new MessageRetentionHandler(purgeExpiredMessages, botProperties(10));

        handler.run();

        assertThat(store.messagesOf(conversation.id())).extracting(InboundMessage::id).containsExactly("msg-new");
    }

    @Test
    void fallsBackTo180DaysWhenRetentionDaysIsNotConfigured() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        // 100 dias atras - dentro do default de 180, nao deve ser apagada.
        store.appendMessage(conversation.id(), message("msg-100-dias", Instant.parse("2026-08-25T12:00:00Z")), "trace-1");
        MessageRetentionHandler handler = new MessageRetentionHandler(purgeExpiredMessages, botProperties(null));

        handler.run();

        assertThat(store.messagesOf(conversation.id())).extracting(InboundMessage::id).containsExactly("msg-100-dias");
    }
}
