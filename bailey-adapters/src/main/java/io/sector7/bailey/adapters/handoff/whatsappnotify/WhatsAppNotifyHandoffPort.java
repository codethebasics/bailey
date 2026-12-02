package io.sector7.bailey.adapters.handoff.whatsappnotify;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * HandoffPort que avisa um numero humano via um ChannelPort ja configurado
 * (Cloud API ou Evolution - ARCHITECTURE.md secao 8), util para clientes
 * pequenos sem CRM/Chatwoot. Nao ha janela de 24h conhecida com o
 * atendente (SendContext.lastInboundMessageAt vai null de proposito) - no
 * WhatsApp Cloud API isso reflete a politica real da Meta (mensagem livre
 * so dentro da janela de sessao de quem recebe; fora dela precisaria de
 * template, nao implementado aqui); na Evolution (nao oficial) nao ha essa
 * restricao, a mensagem sempre sai livre.
 */
public final class WhatsAppNotifyHandoffPort implements HandoffPort {

    private final ChannelPort channelPort;
    private final String attendantPhoneNumber;

    public WhatsAppNotifyHandoffPort(ChannelPort channelPort, String attendantPhoneNumber) {
        this.channelPort = Objects.requireNonNull(channelPort, "channelPort");
        this.attendantPhoneNumber = Objects.requireNonNull(attendantPhoneNumber, "attendantPhoneNumber");
    }

    @Override
    public HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(decision, "decision");

        HandoffTicket ticket = new HandoffTicket(
                UUID.randomUUID().toString(), conversation.botId(), conversation.id(), decision.department());

        StringBuilder text = new StringBuilder("Novo transbordo");
        if (decision.department() != null) {
            text.append(" (").append(decision.department()).append(')');
        }
        text.append(": ").append(contactLabel(conversation.contact())).append(" - ").append(decision.summary());

        notifyAttendant(conversation.botId(), conversation.id(), text.toString());
        return ticket;
    }

    @Override
    public void forwardUserMessage(HandoffTicket ticket, InboundMessage message) {
        Objects.requireNonNull(ticket, "ticket");
        Objects.requireNonNull(message, "message");

        String text = "Mensagem de " + contactLabel(message.contact()) + ": " + message.text();
        notifyAttendant(ticket.botId(), ticket.conversationId(), text);
    }

    private void notifyAttendant(BotId botId, ConversationId conversationId, String text) {
        ContactRef attendant = new ContactRef(attendantPhoneNumber, attendantPhoneNumber, null);
        SendContext ctx = new SendContext(botId, conversationId, null);
        SendResult result = channelPort.send(attendant, List.of(new ReplyPart.Text(text)), ctx);
        if (!result.success()) {
            throw new PermanentException("Falha ao notificar atendente via WhatsApp: " + result.error());
        }
    }

    private static String contactLabel(ContactRef contact) {
        return contact.name() != null ? contact.name() + " (" + contact.externalId() + ")" : contact.externalId();
    }
}
