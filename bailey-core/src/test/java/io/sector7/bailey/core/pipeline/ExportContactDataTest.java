package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactDataExport;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExportContactDataTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final ExportContactData export = new ExportContactData(store);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");

    @Test
    void exportsTheContactAndItsConversationsWithMessages() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), new InboundMessage("msg-1", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-12-01T12:00:00Z"), Map.of()), "trace-1");

        ContactDataExport result = export.export(contact.id()).orElseThrow();

        assertThat(result.contact()).isEqualTo(contact);
        assertThat(result.conversations()).hasSize(1);
        ContactDataExport.ConversationExport conversationExport = result.conversations().get(0);
        assertThat(conversationExport.conversationId()).isEqualTo(conversation.id());
        assertThat(conversationExport.messages()).hasSize(1);
        assertThat(conversationExport.messages().get(0).content()).isEqualTo("oi");
        assertThat(conversationExport.messages().get(0).direction()).isEqualTo("inbound");
    }

    @Test
    void returnsEmptyWhenTheContactDoesNotExist() {
        assertThat(export.export(new ContactId("nao-existe"))).isEmpty();
    }
}
