package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.OptimisticLockException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FakeConversationStoreTest {

    private final FakeConversationStore store = new FakeConversationStore();
    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", "5561999990000", "Ana");

    @Test
    void findIdempotentReplyIsEmptyWhenNothingWasRecorded() {
        assertThat(store.findIdempotentReply(botId, source, "msg-1")).isEmpty();
    }

    @Test
    void recordedIdempotentReplyCanBeRetrieved() {
        OutboundReply reply = new OutboundReply(
                io.sector7.bailey.core.domain.ConversationId.newId(),
                List.of(new ReplyPart.Text("ola")), null, List.of());

        store.recordIdempotentReply(botId, source, "msg-1", reply);

        assertThat(store.findIdempotentReply(botId, source, "msg-1")).contains(reply);
    }

    @Test
    void idempotentReplyIsScopedByBotAndSourceKindAndMessageId() {
        OutboundReply reply = new OutboundReply(
                io.sector7.bailey.core.domain.ConversationId.newId(),
                List.of(), null, List.of());
        store.recordIdempotentReply(botId, source, "msg-1", reply);

        assertThat(store.findIdempotentReply(new BotId("outro-bot"), source, "msg-1")).isEmpty();
        assertThat(store.findIdempotentReply(botId, new SourceRef("evolution", null, null), "msg-1")).isEmpty();
        assertThat(store.findIdempotentReply(botId, source, "msg-2")).isEmpty();
    }

    @Test
    void findOrCreateContactCreatesOnFirstCallAndReusesOnSecond() {
        Contact first = store.findOrCreateContact(botId, contactRef);
        Contact second = store.findOrCreateContact(botId, contactRef);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(first.externalId()).isEqualTo("5561999990000");
    }

    @Test
    void findContactByIdReturnsEmptyWhenUnknown() {
        assertThat(store.findContactById(new io.sector7.bailey.core.domain.ContactId("unknown"))).isEmpty();
    }

    @Test
    void saveContactPersistsChangesVisibleByIdAndByFindOrCreate() {
        Contact contact = store.findOrCreateContact(botId, contactRef);

        store.save(contact.withOptedOut(true));

        assertThat(store.findContactById(contact.id())).hasValueSatisfying(c -> assertThat(c.optedOut()).isTrue());
        assertThat(store.findOrCreateContact(botId, contactRef).optedOut()).isTrue();
    }

    @Test
    void findOrCreateConversationCreatesOnFirstCallAndReusesOnSecond() {
        Contact contact = store.findOrCreateContact(botId, contactRef);

        Conversation first = store.findOrCreateConversation(botId, contact, source);
        Conversation second = store.findOrCreateConversation(botId, contact, source);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(first.state()).isEqualTo(ConversationState.BOT_ACTIVE);
        assertThat(first.version()).isEqualTo(0L);
    }

    @Test
    void findConversationByIdReturnsEmptyWhenUnknown() {
        assertThat(store.findConversationById(io.sector7.bailey.core.domain.ConversationId.newId())).isEmpty();
    }

    @Test
    void saveUpdatesStateAndIncrementsVersionWhenVersionMatches() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        Conversation saved = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));

        assertThat(saved.state()).isEqualTo(ConversationState.HANDOFF_PENDING);
        assertThat(saved.version()).isEqualTo(1L);
        assertThat(store.findConversationById(conversation.id())).contains(saved);
    }

    @Test
    void saveRejectsStaleVersion() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.save(conversation.withState(ConversationState.HANDOFF_PENDING));

        assertThatThrownBy(() -> store.save(conversation.withState(ConversationState.CLOSED)))
                .isInstanceOf(OptimisticLockException.class);
    }

    @Test
    void appendMessageAccumulatesMessagesPerConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        InboundMessage message = new InboundMessage(
                "msg-1", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-29T12:00:00Z"), Map.of());

        store.appendMessage(conversation.id(), message, "trace-1");

        assertThat(store.messagesOf(conversation.id())).containsExactly(message);
    }

    @Test
    void findSourceRefReturnsTheSourceOfTheFirstFindOrCreateConversationCall() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        store.findOrCreateConversation(botId, contact, source);
        Conversation conversation = store.findOrCreateConversation(botId, contact, new SourceRef("evolution", null, null));

        assertThat(store.findSourceRef(conversation.id())).contains(source);
    }

    @Test
    void findSourceRefIsEmptyWhenUnknown() {
        assertThat(store.findSourceRef(io.sector7.bailey.core.domain.ConversationId.newId())).isEmpty();
    }

    @Test
    void findPendingInboundMessagesReturnsEverythingBeforeTheFirstMarkOutboundSent() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        InboundMessage first = message(conversation, "msg-1", "oi");
        InboundMessage second = message(conversation, "msg-2", "tudo bem?");
        store.appendMessage(conversation.id(), first, "trace-1");
        store.appendMessage(conversation.id(), second, "trace-2");

        assertThat(store.findPendingInboundMessages(conversation.id())).containsExactly(first, second);
    }

    @Test
    void markOutboundSentCutsOffMessagesReceivedBeforeIt() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        InboundMessage first = message(conversation, "msg-1", "oi");
        store.appendMessage(conversation.id(), first, "trace-1");

        store.markOutboundSent(conversation.id());

        InboundMessage second = message(conversation, "msg-2", "tudo bem?");
        store.appendMessage(conversation.id(), second, "trace-2");

        assertThat(store.findPendingInboundMessages(conversation.id())).containsExactly(second);
    }

    @Test
    void takePendingCallbackUrlIsEmptyWhenNoneWasSaved() {
        assertThat(store.takePendingCallbackUrl(io.sector7.bailey.core.domain.ConversationId.newId())).isEmpty();
    }

    @Test
    void savedPendingCallbackUrlCanBeTakenOnceByTheSameConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        store.savePendingCallbackUrl(conversation.id(), "https://n8n.cliente.com/webhook/bailey-callback");

        assertThat(store.takePendingCallbackUrl(conversation.id())).contains("https://n8n.cliente.com/webhook/bailey-callback");
        assertThat(store.takePendingCallbackUrl(conversation.id())).isEmpty();
    }

    @Test
    void takePendingToolCallIsEmptyWhenNoneWasSaved() {
        assertThat(store.takePendingToolCall(io.sector7.bailey.core.domain.ConversationId.newId())).isEmpty();
    }

    @Test
    void savedPendingToolCallCanBeTakenOnceByTheSameConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        io.sector7.bailey.core.port.ToolCallRequest call =
                new io.sector7.bailey.core.port.ToolCallRequest("cancelar_consulta", "{}");

        store.savePendingToolCall(conversation.id(), call);

        assertThat(store.takePendingToolCall(conversation.id())).contains(call);
        assertThat(store.takePendingToolCall(conversation.id())).isEmpty();
    }

    @Test
    void findHandoffTicketIsEmptyWhenNoneWasSaved() {
        assertThat(store.findHandoffTicket(io.sector7.bailey.core.domain.ConversationId.newId())).isEmpty();
    }

    @Test
    void savedHandoffTicketCanBeRetrievedByConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        HandoffTicket ticket = new HandoffTicket("ticket-1", botId, conversation.id(), "vendas");

        store.saveHandoffTicket(conversation.id(), ticket);

        assertThat(store.findHandoffTicket(conversation.id())).contains(ticket);
    }

    @Test
    void savingANewHandoffTicketReplacesThePreviousOneForTheSameConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.saveHandoffTicket(conversation.id(), new HandoffTicket("ticket-1", botId, conversation.id(), null));

        HandoffTicket second = new HandoffTicket("ticket-2", botId, conversation.id(), "vendas");
        store.saveHandoffTicket(conversation.id(), second);

        assertThat(store.findHandoffTicket(conversation.id())).contains(second);
    }

    @Test
    void countInboundMessagesReflectsTheTotalRegardlessOfMarkOutboundSent() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message(conversation, "msg-1", "oi"), "trace-1");
        store.markOutboundSent(conversation.id());
        store.appendMessage(conversation.id(), message(conversation, "msg-2", "de novo"), "trace-2");

        assertThat(store.countInboundMessages(conversation.id())).isEqualTo(2);
    }

    @Test
    void purgeMessagesOlderThanRemovesOnlyExpiredMessagesOfTheGivenBot() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), new InboundMessage("msg-old", botId, source, contactRef, null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-10-01T12:00:00Z"), Map.of()), "trace-1");
        store.appendMessage(conversation.id(), new InboundMessage("msg-new", botId, source, contactRef, null,
                MessageType.TEXT, "tudo bem?", null, Instant.parse("2026-12-01T12:00:00Z"), Map.of()), "trace-2");

        int purged = store.purgeMessagesOlderThan(botId, Instant.parse("2026-11-01T12:00:00Z"));

        assertThat(purged).isEqualTo(1);
        assertThat(store.messagesOf(conversation.id())).extracting(InboundMessage::id).containsExactly("msg-new");
    }

    @Test
    void exportContactDataIsEmptyWhenTheContactDoesNotExist() {
        assertThat(store.exportContactData(new io.sector7.bailey.core.domain.ContactId("nao-existe"))).isEmpty();
    }

    @Test
    void exportContactDataIncludesConversationsAndMessages() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message(conversation, "msg-1", "oi"), "trace-1");

        io.sector7.bailey.core.domain.ContactDataExport export = store.exportContactData(contact.id()).orElseThrow();

        assertThat(export.contact()).isEqualTo(contact);
        assertThat(export.conversations()).hasSize(1);
        assertThat(export.conversations().get(0).messages()).hasSize(1);
        assertThat(export.conversations().get(0).messages().get(0).content()).isEqualTo("oi");
    }

    @Test
    void deleteContactDataRemovesTheContactConversationsAndMessages() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.appendMessage(conversation.id(), message(conversation, "msg-1", "oi"), "trace-1");

        store.deleteContactData(contact.id());

        assertThat(store.findContactById(contact.id())).isEmpty();
        assertThat(store.findConversationById(conversation.id())).isEmpty();
        assertThat(store.messagesOf(conversation.id())).isEmpty();
    }

    private InboundMessage message(Conversation conversation, String id, String text) {
        return new InboundMessage(id, conversation.botId(), source, contactRef, null,
                MessageType.TEXT, text, null, Instant.parse("2026-11-29T12:00:00Z"), Map.of());
    }
}
