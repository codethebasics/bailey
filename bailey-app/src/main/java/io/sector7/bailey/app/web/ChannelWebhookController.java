package io.sector7.bailey.app.web;

import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * POST /channels/{kind}/{accountId}/webhook (ARCHITECTURE.md secao 9 e 6):
 * entrada real de canal (push), distinta de /v1/messages (modo cerebro,
 * sincrono). {@code accountId} ainda nao roteia nada (so existe uma conta
 * por {@code kind} - M2); fica reservado para quando
 * feature/channel-config-whatsappcloud suportar varias contas.
 *
 * <p>Autenticacao e por assinatura do provedor ({@link ChannelPort#verifyWebhook}),
 * nao API key - ver SecurityConfiguration (/channels/** e permitAll).
 *
 * <p>{@code bufferingEnabled=true} (feature/pipeline-buffer-scheduler-real):
 * quando Politicas decide esperar o debounce, a resposta sai depois, pelo
 * handler do job {@code process_buffered_turn}
 * (io.sector7.bailey.app.scheduler.ProcessBufferedTurnHandler) - nao por
 * aqui. Aqui so despacha quando {@code handle()} retorna algo na hora
 * (decisoes deterministicas de Politicas).
 */
@RestController
@RequestMapping("/channels/{kind}/{accountId}/webhook")
public class ChannelWebhookController {

    private final ChannelPortRegistry channelPorts;
    private final HandleInboundMessage handleInboundMessage;
    private final BotConfig botConfig;

    public ChannelWebhookController(ChannelPortRegistry channelPorts, HandleInboundMessage handleInboundMessage, BotConfig botConfig) {
        this.channelPorts = Objects.requireNonNull(channelPorts, "channelPorts");
        this.handleInboundMessage = Objects.requireNonNull(handleInboundMessage, "handleInboundMessage");
        this.botConfig = Objects.requireNonNull(botConfig, "botConfig");
    }

    @PostMapping
    public ResponseEntity<Void> receive(@PathVariable String kind, @PathVariable String accountId, HttpServletRequest request) {
        ChannelPort channelPort = channelPorts.find(kind).orElse(null);
        if (channelPort == null) {
            return ResponseEntity.notFound().build();
        }

        RawRequest rawRequest = ServletRawRequests.rawRequestOf(request);
        if (!channelPort.verifyWebhook(rawRequest)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        String traceId = ServletRawRequests.traceIdOf(request);
        for (InboundMessage message : channelPort.parseWebhook(rawRequest)) {
            handleInboundMessage.handle(message, traceId, botConfig, true)
                    .ifPresent(reply -> dispatch(channelPort, message, reply));
        }

        return ResponseEntity.ok().build();
    }

    /**
     * A mensagem que acabou de chegar e, por definicao, a ultima mensagem
     * do contato - nao precisa de uma consulta extra ao ConversationStore
     * so para preencher SendContext.lastInboundMessageAt.
     */
    private void dispatch(ChannelPort channelPort, InboundMessage message, OutboundReply reply) {
        SendContext ctx = new SendContext(message.botId(), reply.conversationId(), message.timestamp());
        channelPort.send(message.contact(), reply.messages(), ctx);
    }
}
