package io.sector7.bailey.adapters.handoff.whatsappnotify;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ChannelCapabilities;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WhatsAppNotifyHandoffPortTest {

    private static final String ATTENDANT_PHONE = "5561988887777";

    private final RecordingChannelPort channelPort = new RecordingChannelPort();
    private final WhatsAppNotifyHandoffPort port = new WhatsAppNotifyHandoffPort(channelPort, ATTENDANT_PHONE);

    private final BotId botId = new BotId("clinica-sorriso");
    private final ConversationSnapshot conversation = new ConversationSnapshot(
            ConversationId.newId(), botId, new ContactRef("5561999990000", "5561999990000", "Ana"), List.of());

    @Test
    void openNotifiesTheAttendantWithTheHandoffSummary() {
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", "vendas");

        HandoffTicket ticket = port.open(conversation, decision);

        assertThat(ticket.botId()).isEqualTo(botId);
        assertThat(ticket.conversationId()).isEqualTo(conversation.id());
        assertThat(ticket.department()).isEqualTo("vendas");
        assertThat(channelPort.sentTo()).containsExactly(new ContactRef(ATTENDANT_PHONE, ATTENDANT_PHONE, null));
        assertThat(channelPort.sentText()).contains("vendas").contains("Ana").contains("5561999990000").contains("pediu atendente");
        assertThat(channelPort.sentContexts().get(0).botId()).isEqualTo(botId);
        assertThat(channelPort.sentContexts().get(0).conversationId()).isEqualTo(conversation.id());
    }

    @Test
    void openThrowsPermanentExceptionWhenTheChannelFailsToSend() {
        channelPort.nextResultFails("numero invalido");
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);

        assertThatThrownBy(() -> port.open(conversation, decision))
                .isInstanceOf(PermanentException.class)
                .hasMessageContaining("numero invalido");
    }

    @Test
    void forwardUserMessageNotifiesTheAttendantWithTheUserText() {
        HandoffTicket ticket = new HandoffTicket("ticket-1", botId, conversation.id(), "vendas");
        InboundMessage message = new InboundMessage("msg-1", botId, new SourceRef("whatsapp-cloud", "123", null),
                conversation.contact(), null, MessageType.TEXT, "ainda estou aqui", null, Instant.parse("2026-12-02T12:00:00Z"), Map.of());

        port.forwardUserMessage(ticket, message);

        assertThat(channelPort.sentTo()).containsExactly(new ContactRef(ATTENDANT_PHONE, ATTENDANT_PHONE, null));
        assertThat(channelPort.sentText()).contains("Ana").contains("ainda estou aqui");
    }

    private static final class RecordingChannelPort implements ChannelPort {

        private final List<ContactRef> sentTo = new ArrayList<>();
        private final List<String> sentTexts = new ArrayList<>();
        private final List<SendContext> sentContexts = new ArrayList<>();
        private String failWith;

        void nextResultFails(String error) {
            this.failWith = error;
        }

        @Override
        public String kind() {
            return "whatsapp-cloud";
        }

        @Override
        public List<InboundMessage> parseWebhook(RawRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean verifyWebhook(RawRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx) {
            sentTo.add(to);
            sentTexts.add(((ReplyPart.Text) parts.get(0)).text());
            sentContexts.add(ctx);
            return failWith == null ? new SendResult(true, "wamid.1", null) : new SendResult(false, null, failWith);
        }

        @Override
        public ChannelCapabilities capabilities() {
            return new ChannelCapabilities(false, false, true);
        }

        List<ContactRef> sentTo() {
            return List.copyOf(sentTo);
        }

        String sentText() {
            return sentTexts.get(sentTexts.size() - 1);
        }

        List<SendContext> sentContexts() {
            return List.copyOf(sentContexts);
        }
    }
}
