package io.sector7.bailey.testsupport;

import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.HandoffTicket;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** HandoffPort em memoria: grava tickets abertos e mensagens encaminhadas para asserts de teste. */
public class FakeHandoffPort implements HandoffPort {

    private final List<HandoffTicket> opened = new ArrayList<>();
    private final Map<HandoffTicket, List<InboundMessage>> forwarded = new ConcurrentHashMap<>();

    @Override
    public HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision) {
        HandoffTicket ticket = new HandoffTicket(
                UUID.randomUUID().toString(), conversation.botId(), conversation.id(), decision.department());
        opened.add(ticket);
        return ticket;
    }

    @Override
    public void forwardUserMessage(HandoffTicket ticket, InboundMessage message) {
        forwarded.computeIfAbsent(ticket, ignored -> new ArrayList<>()).add(message);
    }

    public List<HandoffTicket> openedTickets() {
        return List.copyOf(opened);
    }

    public List<InboundMessage> forwardedMessages(HandoffTicket ticket) {
        return List.copyOf(forwarded.getOrDefault(ticket, List.of()));
    }
}
