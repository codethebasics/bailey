package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class IngestTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final Ingest ingest = new Ingest(store);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contact = new ContactRef("5561999990000", "5561999990000", "Ana");

    private InboundMessage newMessage(String id) {
        return new InboundMessage(id, botId, source, contact, null,
                MessageType.TEXT, "Vocês atendem sábado?", null,
                Instant.parse("2026-11-29T12:00:00Z"), Map.of());
    }

    @Test
    void acceptsANewMessageAndCreatesContactAndConversation() {
        IngestResult result = ingest.ingest(newMessage("msg-1"), "trace-1");

        assertThat(result).isInstanceOf(IngestResult.Accepted.class);
        IngestResult.Accepted accepted = (IngestResult.Accepted) result;
        assertThat(accepted.contact().externalId()).isEqualTo("5561999990000");
        assertThat(accepted.conversation().botId()).isEqualTo(botId);
        assertThat(store.messagesOf(accepted.conversation().id())).hasSize(1);
    }

    @Test
    void reusesTheSameConversationForTheSameContact() {
        IngestResult.Accepted first = (IngestResult.Accepted) ingest.ingest(newMessage("msg-1"), "trace-1");
        IngestResult.Accepted second = (IngestResult.Accepted) ingest.ingest(newMessage("msg-2"), "trace-2");

        assertThat(first.conversation().id()).isEqualTo(second.conversation().id());
        assertThat(store.messagesOf(first.conversation().id())).hasSize(2);
    }

    @Test
    void duplicateMessageReturnsThePreviouslyRecordedReply() {
        IngestResult.Accepted accepted = (IngestResult.Accepted) ingest.ingest(newMessage("msg-1"), "trace-1");
        OutboundReply previousReply = new OutboundReply(
                accepted.conversation().id(), List.of(new ReplyPart.Text("Atendemos sim!")), null, List.of());
        store.recordIdempotentReply(botId, source, "msg-1", previousReply);

        IngestResult result = ingest.ingest(newMessage("msg-1"), "trace-1-retry");

        assertThat(result).isInstanceOf(IngestResult.Duplicate.class);
        assertThat(((IngestResult.Duplicate) result).previousReply()).isEqualTo(previousReply);
        // nao deve ter persistido a mensagem de novo
        assertThat(store.messagesOf(accepted.conversation().id())).hasSize(1);
    }

    @Test
    void duplicateCheckIsScopedBySourceKind() {
        ingest.ingest(newMessage("msg-1"), "trace-1");
        store.recordIdempotentReply(botId, source, "msg-1", new OutboundReply(ConversationId.newId(), List.of(), null, List.of()));

        SourceRef otherChannel = new SourceRef("whatsapp-cloud", null, null);
        InboundMessage sameIdDifferentChannel = new InboundMessage("msg-1", botId, otherChannel, contact, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-29T12:00:00Z"), Map.of());

        IngestResult result = ingest.ingest(sameIdDifferentChannel, "trace-2");

        assertThat(result).isInstanceOf(IngestResult.Accepted.class);
    }
}
