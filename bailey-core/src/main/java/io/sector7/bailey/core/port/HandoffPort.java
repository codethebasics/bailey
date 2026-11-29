package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;

public interface HandoffPort {

    HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision);

    void forwardUserMessage(HandoffTicket ticket, InboundMessage message);
}
