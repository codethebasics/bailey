package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DeleteContactDataTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final DeleteContactData delete = new DeleteContactData(store);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");

    @Test
    void deletesTheContactAndItsConversationsAndMessages() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), new InboundMessage("msg-1", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-12-01T12:00:00Z"), Map.of()), "trace-1");

        delete.delete(contact.id());

        assertThat(store.findContactById(contact.id())).isEmpty();
        assertThat(store.findConversationById(conversation.id())).isEmpty();
        assertThat(store.messagesOf(conversation.id())).isEmpty();
    }

    @Test
    void isANoOpWhenTheContactDoesNotExist() {
        delete.delete(new io.sector7.bailey.core.domain.ContactId("nao-existe"));
    }
}
