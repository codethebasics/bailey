package io.sector7.bailey.app.web;

import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.ValidationException;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * POST /v1/messages (ARCHITECTURE.md secao 9). reply_mode "sync" responde
 * no proprio POST; "callback" (feature/channel-brain-callback-mode) aceita
 * na hora (202) e entrega a resposta depois via POST assinado pro
 * callback_url (CallbackNotifier); "channel" continua 501 - nao ha
 * ChannelPort de push associado a uma chamada do modo cerebro.
 */
@RestController
@RequestMapping("/v1/messages")
public class MessagesController {

    private final ChannelPort httpChannelPort;
    private final HandleInboundMessage handleInboundMessage;
    private final BotConfig botConfig;
    private final @Nullable CallbackNotifier callbackNotifier;

    /**
     * @param callbackNotifier {@code @Nullable}: so composto (ChannelConfiguration)
     *                         quando bailey.channel.callback.secret esta configurado -
     *                         sem segredo, nao ha como assinar a entrega de verdade,
     *                         entao reply_mode=callback responde 501 em vez de assinar
     *                         com um segredo vazio.
     */
    public MessagesController(ChannelPort httpChannelPort, HandleInboundMessage handleInboundMessage,
                               BotConfig botConfig, @Nullable CallbackNotifier callbackNotifier) {
        this.httpChannelPort = Objects.requireNonNull(httpChannelPort, "httpChannelPort");
        this.handleInboundMessage = Objects.requireNonNull(handleInboundMessage, "handleInboundMessage");
        this.botConfig = Objects.requireNonNull(botConfig, "botConfig");
        this.callbackNotifier = callbackNotifier;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> receive(HttpServletRequest request) {
        RawRequest rawRequest = ServletRawRequests.rawRequestOf(request);

        InboundMessage message = httpChannelPort.parseWebhook(rawRequest).get(0);
        String replyMode = String.valueOf(message.metadata().getOrDefault("reply_mode", "sync"));
        String traceId = ServletRawRequests.traceIdOf(request);

        if ("callback".equals(replyMode)) {
            return acceptForCallback(message, traceId);
        }

        if (!"sync".equals(replyMode)) {
            return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                    .body(Map.of("detail", "reply_mode '" + replyMode + "' ainda nao implementado (so 'sync'/'callback' por enquanto)"));
        }

        Optional<OutboundReply> reply = handleInboundMessage.handle(message, traceId, botConfig);

        return ResponseEntity.ok(toResponseBody(reply));
    }

    private ResponseEntity<Map<String, Object>> acceptForCallback(InboundMessage message, String traceId) {
        if (callbackNotifier == null) {
            return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                    .body(Map.of("detail", "reply_mode 'callback' nao esta configurado nesta instancia "
                            + "(bailey.channel.callback.secret ausente)"));
        }

        Object rawCallbackUrl = message.metadata().get("callback_url");
        if (rawCallbackUrl == null || String.valueOf(rawCallbackUrl).isBlank()) {
            throw new ValidationException("reply_mode 'callback' exige o campo callback_url");
        }

        callbackNotifier.deliverAsync(String.valueOf(rawCallbackUrl), message, traceId, botConfig, handleInboundMessage);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("status", "accepted"));
    }

    static Map<String, Object> toResponseBody(Optional<OutboundReply> reply) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (reply.isEmpty()) {
            body.put("conversation_id", null);
            body.put("messages", List.of());
            body.put("handoff", null);
            body.put("events", List.of());
            return body;
        }

        OutboundReply outboundReply = reply.get();
        body.put("conversation_id", outboundReply.conversationId().value().toString());
        body.put("messages", outboundReply.messages().stream().map(MessagesController::toJson).toList());
        body.put("handoff", outboundReply.handoff() == null ? null : toJson(outboundReply.handoff()));
        body.put("events", outboundReply.events().stream().map(MessagesController::toJson).toList());
        return body;
    }

    private static Map<String, Object> toJson(ReplyPart part) {
        Map<String, Object> json = new LinkedHashMap<>();
        switch (part) {
            case ReplyPart.Text t -> {
                json.put("type", "text");
                json.put("text", t.text());
            }
            case ReplyPart.Buttons b -> {
                json.put("type", "buttons");
                json.put("text", b.text());
                json.put("buttons", b.buttons().stream()
                        .map(btn -> Map.of("id", btn.id(), "label", btn.label())).toList());
            }
            case ReplyPart.ListMenu l -> {
                json.put("type", "list");
                json.put("text", l.text());
            }
            case ReplyPart.Template t -> {
                json.put("type", "template");
                json.put("name", t.name());
                json.put("language", t.language());
                json.put("params", t.params());
            }
            case ReplyPart.Media m -> {
                json.put("type", "media");
                json.put("caption", m.caption());
                json.put("media_url", mediaUrlOf(m.media()));
            }
        }
        return json;
    }

    private static String mediaUrlOf(MediaRef media) {
        return media.url() == null ? null : media.url().toString();
    }

    private static Map<String, Object> toJson(HandoffDecision handoff) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("reason", handoff.reason().name());
        json.put("summary", handoff.summary());
        json.put("department", handoff.department());
        return json;
    }

    private static Map<String, Object> toJson(DomainEvent event) {
        return Map.of("type", event.type());
    }
}
