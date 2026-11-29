package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffTicket;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FakeHandoffPortTest {

    private final BotId botId = new BotId("clinica-sorriso");

    @Test
    void openCreatesAndStoresATicket() {
        FakeHandoffPort handoff = new FakeHandoffPort();
        ConversationSnapshot snapshot = new ConversationSnapshot(
                ConversationId.newId(), botId, new ContactRef("5561999990000", null, "Ana"), List.of());
        HandoffDecision decision = new HandoffDecision(HandoffReason.KB_MISS, "pergunta sem resposta", null);

        HandoffTicket ticket = handoff.open(snapshot, decision);

        assertThat(handoff.openedTickets()).containsExactly(ticket);
        assertThat(ticket.conversationId()).isEqualTo(snapshot.id());
    }

    @Test
    void forwardUserMessageRecordsMessagesPerTicket() {
        FakeHandoffPort handoff = new FakeHandoffPort();
        ConversationSnapshot snapshot = new ConversationSnapshot(
                ConversationId.newId(), botId, new ContactRef("5561999990000", null, "Ana"), List.of());
        HandoffTicket ticket = handoff.open(snapshot, new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null));
        InboundMessage message = new InboundMessage(
                "msg-1", botId, new SourceRef("whatsapp-cloud", null, null),
                new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-29T12:00:00Z"), Map.of());

        handoff.forwardUserMessage(ticket, message);

        assertThat(handoff.forwardedMessages(ticket)).containsExactly(message);
    }
}
