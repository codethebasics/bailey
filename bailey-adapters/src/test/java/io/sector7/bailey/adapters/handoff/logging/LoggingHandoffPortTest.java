package io.sector7.bailey.adapters.handoff.logging;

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
import static org.assertj.core.api.Assertions.assertThatCode;

class LoggingHandoffPortTest {

    private final LoggingHandoffPort handoffPort = new LoggingHandoffPort();

    private final BotId botId = new BotId("clinica-sorriso");
    private final ConversationId conversationId = ConversationId.newId();

    @Test
    void openReturnsATicketCarryingTheConversationAndDepartment() {
        ConversationSnapshot snapshot = new ConversationSnapshot(
                conversationId, botId, new ContactRef("5561999990000", null, "Ana"), List.of());
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", "vendas");

        HandoffTicket ticket = handoffPort.open(snapshot, decision);

        assertThat(ticket.id()).isNotBlank();
        assertThat(ticket.botId()).isEqualTo(botId);
        assertThat(ticket.conversationId()).isEqualTo(conversationId);
        assertThat(ticket.department()).isEqualTo("vendas");
    }

    @Test
    void openGeneratesADistinctTicketIdPerCall() {
        ConversationSnapshot snapshot = new ConversationSnapshot(
                conversationId, botId, new ContactRef("5561999990000", null, "Ana"), List.of());
        HandoffDecision decision = new HandoffDecision(HandoffReason.KB_MISS, "sem evidencia", null);

        HandoffTicket first = handoffPort.open(snapshot, decision);
        HandoffTicket second = handoffPort.open(snapshot, decision);

        assertThat(first.id()).isNotEqualTo(second.id());
    }

    @Test
    void forwardUserMessageDoesNotThrow() {
        ConversationSnapshot snapshot = new ConversationSnapshot(
                conversationId, botId, new ContactRef("5561999990000", null, "Ana"), List.of());
        HandoffTicket ticket = handoffPort.open(snapshot, new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null));
        InboundMessage message = new InboundMessage(
                "msg-1", botId, new SourceRef("whatsapp-cloud", null, null),
                new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of());

        assertThatCode(() -> handoffPort.forwardUserMessage(ticket, message)).doesNotThrowAnyException();
    }
}
