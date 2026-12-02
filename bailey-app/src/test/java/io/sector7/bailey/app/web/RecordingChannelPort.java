package io.sector7.bailey.app.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ChannelCapabilities;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * ChannelPort de push falso para testar ChannelWebhookController sem
 * depender do WhatsApp real - prova o roteamento por {@code kind} e o
 * ciclo completo webhook -> pipeline -> send(), igual TestAiStubsConfiguration
 * prova o pipeline sem chamar um provedor de IA real.
 *
 * <p>parseWebhook espera um JSON simples e proprio deste duble (nao e
 * formato de nenhum provedor real): {"id","externalId","phone","name",
 * "text","timestampEpoch"}.
 *
 * <p>Publica para ser reaproveitado tambem por
 * ProcessBufferedTurnEndToEndTest (pacote io.sector7.bailey.app.scheduler) -
 * mesmo duble, mesmo papel, so testando um caminho diferente do pipeline
 * (debounce assincrono em vez de dispatch imediato).
 */
public final class RecordingChannelPort implements ChannelPort {

    static final String KIND = "fake-push";

    private final List<SendCall> sendCalls = new CopyOnWriteArrayList<>();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private boolean verifyResult = true;

    public record SendCall(ContactRef to, List<ReplyPart> parts, SendContext ctx) {}

    public void verifyWebhookWillReturn(boolean result) {
        this.verifyResult = result;
    }

    public List<SendCall> sendCalls() {
        return List.copyOf(sendCalls);
    }

    public void reset() {
        sendCalls.clear();
        verifyResult = true;
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public List<InboundMessage> parseWebhook(RawRequest request) {
        try {
            JsonNode root = objectMapper.readTree(request.body());
            ContactRef contact = new ContactRef(
                    root.path("externalId").asText(), root.path("phone").asText(), root.path("name").asText(null));
            SourceRef source = new SourceRef(KIND, "fake-account", null);
            InboundMessage message = new InboundMessage(
                    root.path("id").asText(), new BotId("exemplo"), source, contact, null, MessageType.TEXT,
                    root.path("text").asText(), null, Instant.ofEpochSecond(root.path("timestampEpoch").asLong()), java.util.Map.of());
            List<InboundMessage> messages = new ArrayList<>();
            messages.add(message);
            return messages;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean verifyWebhook(RawRequest request) {
        return verifyResult;
    }

    @Override
    public SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx) {
        sendCalls.add(new SendCall(to, parts, ctx));
        return new SendResult(true, "fake-provider-id", null);
    }

    @Override
    public ChannelCapabilities capabilities() {
        return new ChannelCapabilities(false, false, false);
    }
}
