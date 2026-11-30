package io.sector7.bailey.adapters.handoff.logging;

import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.HandoffTicket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * HandoffPort minimo para M1: so loga o ticket, nao entrega em lugar
 * nenhum. Entrega real (webhook/Chatwoot/whatsapp-notify, HMAC,
 * retentativa) e M3 - ver docs/IMPLEMENTATION_CHECKLIST.md. Existe so
 * para o Dispatcher conseguir ser instanciado em M1 sem antecipar esse
 * marco.
 */
public final class LoggingHandoffPort implements HandoffPort {

    private static final Logger log = LoggerFactory.getLogger(LoggingHandoffPort.class);

    @Override
    public HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision) {
        HandoffTicket ticket = new HandoffTicket(
                UUID.randomUUID().toString(), conversation.botId(), conversation.id(), decision.department());
        log.info("handoff aberto (stub, sem entrega real): ticket={} bot={} conversa={} motivo={} resumo={}",
                ticket.id(), conversation.botId().value(), conversation.id().value(), decision.reason(), decision.summary());
        return ticket;
    }

    @Override
    public void forwardUserMessage(HandoffTicket ticket, InboundMessage message) {
        log.info("mensagem encaminhada (stub, sem entrega real): ticket={} mensagem={}", ticket.id(), message.id());
    }
}
