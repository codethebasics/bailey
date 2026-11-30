package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.HandoffTicket;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class InMemoryHandoffPort implements HandoffPort {

    private final List<HandoffTicket> opened = new ArrayList<>();

    @Override
    public HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision) {
        HandoffTicket ticket = new HandoffTicket(
                UUID.randomUUID().toString(), conversation.botId(), conversation.id(), decision.department());
        opened.add(ticket);
        return ticket;
    }

    @Override
    public void forwardUserMessage(HandoffTicket ticket, InboundMessage message) {
        // nao exercitado pelo Dispatcher; sem necessidade neste teste
    }

    List<HandoffTicket> openedTickets() {
        return List.copyOf(opened);
    }
}
